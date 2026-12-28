using System.Net.Http.Headers;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading.Channels;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Radios;

internal static class DirectPairRunner
{
    public static int RunSelfTest()
    {
        Console.WriteLine("=== Muse Pairing v5 In-Memory Self-Test ===");
        const string fakeToken = "mgst_test_1234567890";
        var session = MusePairingSession.CreateRandom(fakeToken, "0.1.0");
        var responder = new PairingResponder(session, fakeToken);

        // 1. get_device_info
        var s1 = responder.Receive(Encoding.UTF8.GetBytes("""{"action":"get_device_info"}"""));
        var infoBytes = Reassemble(s1.Outgoing[0].ToPackets(23));
        var info = MuseJsonUtil.ParseObject(infoBytes)!;
        if (info.Str("type") != "device_info" || info.Num("pairing_protocol") != 5)
            throw new Exception("device_info mismatch");
        Console.WriteLine($"[PASS] get_device_info -> node_id={info.Str("node_id")}");

        // 2. pairing_client_hello
        using var mobileKey = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
        var mobilePub = MusePairingSession.ExportUncompressedPub(mobileKey);
        var mobileNonce = RandomNumberGenerator.GetBytes(16);
        var hello = new JsonObject
        {
            ["action"] = "pairing_client_hello",
            ["version"] = 5,
            ["pairing_auth"] = "none",
            ["pairing_policy"] = "confirm_app",
            ["mobile_pub"] = MuseBase64Url.Encode(mobilePub),
            ["mobile_nonce"] = MuseBase64Url.Encode(mobileNonce),
        };
        var helloChunks = MuseBleFraming.EncodeChunks(Encoding.UTF8.GetBytes(MuseJsonUtil.SerializeSorted(hello)), 23);
        PairingResponder.StepResult? s2 = null;
        foreach (var ch in helloChunks) s2 = responder.Receive(ch);
        var ready = MuseJsonUtil.ParseObject(Reassemble(s2!.Outgoing[0].ToPackets(185)))!;
        if (ready.Str("type") != "pairing_ready") throw new Exception("Expected pairing_ready");

        // Derive client-side keys independently and verify transcript hash
        var devicePub = MuseBase64Url.Decode(ready.Str("device_pub"));
        var deviceNonce = MuseBase64Url.Decode(ready.Str("device_nonce"));
        var transcriptHash = MuseBase64Url.Decode(ready.Str("transcript_hash"));
        using var devKeyPub = ECDiffieHellman.Create(new ECParameters
        {
            Curve = ECCurve.NamedCurves.nistP256,
            Q = new ECPoint { X = devicePub[1..33], Y = devicePub[33..65] }
        });
        var shared = mobileKey.DeriveRawSecretAgreement(devKeyPub.PublicKey);
        var (mobileTx, mobileRx, sessionId) = MusePairingSession.DeriveSessionKeys(shared, mobileNonce, deviceNonce, transcriptHash);
        var sidB64 = MuseBase64Url.Encode(sessionId);
        if (sidB64 != ready.Str("session_id")) throw new Exception("session_id mismatch!");
        Console.WriteLine("[PASS] P-256 ECDH + HKDF transcript & session_id matched!");

        ulong m2d = 0, d2m = 0;
        byte[] EncryptFromMobile(string innerJson)
        {
            var pt = Encoding.UTF8.GetBytes(innerJson);
            var ct = new byte[pt.Length];
            var tag = new byte[16];
            using var aes = new AesGcm(mobileTx, 16);
            aes.Encrypt(MusePairingSession.RecordNonce(0, m2d), pt, ct, tag, MusePairingSession.RecordAad(sidB64, 0, m2d));
            var env = new JsonObject
            {
                ["action"] = "pairing_encrypted",
                ["session_id"] = sidB64,
                ["counter"] = m2d.ToString(),
                ["ciphertext"] = MuseBase64Url.Encode(ct),
                ["tag"] = MuseBase64Url.Encode(tag),
            };
            m2d++;
            return Encoding.UTF8.GetBytes(MuseJsonUtil.SerializeSorted(env));
        }

        JsonObject DecryptFromDevice(PairingResponder.Outgoing msg)
        {
            var env = MuseJsonUtil.ParseObject(Reassemble(msg.ToPackets(185)))!;
            var ct = MuseBase64Url.Decode(env.Str("ciphertext"));
            var tag = MuseBase64Url.Decode(env.Str("tag"));
            var pt = new byte[ct.Length];
            using var aes = new AesGcm(mobileRx, 16);
            aes.Decrypt(MusePairingSession.RecordNonce(1, d2m), ct, tag, pt, MusePairingSession.RecordAad(sidB64, 1, d2m));
            d2m++;
            return MuseJsonUtil.ParseObject(pt)!;
        }

        // 3. pairing_client_finished
        var s3 = responder.Receive(EncryptFromMobile("""{"action":"pairing_client_finished"}"""));
        var conf = DecryptFromDevice(s3.Outgoing[0]);
        if (conf.Str("status") != "pairing_confirmed" || conf.Str("sdk_token") != fakeToken)
            throw new Exception("pairing_confirmed mismatch");
        Console.WriteLine("[PASS] pairing_client_finished -> pairing_confirmed (with sdk_token)!");

        // 4. wifi_scan
        var s4 = responder.Receive(EncryptFromMobile("""{"action":"wifi_scan"}"""));
        var wifi = DecryptFromDevice(s4.Outgoing[0]);
        if (wifi.Str("type") != "wifi_scan_result") throw new Exception("wifi_scan_result mismatch");
        Console.WriteLine("[PASS] wifi_scan -> wifi_scan_result!");

        // 5. provision_v2
        var prov = """{"action":"provision_v2","ssid":"Use current connection","password":"","access_token":"acc_1","refresh_token":"ref_1","token_type":"device","username":"u","api_url":"https://api.muse.ai","api_url_v2":"https://api.muse.ai","noise_host":"hatch.metaaivm.com"}""";
        var s5 = responder.Receive(EncryptFromMobile(prov));
        if (s5.Provisioned is null || s5.Outgoing.Count != 2) throw new Exception("provision_v2 failed");
        var st1 = DecryptFromDevice(s5.Outgoing[0]);
        var st2 = DecryptFromDevice(s5.Outgoing[1]);
        if (st1.Str("status") != "wifi_connecting" || st2.Str("status") != "wifi_connected")
            throw new Exception("wifi status mismatch");
        var s6 = responder.Verified(true);
        var st3 = DecryptFromDevice(s6[0]);
        if (st3.Str("status") != "auth_ok") throw new Exception("auth_ok mismatch");
        Console.WriteLine("[PASS] provision_v2 -> wifi_connecting -> wifi_connected -> auth_ok!");
        Console.WriteLine("ALL SELF-TESTS PASSED.");
        return 0;
    }

