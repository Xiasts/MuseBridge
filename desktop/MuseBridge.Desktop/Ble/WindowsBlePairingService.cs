using System.Net.Http.Headers;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading.Channels;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Radios;

namespace MuseBridge.Desktop.Ble;

public sealed record PairingLogEvent(
    string Timestamp,
    string Level,
    string Step,
    string Message,
    bool IsRawFrame = false
);

public sealed record PairingStatusSnapshot(
    string Phase, // idle | starting | advertising | connected | verifying | completed | error
    int CompletedSteps, // 0..6
    string CurrentStepLabel,
    string? NodeId,
    string? MacAddress,
    string? VmName,
    string? ErrorMessage,
    string? QrPayloadJson,
    int NegotiatedMtu
);

public sealed class WindowsBlePairingService : IDisposable
{
    private readonly object _lifecycleLock = new();
    private CancellationTokenSource? _cts;
    private Task? _runTask;
    private MusePairingRecord? _lastVerifiedRecord;

    public event Action<PairingStatusSnapshot>? StatusChanged;
    public event Action<PairingLogEvent>? LogEmitted;

    public PairingStatusSnapshot CurrentStatus { get; private set; } =
        new("idle", 0, "尚未开始配对", null, null, null, null, null, 0);

    internal MusePairingRecord? LastVerifiedRecord
    {
        get { lock (_lifecycleLock) return _lastVerifiedRecord; }
    }

    public bool IsRunning
    {
        get
        {
            lock (_lifecycleLock)
            {
                return _runTask is not null && !_runTask.IsCompleted;
            }
        }
    }

    public void ClearSecret()
    {
        lock (_lifecycleLock)
        {
            _lastVerifiedRecord = null;
        }
        if (!IsRunning)
        {
            EmitStatus(new PairingStatusSnapshot("idle", 0, "内存凭据已清除，可重新配对", null, null, null, null, null, 0));
        }
    }

    public async Task StartAsync(string sdkToken)
    {
        var token = (sdkToken ?? "").Trim();
        if (string.IsNullOrWhiteSpace(token))
            throw new ArgumentException("请先粘贴有效的 SDK Token（以 mgst_ 开头）。");

        await StopAsync();

        CancellationTokenSource cts;
        lock (_lifecycleLock)
        {
            _lastVerifiedRecord = null;
            _cts = new CancellationTokenSource();
            cts = _cts;
            _runTask = Task.Run(() => RunLoopAsync(token, cts.Token));
        }
    }

    public async Task StopAsync()
    {
        CancellationTokenSource? cts;
        Task? task;
        lock (_lifecycleLock)
        {
            cts = _cts;
            task = _runTask;
            _cts = null;
            _runTask = null;
        }

        if (cts is not null)
        {
            try { cts.Cancel(); } catch { }
            if (task is not null)
            {
                try { await task.WaitAsync(TimeSpan.FromSeconds(4)); } catch { }
            }
            cts.Dispose();
        }
    }

    private void EmitStatus(PairingStatusSnapshot snapshot)
    {
        CurrentStatus = snapshot;
        StatusChanged?.Invoke(snapshot);
    }

    private void EmitLog(string level, string step, string message, bool isRaw = false)
    {
        LogEmitted?.Invoke(new PairingLogEvent(
            DateTime.Now.ToString("HH:mm:ss.fff"),
            level,
            step,
            message,
            isRaw));
    }

