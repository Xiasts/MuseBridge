using System.Buffers.Binary;
using System.Diagnostics;
using System.Net.Sockets;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using System.Threading.Channels;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Radios;
using Windows.Storage.Streams;

internal static class RelayRunner
{
    private static readonly Guid ServiceUuid = Guid.Parse("7fdd3d1c-38ea-46cf-8b46-314ecf5f240c");
    private static readonly Guid RxUuid = Guid.Parse("4d593029-28a2-4a6e-a1f0-3c2d5e8f9b01");
    private static readonly Guid TxUuid = Guid.Parse("d75dc4ca-7b2b-4e9c-8f0a-1d2e3f4a5b6c");
    private const int MaxMessageBytes = 8192;
    private const int MaxPacketBytes = 160;
    private const int DefaultMtuLimit = 20;

    public static async Task<int> RunAsync(string? serialArg, CancellationToken ct)
    {
        Console.WriteLine($"=== MuseDive Windows BLE Relay (Host: {Environment.MachineName}) ===");

        // 1. Pre-check Bluetooth adapter & radio
        var adapter = await BluetoothAdapter.GetDefaultAsync();
        if (adapter is null || !adapter.IsPeripheralRoleSupported)
        {
            Console.Error.WriteLine("ERROR: Bluetooth adapter missing or BLE Peripheral Role unsupported.");
            return 2;
        }
        var radio = await adapter.GetRadioAsync();
        if (radio is not null && radio.State != RadioState.On)
        {
            Console.Error.WriteLine($"ERROR: Bluetooth radio is {radio.State}. Please enable Bluetooth.");
            return 3;
        }
        if (!Environment.MachineName.StartsWith("MG-", StringComparison.OrdinalIgnoreCase) &&
            !Environment.MachineName.StartsWith("MuseGadget", StringComparison.OrdinalIgnoreCase))
        {
            Console.WriteLine($"WARNING: Hostname '{Environment.MachineName}' does not start with 'MG-' or 'MuseGadget'; Muse App may not list it.");
        }

        // 2. Resolve ADB serial
        var serial = string.IsNullOrWhiteSpace(serialArg) ? await DetectSingleAdbDeviceAsync(ct) : serialArg.Trim();
        if (string.IsNullOrWhiteSpace(serial))
        {
            Console.Error.WriteLine("ERROR: No authorized ADB device found. Connect Android via USB and enable USB debugging.");
            return 4;
        }
        Console.WriteLine($"[ADB] Using device: {serial}");

        // 3. Setup adb forward
        var port = await StartAdbForwardAsync(serial, ct);
        if (port <= 0)
        {
            Console.Error.WriteLine("ERROR: Failed to run 'adb forward tcp:0 localabstract:gg.neighbor.musedive.setup.v1'.");
            return 5;
        }
        Console.WriteLine($"[ADB] Forwarded tcp:{port} -> localabstract:gg.neighbor.musedive.setup.v1");

        try
        {
            // 4. Wait for MuseDive on Android to open setup socket and emit "MD01"
            Console.WriteLine("[PIPE] Waiting for MuseDive on Android (tap 'Paste and start' in MuseDive -> Pair with Muse -> Use Muse on this phone)...");
            using var tcp = await ConnectMd01Async(port, ct);
            if (tcp is null)
            {
                Console.Error.WriteLine("ERROR: Timed out or cancelled waiting for MuseDive.");
                return 6;
            }
            Console.WriteLine("[PIPE] Connected to MuseDive (MD01 handshake OK)!");

            await using var stream = tcp.GetStream();
            var writeLock = new SemaphoreSlim(1, 1);

            async Task SendPipeRawAsync(byte[] bytes)
            {
                await writeLock.WaitAsync(ct);
                try
                {
                    await stream.WriteAsync(bytes, ct);
                    await stream.FlushAsync(ct);
                }
                finally
                {
                    writeLock.Release();
                }
            }

            async Task SendWordAsync(ushort value)
            {
                var buf = new byte[2];
                BinaryPrimitives.WriteUInt16BigEndian(buf, value);
                await SendPipeRawAsync(buf);
            }

            async Task SendRxMessageAsync(byte[] payload, int mtuLimit)
            {
                var clamped = (ushort)Math.Clamp(mtuLimit, 20, MaxPacketBytes);
                var frame = new byte[4 + payload.Length];
                BinaryPrimitives.WriteUInt16BigEndian(frame.AsSpan(0, 2), (ushort)payload.Length);
                BinaryPrimitives.WriteUInt16BigEndian(frame.AsSpan(2, 2), clamped);
                payload.CopyTo(frame, 4);
                await SendPipeRawAsync(frame);
            }

            // 5. Create WinRT GATT Service
            var providerResult = await GattServiceProvider.CreateAsync(ServiceUuid);
            if (providerResult.Error != BluetoothError.Success)
            {
                Console.Error.WriteLine($"ERROR: GattServiceProvider.CreateAsync failed: {providerResult.Error}");
                return 7;
            }
            var provider = providerResult.ServiceProvider;
            var service = provider.Service;

            var rxResult = await service.CreateCharacteristicAsync(RxUuid, new GattLocalCharacteristicParameters
            {
                CharacteristicProperties = GattCharacteristicProperties.Write | GattCharacteristicProperties.WriteWithoutResponse,
                WriteProtectionLevel = GattProtectionLevel.Plain,
            });
            var txResult = await service.CreateCharacteristicAsync(TxUuid, new GattLocalCharacteristicParameters
            {
                CharacteristicProperties = GattCharacteristicProperties.Read | GattCharacteristicProperties.Notify,
                ReadProtectionLevel = GattProtectionLevel.Plain,
            });
            if (rxResult.Error != BluetoothError.Success || txResult.Error != BluetoothError.Success)
            {
                Console.Error.WriteLine($"ERROR: Characteristic creation failed: rx={rxResult.Error}, tx={txResult.Error}");
                return 8;
            }

            var rx = rxResult.Characteristic;
            var tx = txResult.Characteristic;

            var txChannel = Channel.CreateBounded<byte[]>(new BoundedChannelOptions(512)
            {
                FullMode = BoundedChannelFullMode.Wait,
                SingleReader = true,
                SingleWriter = true,
            });

            var stateLock = new object();
            string? ownerDeviceId = null;
            GattSubscribedClient? activeClient = null;
            var negotiatedLimit = DefaultMtuLimit;
            byte[] lastSent = Array.Empty<byte>();
            int? pairingResult = null;
            var subscribedTcs = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
            var finishedTcs = new TaskCompletionSource<int>(TaskCreationOptions.RunContinuationsAsynchronously);
            var rxCount = 0;
            var txCount = 0;

            tx.SubscribedClientsChanged += (sender, _) =>
            {
                var clients = sender.SubscribedClients;
                Console.WriteLine($"[BLE] TX SubscribedClientsChanged: count={clients.Count}");
                lock (stateLock)
                {
                    if (clients.Count > 0)
                    {
                        var chosen = ownerDeviceId is null
                            ? clients[0]
                            : clients.FirstOrDefault(c => c.Session.DeviceId.Id == ownerDeviceId);
                        if (chosen is not null)
                        {
                            ownerDeviceId ??= chosen.Session.DeviceId.Id;
                            activeClient = chosen;
                            var maxPdu = (int)chosen.Session.MaxPduSize;
                            negotiatedLimit = Math.Clamp(maxPdu - 3, 20, MaxPacketBytes);
                            Console.WriteLine($"[BLE] Client subscribed (MaxPduSize={maxPdu}, chunkLimit={negotiatedLimit}).");
                            subscribedTcs.TrySetResult();
                        }
                    }
                    else
                    {
                        activeClient = null;
                        if (pairingResult.HasValue)
                        {
                            Console.WriteLine($"[BLE] Client unsubscribed after pairing result={pairingResult.Value}.");
                            finishedTcs.TrySetResult(pairingResult.Value == 0 ? 0 : 1);
                        }
                        else
                        {
                            Console.WriteLine("[BLE] Client unsubscribed before pairing finished (waiting for reconnect or Android timeout)...");
                        }
                    }
                }
            };

            tx.ReadRequested += async (_, e) =>
            {
                using var deferral = e.GetDeferral();
                var req = await e.GetRequestAsync();
                if (req is null) return;
                byte[] snapshot;
                lock (stateLock) { snapshot = lastSent; }
                var offset = (int)req.Offset;
                if (offset > snapshot.Length)
                {
                    req.RespondWithProtocolError(GattProtocolError.InvalidOffset);
                    return;
                }
                req.RespondWithValue(snapshot.AsSpan(offset).ToArray().AsBuffer());
            };

            rx.WriteRequested += async (_, e) =>
            {
                using var deferral = e.GetDeferral();
                var req = await e.GetRequestAsync();
                if (req is null) return;

                var data = req.Value.ToArray();
                if (data.Length == 0 || data.Length > MaxMessageBytes)
                {
                    if (req.Option == GattWriteOption.WriteWithResponse)
                        req.RespondWithProtocolError(GattProtocolError.InvalidAttributeValueLength);
                    return;
                }

                // Respond immediately so Muse App never hits ATT Write timeout
                if (req.Option == GattWriteOption.WriteWithResponse)
                {
                    req.Respond();
                }

                int limit;
                lock (stateLock)
                {
                    // Refresh MaxPduSize if client subscribed right before write
                    if (activeClient is not null)
                    {
                        negotiatedLimit = Math.Clamp((int)activeClient.Session.MaxPduSize - 3, 20, MaxPacketBytes);
                    }
                    limit = negotiatedLimit;
                }

                var n = Interlocked.Increment(ref rxCount);
                Console.WriteLine($"[BLE -> ADB] RX msg #{n}: {data.Length} bytes (offset={req.Offset}, limit={limit})");
                try
                {
                    await SendRxMessageAsync(data, limit);
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine($"[PIPE] Failed writing RX to Android: {ex.Message}");
                    finishedTcs.TrySetResult(1);
                }
            };

            var advStartedTcs = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
            provider.AdvertisementStatusChanged += (_, e) =>
            {
                Console.WriteLine($"[BLE] AdvertisementStatusChanged: Status={e.Status}, Error={e.Error}");
                if (e.Status is GattServiceProviderAdvertisementStatus.Started
                    or GattServiceProviderAdvertisementStatus.StartedWithoutAllAdvertisementData)
                {
                    advStartedTcs.TrySetResult();
                }
            };

            provider.StartAdvertising(new GattServiceProviderAdvertisingParameters
            {
                IsConnectable = true,
                IsDiscoverable = true,
            });

            using var advTimeout = new CancellationTokenSource(TimeSpan.FromSeconds(10));
            using var linkedAdv = CancellationTokenSource.CreateLinkedTokenSource(ct, advTimeout.Token);
            try
            {
                await advStartedTcs.Task.WaitAsync(linkedAdv.Token);
            }
            catch (OperationCanceledException)
            {
                Console.Error.WriteLine($"ERROR: BLE advertising did not reach Started (status={provider.AdvertisementStatus}).");
                provider.StopAdvertising();
                return 9;
            }

            // Notify Android that BLE advertising is live (word(0) per Relay.swift)
            await SendWordAsync(0);
            Console.WriteLine($"[READY] Advertising as '{Environment.MachineName}'. Open Muse App -> Devices -> Community devices -> Add '{Environment.MachineName}'.");

            // 6. TX sender loop: drains packets from Android -> Muse App in strict order
            var txSenderTask = Task.Run(async () =>
            {
                await subscribedTcs.Task.WaitAsync(ct);
                await foreach (var packet in txChannel.Reader.ReadAllAsync(ct))
                {
                    GattSubscribedClient? client;
                    lock (stateLock) { client = activeClient; }
                    if (client is null)
                    {
                        Console.WriteLine("[BLE] No subscribed client while sending TX packet; waiting briefly...");
                        await Task.Delay(200, ct);
                        lock (stateLock) { client = activeClient; }
                        if (client is null) continue;
                    }

                    var result = await tx.NotifyValueAsync(packet.AsBuffer(), client);
                    var n = Interlocked.Increment(ref txCount);
                    lock (stateLock) { lastSent = packet; }
                    if (result.Status != GattCommunicationStatus.Success)
                    {
                        Console.Error.WriteLine($"[ADB -> BLE] TX notify #{n} ({packet.Length}B) FAILED: Status={result.Status}, ProtocolError={result.ProtocolError}");
                    }
                    else if (n <= 5 || n % 10 == 0)
                    {
                        Console.WriteLine($"[ADB -> BLE] TX notify #{n} ({packet.Length}B) OK");
                    }
                }
            }, ct);

            // 7. Pipe reader loop: reads [uint16_be size][payload] from Android
            var pipeReaderTask = Task.Run(async () =>
            {
                var lenBuf = new byte[2];
                while (!ct.IsCancellationRequested)
                {
                    if (!await ReadExactAsync(stream, lenBuf, ct))
                    {
                        Console.WriteLine("[PIPE] Android closed the setup socket.");
                        finishedTcs.TrySetResult(pairingResult == 0 ? 0 : 1);
                        break;
                    }
                    var size = BinaryPrimitives.ReadUInt16BigEndian(lenBuf);
                    if (size == 0 || size == 65535)
                    {
                        Console.WriteLine(size == 0
                            ? "[DONE] Android reported PAIRING SAVED (code 0)!"
                            : "[FAIL] Android reported PAIRING REJECTED/ERROR (code 65535).");
                        lock (stateLock) { pairingResult = size; }
                        txChannel.Writer.TryComplete();
                        await Task.WhenAny(txSenderTask, Task.Delay(3000, ct));
                        await Task.Delay(2000, ct);
                        finishedTcs.TrySetResult(size == 0 ? 0 : 1);
                        break;
                    }
                    if (size > MaxPacketBytes)
                    {
                        Console.Error.WriteLine($"[PIPE] Invalid packet size from Android: {size}");
                        finishedTcs.TrySetResult(1);
                        break;
                    }
                    var payload = new byte[size];
                    if (!await ReadExactAsync(stream, payload, ct))
                    {
                        Console.WriteLine("[PIPE] Truncated packet from Android.");
                        finishedTcs.TrySetResult(1);
                        break;
                    }
                    await txChannel.Writer.WriteAsync(payload, ct);
                }
            }, ct);

            using var overallTimeout = new CancellationTokenSource(TimeSpan.FromMinutes(5));
            using var linkedFinish = CancellationTokenSource.CreateLinkedTokenSource(ct, overallTimeout.Token);
            int exitCode;
            try
            {
                exitCode = await finishedTcs.Task.WaitAsync(linkedFinish.Token);
            }
            catch (OperationCanceledException)
            {
                Console.WriteLine("[TIMEOUT/CANCEL] Relay stopped.");
                exitCode = 1;
            }

            txChannel.Writer.TryComplete();
            provider.StopAdvertising();
            Console.WriteLine($"[EXIT] Relay finished (exitCode={exitCode}, rxMsgs={rxCount}, txChunks={txCount}).");
            return exitCode;
        }
        finally
        {
            await RemoveAdbForwardAsync(serial, port);
        }
    }