    private static byte[] Reassemble(List<byte[]> packets)
    {
        var asm = new MuseBleChunkAssembler();
        byte[]? res = null;
        foreach (var p in packets) res = asm.Feed(p);
        return res ?? throw new Exception("Failed to reassemble packets");
    }

    public static async Task<int> RunLivePairAsync(string sdkToken, string outJsonPath, CancellationToken ct)
    {
        Console.WriteLine($"=== Muse Windows Direct Wireless BLE Pairing (Host: {Environment.MachineName}) ===");
        if (!sdkToken.StartsWith("mgst_", StringComparison.Ordinal) || sdkToken.Length < 12)
        {
            Console.Error.WriteLine("ERROR: Invalid SDK token format (expected 'mgst_...').");
            return 1;
        }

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

        var session = MusePairingSession.CreateRandom(sdkToken, "0.1.0");
        var responder = new PairingResponder(session, sdkToken);
        Console.WriteLine($"[INIT] Generated gadget identity: node_id={session.NodeId}, mac={session.Mac}");

        var providerResult = await GattServiceProvider.CreateAsync(MuseBleConstants.ServiceUuid);
        if (providerResult.Error != BluetoothError.Success)
        {
            Console.Error.WriteLine($"ERROR: GattServiceProvider.CreateAsync failed: {providerResult.Error}");
            return 4;
        }
        var provider = providerResult.ServiceProvider;
        var service = provider.Service;

        var rxRes = await service.CreateCharacteristicAsync(MuseBleConstants.RxUuid, new GattLocalCharacteristicParameters
        {
            CharacteristicProperties = GattCharacteristicProperties.Write | GattCharacteristicProperties.WriteWithoutResponse,
            WriteProtectionLevel = GattProtectionLevel.Plain,
        });
        var txRes = await service.CreateCharacteristicAsync(MuseBleConstants.TxUuid, new GattLocalCharacteristicParameters
        {
            CharacteristicProperties = GattCharacteristicProperties.Read | GattCharacteristicProperties.Notify,
            ReadProtectionLevel = GattProtectionLevel.Plain,
        });
        if (rxRes.Error != BluetoothError.Success || txRes.Error != BluetoothError.Success)
        {
            Console.Error.WriteLine($"ERROR: Characteristic creation failed: rx={rxRes.Error}, tx={txRes.Error}");
            return 5;
        }
        var rx = rxRes.Characteristic;
        var tx = txRes.Characteristic;

        static string Ts() => DateTime.Now.ToString("HH:mm:ss.fff");

        var txChannel = Channel.CreateBounded<byte[]>(new BoundedChannelOptions(512)
        {
            FullMode = BoundedChannelFullMode.Wait,
            SingleReader = true,
            SingleWriter = false,
        });

        var stateLock = new object();
        var rxGate = new SemaphoreSlim(1, 1);
        string? ownerId = null;
        GattSubscribedClient? activeClient = null;
        int negotiatedMtu = 23;
        byte[] lastSent = [];
        var finishedTcs = new TaskCompletionSource<int>(TaskCreationOptions.RunContinuationsAsynchronously);
        var subscribedTcs = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);