    private async Task RunLoopAsync(string sdkToken, CancellationToken ct)
    {
        GattServiceProvider? provider = null;
        try
        {
            EmitStatus(new PairingStatusSnapshot("starting", 0, "正在初始化 Windows 原生蓝牙服务…", null, null, null, null, null, 0));
            EmitLog("info", "init", "开始检测系统蓝牙适配器与外设模式支持…");

            var adapter = await BluetoothAdapter.GetDefaultAsync();
            if (adapter is null || !adapter.IsPeripheralRoleSupported)
            {
                const string msg = "系统未检测到蓝牙适配器，或当前网卡不支持 BLE 外设广播模式。";
                EmitLog("error", "init", msg);
                EmitStatus(new PairingStatusSnapshot("error", 0, msg, null, null, null, msg, null, 0));
                return;
            }

            var radio = await adapter.GetRadioAsync();
            if (radio is not null && radio.State != RadioState.On)
            {
                var msg = $"Windows 蓝牙当前处于 {radio.State} 状态，请先在系统设置中打开蓝牙。";
                EmitLog("error", "init", msg);
                EmitStatus(new PairingStatusSnapshot("error", 0, msg, null, null, null, msg, null, 0));
                return;
            }

            var session = MusePairingSession.CreateRandom(sdkToken, "0.1.0");
            var responder = new PairingResponder(session, sdkToken);
            EmitLog("info", "init", $"已生成临时设备身份：node_id={session.NodeId}, mac={session.Mac}");

            var providerResult = await GattServiceProvider.CreateAsync(MuseBleConstants.ServiceUuid);
            if (providerResult.Error != BluetoothError.Success)
            {
                var msg = $"创建 WinRT GATT 服务失败：{providerResult.Error}";
                EmitLog("error", "ble", msg);
                EmitStatus(new PairingStatusSnapshot("error", 0, msg, session.NodeId, session.Mac, null, msg, null, 0));
                return;
            }

            provider = providerResult.ServiceProvider;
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
                var msg = $"创建 GATT 特征失败：RX={rxRes.Error}, TX={txRes.Error}";
                EmitLog("error", "ble", msg);
                EmitStatus(new PairingStatusSnapshot("error", 0, msg, session.NodeId, session.Mac, null, msg, null, 0));
                return;
            }

            var rx = rxRes.Characteristic;
            var tx = txRes.Characteristic;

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
            int currentSteps = 0;
            var finishedTcs = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
            var subscribedTcs = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);

            async Task EnqueueOutgoingAsync(List<PairingResponder.Outgoing> list, int mtu)
            {
                foreach (var msg in list)
                {
                    foreach (var pkt in msg.ToPackets(mtu))
                    {
                        await txChannel.Writer.WriteAsync(pkt, ct);
                    }
                }
            }