    private static async Task<TcpClient?> ConnectMd01Async(int port, CancellationToken ct)
    {
        var deadline = DateTimeOffset.UtcNow.AddMinutes(5);
        var magic = new byte[4];
        while (!ct.IsCancellationRequested && DateTimeOffset.UtcNow < deadline)
        {
            var client = new TcpClient();
            try
            {
                await client.ConnectAsync("127.0.0.1", port, ct);
                var s = client.GetStream();
                using var readCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                readCts.CancelAfter(TimeSpan.FromSeconds(2));
                if (await ReadExactAsync(s, magic, readCts.Token) &&
                    Encoding.ASCII.GetString(magic) == "MD01")
                {
                    return client;
                }
                client.Dispose();
            }
            catch
            {
                client.Dispose();
            }
            await Task.Delay(400, ct);
        }
        return null;
    }

    private static async Task<bool> ReadExactAsync(Stream stream, byte[] buffer, CancellationToken ct)
    {
        var offset = 0;
        while (offset < buffer.Length)
        {
            var read = await stream.ReadAsync(buffer.AsMemory(offset, buffer.Length - offset), ct);
            if (read == 0) return false;
            offset += read;
        }
        return true;
    }

    private static async Task<string?> DetectSingleAdbDeviceAsync(CancellationToken ct)
    {
        var output = await RunAdbAsync("devices", ct);
        if (output is null) return null;
        var devices = output
            .Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries)
            .Skip(1)
            .Select(line => line.Split('\t', StringSplitOptions.RemoveEmptyEntries))
            .Where(parts => parts.Length >= 2 && parts[1].Trim() == "device")
            .Select(parts => parts[0].Trim())
            .ToList();
        if (devices.Count == 1) return devices[0];
        if (devices.Count > 1)
        {
            Console.Error.WriteLine($"Multiple ADB devices detected ({string.Join(", ", devices)}). Pass serial as second argument.");
        }
        return null;
    }

    private static async Task<int> StartAdbForwardAsync(string serial, CancellationToken ct)
    {
        var output = await RunAdbAsync($"-s {serial} forward tcp:0 localabstract:gg.neighbor.musedive.setup.v1", ct);
        return int.TryParse(output?.Trim(), out var port) ? port : -1;
    }

    private static async Task RemoveAdbForwardAsync(string serial, int port)
    {
        try
        {
            await RunAdbAsync($"-s {serial} forward --remove tcp:{port}", CancellationToken.None);
            Console.WriteLine($"[ADB] Removed forward tcp:{port}");
        }
        catch
        {
        }
    }

    private static string ResolveAdbPath()
    {
        var bundled = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "tools", "platform-tools", "adb.exe"));
        return File.Exists(bundled) ? bundled : "adb";
    }

    private static async Task<string?> RunAdbAsync(string arguments, CancellationToken ct)
    {
        using var proc = new Process
        {
            StartInfo = new ProcessStartInfo
            {
                FileName = ResolveAdbPath(),
                Arguments = arguments,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true,
            },
        };
        proc.Start();
        var stdout = await proc.StandardOutput.ReadToEndAsync(ct);
        var stderr = await proc.StandardError.ReadToEndAsync(ct);
        await proc.WaitForExitAsync(ct);
        if (proc.ExitCode != 0)
        {
            if (!string.IsNullOrWhiteSpace(stderr))
                Console.Error.WriteLine($"[ADB stderr] {stderr.Trim()}");
            return null;
        }
        return stdout;
    }
}