        async Task EnqueueOutgoingAsync(List<PairingResponder.Outgoing> list, int mtu)
        {
            foreach (var msg in list)
            {
                var packets = msg.ToPackets(mtu);
                foreach (var pkt in packets)
                {
                    await txChannel.Writer.WriteAsync(pkt, ct);
                }
            }
        }

        tx.SubscribedClientsChanged += (sender, _) =>
        {
            var clients = sender.SubscribedClients;
            Console.WriteLine($"[{Ts()}][BLE] TX SubscribedClientsChanged: count={clients.Count}");
            lock (stateLock)
            {
                if (clients.Count > 0)
                {
                    var chosen = ownerId is null ? clients[0] : clients.FirstOrDefault(c => c.Session.DeviceId.Id == ownerId);
                    if (chosen is not null)
                    {
                        ownerId ??= chosen.Session.DeviceId.Id;
                        activeClient = chosen;
                        negotiatedMtu = Math.Clamp((int)chosen.Session.MaxPduSize, 23, 517);
                        Console.WriteLine($"[{Ts()}][BLE] Muse App subscribed (MaxPduSize={negotiatedMtu}).");
                        chosen.Session.SessionStatusChanged += (_, ss) =>
                        {
                            Console.WriteLine($"[{Ts()}][BLE] SessionStatusChanged: Status={ss.Status}, Error={ss.Error}");
                        };
                        chosen.Session.MaxPduSizeChanged += (sess, _) =>
                        {
                            var newMtu = Math.Clamp((int)sess.MaxPduSize, 23, 517);
                            lock (stateLock) negotiatedMtu = newMtu;
                            Console.WriteLine($"[{Ts()}][BLE] MaxPduSizeChanged: {newMtu}");
                        };
                        subscribedTcs.TrySetResult();
                    }
                }
                else
                {
                    activeClient = null;
                    if (responder.Completed)
                    {
                        Console.WriteLine($"[{Ts()}][BLE] Muse App disconnected after pairing completed.");
                        finishedTcs.TrySetResult(0);
                    }
                    else
                    {
                        Console.WriteLine($"[{Ts()}][BLE] Muse App disconnected before completion; resetting session for retry.");
                        ownerId = null;
                        responder.Disconnected();
                    }
                }
            }
        };