            tx.SubscribedClientsChanged += (sender, _) =>
            {
                var clients = sender.SubscribedClients;
                EmitLog("info", "ble", $"TX 订阅客户端数变更：{clients.Count}", isRaw: true);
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
                            EmitLog("info", "ble", $"手机 Muse App 已连接并订阅通知（协商 MTU = {negotiatedMtu}）。");
                            EmitStatus(new PairingStatusSnapshot(
                                "connected",
                                Math.Max(currentSteps, 1),
                                "手机已连接，正在进行加密握手…",
                                session.NodeId,
                                session.Mac,
                                null,
                                null,
                                null,
                                negotiatedMtu));

                            chosen.Session.MaxPduSizeChanged += (sess, _) =>
                            {
                                var newMtu = Math.Clamp((int)sess.MaxPduSize, 23, 517);
                                lock (stateLock) negotiatedMtu = newMtu;
                                EmitLog("info", "ble", $"MTU 变更：{newMtu}", isRaw: true);
                            };
                            subscribedTcs.TrySetResult();
                        }
                    }
                    else
                    {
                        activeClient = null;
                        if (responder.Completed)
                        {
                            EmitLog("info", "ble", "配对完成，手机已正常断开蓝牙。");
                            finishedTcs.TrySetResult(true);
                        }
                        else
                        {
                            EmitLog("warn", "ble", "手机在配对完成前断开了连接，已重置会话等待重连。");
                            ownerId = null;
                            currentSteps = 0;
                            responder.Disconnected();
                            EmitStatus(new PairingStatusSnapshot(
                                "advertising",
                                0,
                                $"正在无线广播 {Environment.MachineName}，等待手机 Muse App 扫描…",
                                session.NodeId,
                                session.Mac,
                                null,
                                null,
                                null,
                                0));
                        }
                    }
                }
            };

            tx.ReadRequested += async (_, e) =>
            {
                using var deferral = e.GetDeferral();
                var req = await e.GetRequestAsync();
                if (req is null) return;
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
                        ? $"分片 {data[1] + 1}/{data[2]}"
                        : "单包";
                    EmitLog("info", "rx", $"收到 {data.Length}B（{hdr}, {req.Option}）", isRaw: true);

                    PairingResponder.StepResult step;
                    int mtu;
                    lock (stateLock)
                    {
                        if (activeClient is not null)
                            negotiatedMtu = Math.Clamp((int)activeClient.Session.MaxPduSize, 23, 517);
                        mtu = negotiatedMtu;
                        step = responder.Receive(data);
                    }

                    var (newStepCount, stepLabel, phase) = step.LastAction switch
                    {
                        "get_device_info" => (2, "已返回设备信息，等待密钥协商…", "connected"),
                        "pairing_client_hello" => (3, "P-256 加密握手完成，等待手机确认…", "connected"),
                        "pairing_client_finished" => (4, "SDK Token 已加密回传，等待 Wi-Fi 步骤…", "connected"),
                        "wifi_scan" => (5, "已响应 Wi-Fi 扫描，请在手机点击「Use current connection」", "connected"),
                        "chunk_buffered" => (5, "正在接收加密配对凭证分片…", "connected"),
                        "provision_v2" => (5, "已收到完整配对凭证，正在向 Muse 云端验真…", "verifying"),
                        _ => (currentSteps, CurrentStatus.CurrentStepLabel, CurrentStatus.Phase),
                    };

                    if (step.LastAction != "chunk_buffered")
                        EmitLog("info", "pair", $"步骤 [{step.LastAction}] -> {stepLabel}");

                    currentSteps = Math.Max(currentSteps, newStepCount);
                    EmitStatus(new PairingStatusSnapshot(
                        phase,
                        currentSteps,
                        stepLabel,
                        session.NodeId,
                        session.Mac,
                        null,
                        null,
                        null,
                        mtu));

                    if (step.Outgoing.Count > 0)
                        await EnqueueOutgoingAsync(step.Outgoing, mtu);

                    if (step.Provisioned is { } record)
                    {
                        EmitLog("info", "verify", $"正在调用 /fetch_vms 校验凭证（node_id={record.NodeId}）…");
                        var (ok, vmName, errMsg) = await VerifyFetchVmsAsync(record, ct);
                        List<PairingResponder.Outgoing> verdictMsgs;
                        lock (stateLock) verdictMsgs = responder.Verified(ok);
                        await EnqueueOutgoingAsync(verdictMsgs, mtu);

                        if (ok)
                        {
                            lock (_lifecycleLock) _lastVerifiedRecord = record;
                            // Minimal PairingFile-compatible JSON (omits empty/default fields & sdk_token so QR stays sparse and easy to scan).
                            var qrPayload = BuildCompactQrPayload(record);
                            EmitLog("ok", "verify", $"Muse 云端验真通过！VM = {vmName}，已回传 auth_ok 并生成内存二维码（{qrPayload.Length}B）。");
                            EmitStatus(new PairingStatusSnapshot(
                                "completed",
                                6,
                                "配对成功！请用 Android 端扫码导入凭证",
                                record.NodeId,
                                session.Mac,
                                vmName,
                                null,
                                qrPayload,
                                mtu));

                            _ = Task.Run(async () =>
                            {
                                await Task.Delay(3000, CancellationToken.None);
                                finishedTcs.TrySetResult(true);
                            });
                        }
                        else
                        {
                            var failMsg = $"Muse 云端验真失败：{errMsg}";
                            EmitLog("error", "verify", failMsg);
                            EmitStatus(new PairingStatusSnapshot(
                                "error",
                                currentSteps,
                                failMsg,
                                record.NodeId,
                                session.Mac,
                                null,
                                failMsg,
                                null,
                                mtu));
                        }
                    }
                }
                catch (OperationCanceledException) { }
                catch (Exception ex)
                {
                    EmitLog("error", "rx", $"处理蓝牙报文异常：{ex.Message}");
                }
                finally
                {
                    rxGate.Release();
                }
            };

            var advStarted = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
            provider.AdvertisementStatusChanged += (_, e) =>
            {
                EmitLog("info", "ble", $"广播状态变更：{e.Status}（Error={e.Error}）", isRaw: true);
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

            EmitLog("ok", "ble", $"已启动无线蓝牙广播，广播名称：{Environment.MachineName}");
            EmitStatus(new PairingStatusSnapshot(
                "advertising",
                0,
                $"正在无线广播 {Environment.MachineName}，请打开手机 Muse App 添加设备",
                session.NodeId,
                session.Mac,
                null,
                null,
                null,
                0));

            var txTask = Task.Run(async () =>
            {
                try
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
                        EmitLog(
                            res.Status == GattCommunicationStatus.Success ? "info" : "warn",
                            "tx",
                            $"Notify #{sent}（{pkt.Length}B）-> {res.Status}",
                            isRaw: true);
                        await Task.Delay(12, ct);
                    }
                }
                catch (OperationCanceledException) { }
            }, ct);

            using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(5));
            using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct, timeout.Token);

            try
            {
                await finishedTcs.Task.WaitAsync(linked.Token);
            }
            catch (OperationCanceledException)
            {
                if (timeout.IsCancellationRequested && !ct.IsCancellationRequested)
                {
                    const string msg = "等待超时（5 分钟未完成配对），已自动停止广播。";
                    EmitLog("warn", "ble", msg);
                    EmitStatus(new PairingStatusSnapshot("idle", 0, msg, null, null, null, null, null, 0));
                }
                else
                {
                    EmitLog("info", "ble", "已停止蓝牙配对广播。");
                    if (CurrentStatus.Phase != "completed")
                        EmitStatus(new PairingStatusSnapshot("idle", 0, "已停止蓝牙广播", null, null, null, null, null, 0));
                }
            }

            txChannel.Writer.TryComplete();
            await txTask;
        }
        catch (Exception ex) when (ex is not OperationCanceledException)
        {
            EmitLog("error", "ble", $"蓝牙服务异常：{ex.Message}");
            EmitStatus(new PairingStatusSnapshot("error", 0, ex.Message, null, null, null, ex.Message, null, 0));
        }
        finally
        {
            try { provider?.StopAdvertising(); } catch { }
        }
    }

    private static async Task<(bool ok, string vmName, string err)> VerifyFetchVmsAsync(MusePairingRecord record, CancellationToken ct)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
        var url = $"{MuseBleConstants.ApiRoot(record.ApiUrlV2)}/fetch_vms";
        using var req = new HttpRequestMessage(HttpMethod.Get, url);
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", record.AccessToken);
        req.Headers.Add("X-API-Version", "1.0.0");
        req.Headers.TryAddWithoutValidation("User-Agent", "musebridge-windows/0.1.0");
        try
        {
            using var resp = await http.SendAsync(req, ct);
            var body = await resp.Content.ReadAsByteArrayAsync(ct);
            if (!resp.IsSuccessStatusCode)
                return (false, "", $"HTTP {(int)resp.StatusCode}");
            var root = MuseJsonUtil.ParseObject(body);
            if (root?["vm_list"] is not JsonArray list || list.Count == 0)
                return (false, "", "账号下暂无可用 Muse VM");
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

    private static string BuildCompactQrPayload(MusePairingRecord record)
    {
        var obj = new JsonObject
        {
            ["node_id"] = record.NodeId,
            ["access_token"] = record.AccessToken,
            ["refresh_token"] = record.RefreshToken,
        };
        if (!string.IsNullOrWhiteSpace(record.PreferredVmId))
            obj["preferred_vm_id"] = record.PreferredVmId;
        if (!string.IsNullOrWhiteSpace(record.ApiUrlV2) &&
            !string.Equals(record.ApiUrlV2, MuseBleConstants.DefaultApiBase, StringComparison.OrdinalIgnoreCase))
            obj["api_url_v2"] = record.ApiUrlV2;
        if (!string.IsNullOrWhiteSpace(record.NoiseHost) &&
            !string.Equals(record.NoiseHost, MuseBleConstants.DefaultNoiseHost, StringComparison.OrdinalIgnoreCase))
            obj["noise_host"] = record.NoiseHost;
        return JsonSerializer.Serialize(obj, new JsonSerializerOptions { WriteIndented = false });
    }

    public void Dispose()
    {
        try { StopAsync().GetAwaiter().GetResult(); } catch { }
    }
}