        tx.ReadRequested += async (_, e) =>
        {
            using var deferral = e.GetDeferral();
            var req = await e.GetRequestAsync();
            if (req is null) return;
            Console.WriteLine($"[{Ts()}][BLE] TX ReadRequested: offset={req.Offset}");
            byte[] snap;
            lock (stateLock) snap = lastSent;
            var off = (int)req.Offset;
            if (off > snap.Length) { req.RespondWithProtocolError(GattProtocolError.InvalidOffset); return; }
            req.RespondWithValue(snap.AsSpan(off).ToArray().AsBuffer());
        };

        rx.WriteRequested += async (rxSender, e) =>
        {
            using var deferral = e.GetDeferral();
            await rxGate.WaitAsync(ct);
            try
            {
                var req = await e.GetRequestAsync();
                if (req is null) return;
                var data = req.Value.ToArray();
                if (req.Option == GattWriteOption.WriteWithResponse) req.Respond();

                var hdr = data.Length >= 3 && data[0] == 0xFE
                    ? $"chunk {data[1] + 1}/{data[2]}"
                    : $"raw[0..{Math.Min(16, data.Length)}]={Convert.ToHexString(data.AsSpan(0, Math.Min(4, data.Length)))}";
                Console.WriteLine($"[{Ts()}][RX] {data.Length}B opt={req.Option} off={req.Offset} ({hdr})");

                PairingResponder.StepResult step;
                int mtu;
                lock (stateLock)
                {
                    if (activeClient is not null)
                        negotiatedMtu = Math.Clamp((int)activeClient.Session.MaxPduSize, 23, 517);
                    mtu = negotiatedMtu;
                    step = responder.Receive(data);
                }

                Console.WriteLine($"[{Ts()}][PAIR] action='{step.LastAction}' -> {step.Outgoing.Count} outgoing (mtu={mtu})");

                if (step.Outgoing.Count > 0)
                    await EnqueueOutgoingAsync(step.Outgoing, mtu);

                if (step.Provisioned is { } record)
                {
                    Console.WriteLine($"[{Ts()}][VERIFY] Received provisioned credentials for node_id={record.NodeId}. Checking /fetch_vms...");
                    var (ok, vmName, errMsg) = await VerifyFetchVmsAsync(record, ct);
                    List<PairingResponder.Outgoing> verdictMsgs;
                    lock (stateLock) verdictMsgs = responder.Verified(ok);
                    await EnqueueOutgoingAsync(verdictMsgs, mtu);

                    if (ok)
                    {
                        var jsonOut = JsonSerializer.Serialize(record.ToJson(), new JsonSerializerOptions { WriteIndented = true });
                        await File.WriteAllTextAsync(outJsonPath, jsonOut, new UTF8Encoding(false), ct);
                        Console.WriteLine($"[{Ts()}][SUCCESS] Verified against Muse! VM='{vmName}'. Saved pairing JSON to: {outJsonPath}");
                        Console.WriteLine($"[{Ts()}][SUCCESS] Sent encrypted 'auth_ok' to Muse App. Waiting 3s for TX drain...");
                        _ = Task.Run(async () =>
                        {
                            await Task.Delay(3000, CancellationToken.None);
                            finishedTcs.TrySetResult(0);
                        });
                    }
                    else
                    {
                        Console.Error.WriteLine($"[{Ts()}][FAIL] /fetch_vms verification failed: {errMsg}. Sent 'error_auth_failed'.");
                    }
                }
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine($"[{Ts()}][RX-ERR] {ex}");
            }
            finally
            {
                rxGate.Release();
            }
        };

        var advStarted = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        provider.AdvertisementStatusChanged += (_, e) =>
        {
            Console.WriteLine($"[BLE] AdvertisementStatus: {e.Status} (Error={e.Error})");
            if (e.Status is GattServiceProviderAdvertisementStatus.Started
                or GattServiceProviderAdvertisementStatus.StartedWithoutAllAdvertisementData)
                advStarted.TrySetResult();
        };

        provider.StartAdvertising(new GattServiceProviderAdvertisingParameters
        {
            IsConnectable = true,
            IsDiscoverable = true,
        });
        await advStarted.Task.WaitAsync(TimeSpan.FromSeconds(10), ct);
        Console.WriteLine($"[READY] Advertising wirelessly as '{Environment.MachineName}' (NO USB, NO ADB!).");
        Console.WriteLine($"[READY] Open Muse App -> Devices -> Developer mode -> Add '{Environment.MachineName}'.");
        Console.WriteLine($"[READY] If asked for Wi-Fi, choose 'Use current connection'.");

        var txTask = Task.Run(async () =>
        {
            await subscribedTcs.Task.WaitAsync(ct);
            var sent = 0;
            await foreach (var pkt in txChannel.Reader.ReadAllAsync(ct))
            {
                GattSubscribedClient? client;
                lock (stateLock) client = activeClient;
                if (client is null) continue;
                var res = await tx.NotifyValueAsync(pkt.AsBuffer(), client);
                sent++;
                lock (stateLock) lastSent = pkt;
                if (res.Status != GattCommunicationStatus.Success)
                    Console.Error.WriteLine($"[{Ts()}][TX] Notify #{sent} ({pkt.Length}B) FAILED: {res.Status}");
                else
                    Console.WriteLine($"[{Ts()}][TX] Notify #{sent} ({pkt.Length}B) OK");
                await Task.Delay(12, ct); // gentle stagger matching SDK CHUNK_STAGGER_S
            }
        }, ct);

        using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(3));
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct, timeout.Token);
        int exitCode;
        try { exitCode = await finishedTcs.Task.WaitAsync(linked.Token); }
        catch (OperationCanceledException) { Console.WriteLine("[STOP] Cancelled or timed out."); exitCode = 1; }

        txChannel.Writer.TryComplete();
        provider.StopAdvertising();
        Console.WriteLine($"[EXIT] Done (exitCode={exitCode}).");
        return exitCode;
    }

    private static async Task<(bool ok, string vmName, string err)> VerifyFetchVmsAsync(MusePairingRecord record, CancellationToken ct)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
        var url = $"{MuseBleConstants.ApiRoot(record.ApiUrlV2)}/fetch_vms";
        using var req = new HttpRequestMessage(HttpMethod.Get, url);
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", record.AccessToken);
        req.Headers.Add("X-API-Version", "1.0.0");
        req.Headers.TryAddWithoutValidation("User-Agent", "musedive-windows/0.1.0");
        try
        {
            using var resp = await http.SendAsync(req, ct);
            var body = await resp.Content.ReadAsByteArrayAsync(ct);
            if (!resp.IsSuccessStatusCode)
                return (false, "", $"HTTP {(int)resp.StatusCode}");
            var root = MuseJsonUtil.ParseObject(body);
            if (root?["vm_list"] is not JsonArray list || list.Count == 0)
                return (false, "", "Empty vm_list");
            var first = list[0] as JsonObject;
            var vmName = first?.Str("vm_name");
            if (string.IsNullOrEmpty(vmName)) vmName = first?.Str("vm_id") ?? "Muse VM";
            return (true, vmName, "");
        }
        catch (Exception ex)
        {
            return (false, "", ex.Message);
        }
    }
}
