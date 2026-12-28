using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace MuseBridge.Desktop.Ble;

internal sealed class MusePairingException(string status) : Exception(status)
{
    public string Status { get; } = status;
}

internal static class MuseBleConstants
{
    public static readonly Guid ServiceUuid = Guid.Parse("7fdd3d1c-38ea-46cf-8b46-314ecf5f240c");
    public static readonly Guid RxUuid = Guid.Parse("4d593029-28a2-4a6e-a1f0-3c2d5e8f9b01");
    public static readonly Guid TxUuid = Guid.Parse("d75dc4ca-7b2b-4e9c-8f0a-1d2e3f4a5b6c");
    public const string DefaultApiBase = "https://api.muse.ai";
    public const string DefaultNoiseHost = "hatch.metaaivm.com";

    public static readonly HashSet<string> AllowedApiUrls = new(StringComparer.Ordinal)
    {
        "https://api.muse.ai",
        "https://hatch-api.meta.ai",
    };

    public static readonly HashSet<string> AllowedNoiseHosts = new(StringComparer.Ordinal)
    {
        "hatch.metaaivm.com",
    };

    public static bool ApiAllowed(string? url) => string.IsNullOrEmpty(url) || AllowedApiUrls.Contains(url);
    public static bool NoiseAllowed(string? host) => string.IsNullOrEmpty(host) || AllowedNoiseHosts.Contains(host);

    public static string ApiRoot(string? apiUrlV2)
    {
        var chosen = ApiAllowed(apiUrlV2) ? (apiUrlV2 ?? "") : "";
        var b = string.IsNullOrEmpty(chosen) ? DefaultApiBase : chosen;
        return b.TrimEnd('/');
    }
}

internal static class MuseBase64Url
{
    public static string Encode(byte[] data) =>
        Convert.ToBase64String(data).Replace('+', '-').Replace('/', '_').TrimEnd('=');

    public static byte[] Decode(string? text, int maxChars = 4096)
    {
        if (string.IsNullOrEmpty(text) || text.Length > maxChars || text.Length % 4 == 1)
            throw new MusePairingException("error_pairing_invalid_hello");
        foreach (var ch in text)
        {
            var ok = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') ||
                     (ch >= '0' && ch <= '9') || ch == '-' || ch == '_';
            if (!ok) throw new MusePairingException("error_pairing_invalid_hello");
        }
        var padded = text.Replace('-', '+').Replace('_', '/');
        padded += (padded.Length % 4) switch { 2 => "==", 3 => "=", _ => "" };
        try { return Convert.FromBase64String(padded); }
        catch { throw new MusePairingException("error_pairing_invalid_hello"); }
    }
}

internal static class MuseJsonUtil
{
    private static readonly JsonWriterOptions WriterOptions = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        Indented = false,
    };

    public static string SerializeSorted(JsonNode node)
    {
        using var ms = new MemoryStream();
        using (var writer = new Utf8JsonWriter(ms, WriterOptions))
        {
            WriteSorted(writer, node);
        }
        return Encoding.UTF8.GetString(ms.ToArray());
    }

    private static void WriteSorted(Utf8JsonWriter writer, JsonNode? node)
    {
        switch (node)
        {
            case null:
                writer.WriteNullValue();
                break;
            case JsonObject obj:
                writer.WriteStartObject();
                foreach (var kv in obj.OrderBy(kv => kv.Key, StringComparer.Ordinal))
                {
                    writer.WritePropertyName(kv.Key);
                    WriteSorted(writer, kv.Value);
                }
                writer.WriteEndObject();
                break;
            case JsonArray arr:
                writer.WriteStartArray();
                foreach (var item in arr) WriteSorted(writer, item);
                writer.WriteEndArray();
                break;
            default:
                node.WriteTo(writer);
                break;
        }
    }

    public static JsonObject? ParseObject(byte[] utf8)
    {
        try
        {
            return JsonNode.Parse(utf8) as JsonObject;
        }
        catch
        {
            return null;
        }
    }

    public static string? Str(this JsonObject obj, string key) =>
        obj.TryGetPropertyValue(key, out var v) && v is JsonValue jv && jv.TryGetValue<string>(out var s) ? s : null;

    public static double? Num(this JsonObject obj, string key)
    {
        if (!obj.TryGetPropertyValue(key, out var v) || v is not JsonValue jv) return null;
        if (jv.TryGetValue<long>(out var l)) return l;
        if (jv.TryGetValue<double>(out var d)) return d;
        return null;
    }
}

internal static class MuseBleFraming
{
    public const byte ChunkMagic = 0xFE;
    public const int HeaderBytes = 3;
    public const int MaxPacketBytes = 160;
    public const int MaxChunks = 255;
    public const int MaxMessageBytes = 8192;

    public static List<byte[]> EncodeChunks(byte[] data, int mtu = 23)
    {
        var notifyMax = Math.Min(mtu > 3 ? mtu - 3 : 20, MaxPacketBytes);
        var usable = Math.Max(1, notifyMax - HeaderBytes);
        if (data.Length == 0) return [new byte[] { ChunkMagic, 0, 1 }];
        var total = (data.Length + usable - 1) / usable;
        if (total > MaxChunks) throw new MusePairingException("error_payload_too_large");
        var packets = new List<byte[]>(total);
        for (var i = 0; i < total; i++)
        {
            var start = i * usable;
            var len = Math.Min(usable, data.Length - start);
            var pkt = new byte[HeaderBytes + len];
            pkt[0] = ChunkMagic;
            pkt[1] = (byte)i;
            pkt[2] = (byte)total;
            Buffer.BlockCopy(data, start, pkt, HeaderBytes, len);
            packets.Add(pkt);
        }
        return packets;
    }
}

internal sealed class MuseBleChunkAssembler(int maxBytes = MuseBleFraming.MaxMessageBytes)
{
    private MemoryStream _buf = new();
    private int _total;
    private int _next;

    public void Reset()
    {
        _buf = new MemoryStream();
        _total = 0;
        _next = 0;
    }

    public byte[]? Feed(byte[] packet)
    {
        if (packet.Length < MuseBleFraming.HeaderBytes || packet[0] != MuseBleFraming.ChunkMagic)
            return packet;
        var index = packet[1];
        var tot = packet[2];
        var fragLen = packet.Length - MuseBleFraming.HeaderBytes;
        if (tot == 0) { Reset(); return null; }
        if (index == 0 || tot != _total) { Reset(); _total = tot; }
        if (index != _next || index >= _total) { Reset(); return null; }
        if (_buf.Length + fragLen > maxBytes) { Reset(); return null; }
        _buf.Write(packet, MuseBleFraming.HeaderBytes, fragLen);
        _next = index + 1;
        if (_next < _total) return null;
        var msg = _buf.ToArray();
        Reset();
        return msg;
    }
}

internal sealed record MusePairingRecord(
    string NodeId,
    string AccessToken,
    string RefreshToken,
    string Username,
    string ApiUrl,
    string ApiUrlV2,
    string NoiseHost,
    string PreferredVmId,
    string? SdkToken)
{
    public JsonObject ToJson()
    {
        var obj = new JsonObject
        {
            ["node_id"] = NodeId,
            ["access_token"] = AccessToken,
            ["refresh_token"] = RefreshToken,
            ["username"] = Username,
            ["api_url"] = ApiUrl,
            ["api_url_v2"] = ApiUrlV2,
            ["noise_host"] = NoiseHost,
            ["preferred_vm_id"] = PreferredVmId,
        };
        if (!string.IsNullOrEmpty(SdkToken)) obj["sdk_token"] = SdkToken;
        return obj;
    }
}

internal sealed class MusePairingSession
{
    public const int Version = 5;
    public const string Model = "hatch_link";
    public const string CipherSuite = "p256-hkdf-sha256-aes-gcm-v1";
    public const string PolicyApp = "confirm_app";
    public const string AuthCommunity = "none";
    public const string RecordLabel = "hatch-link ble setup v1";
    private static readonly byte[] SessionIdLabel = Encoding.UTF8.GetBytes("hatch-link session id v1");

    public enum SessionState { Idle, WaitClientFinished, Ready, Provisioning }

    public string NodeId { get; }
    public string DeviceId { get; }
    public string Mac { get; }
    public string FirmwareVersion { get; }
    private readonly string? _sdkToken;

    public SessionState State { get; private set; } = SessionState.Idle;
    private byte[]? _rxKey;
    private byte[]? _txKey;
    private string _sessionIdB64 = "";
    private ulong _rxCounter;
    private ulong _txCounter;

    public bool IsConfirmed => State is SessionState.Ready or SessionState.Provisioning;

    public MusePairingSession(string nodeId, string deviceId, string mac, string firmwareVersion, string? sdkToken)
    {
        NodeId = nodeId;
        DeviceId = deviceId;
        Mac = mac;
        FirmwareVersion = string.IsNullOrEmpty(firmwareVersion) ? "unknown" : firmwareVersion;
        _sdkToken = sdkToken;
    }

    public static MusePairingSession CreateRandom(string sdkToken, string appVersion)
    {
        var rand = RandomNumberGenerator.GetBytes(3);
        var hex6 = Convert.ToHexString(rand).ToLowerInvariant();
        var mac = $"02:ad:70:{hex6[..2]}:{hex6[2..4]}:{hex6[4..6]}";
        return new MusePairingSession($"gadget-{hex6}", $"hatch-link:{mac}", mac, appVersion, sdkToken);
    }

    public void Reset()
    {
        State = SessionState.Idle;
        if (_rxKey is not null) CryptographicOperations.ZeroMemory(_rxKey);
        if (_txKey is not null) CryptographicOperations.ZeroMemory(_txKey);
        _rxKey = null;
        _txKey = null;
        _sessionIdB64 = "";
        _rxCounter = 0;
        _txCounter = 0;
    }

    public JsonObject DeviceInfo(bool networkReady = true) => new()
    {
        ["type"] = "device_info",
        ["node_id"] = NodeId,
        ["version"] = FirmwareVersion,
        ["device_id"] = DeviceId,
        ["mac"] = Mac,
        ["model"] = Model,
        ["pairing_protocol"] = Version,
        ["pairing_auth"] = AuthCommunity,
        ["pairing_auth_epoch"] = 0,
        ["pairing_policy"] = PolicyApp,
        ["build_sha"] = "",
        ["network_ready"] = networkReady,
    };

    public JsonObject HandleHello(JsonObject message)
    {
        if (message.Num("version") != Version ||
            message.Str("pairing_auth") != AuthCommunity ||
            message.Str("pairing_policy") != PolicyApp)
        {
            throw new MusePairingException("error_pairing_invalid_hello");
        }

        Reset();
        byte[] mobilePub, mobileNonce, shared, devicePub;
        try
        {
            mobilePub = MuseBase64Url.Decode(message.Str("mobile_pub"));
            mobileNonce = MuseBase64Url.Decode(message.Str("mobile_nonce"));
            if (mobilePub.Length != 65 || mobilePub[0] != 0x04 || mobileNonce.Length != 16)
                throw new MusePairingException("error_pairing_invalid_hello");

            using var deviceKey = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
            devicePub = ExportUncompressedPub(deviceKey);

            using var peerKey = ECDiffieHellman.Create(new ECParameters
            {
                Curve = ECCurve.NamedCurves.nistP256,
                Q = new ECPoint
                {
                    X = mobilePub[1..33],
                    Y = mobilePub[33..65],
                },
            });
            shared = deviceKey.DeriveRawSecretAgreement(peerKey.PublicKey);
        }
        catch (MusePairingException)
        {
            Reset();
            throw;
        }
        catch
        {
            Reset();
            throw new MusePairingException("error_pairing_invalid_hello");
        }

        var devNonce = RandomNumberGenerator.GetBytes(16);
        var mobilePubB64 = MuseBase64Url.Encode(mobilePub);
        var devicePubB64 = MuseBase64Url.Encode(devicePub);
        var mobileNonceB64 = MuseBase64Url.Encode(mobileNonce);
        var deviceNonceB64 = MuseBase64Url.Encode(devNonce);

        var transcript = string.Join('\n',
            $"hatch-link-pairing-v{Version}",
            $"version={Version}",
            "initiator_role=mobile",
            "responder_role=link",
            $"device_id={DeviceId}",
            $"node_id={NodeId}",
            $"mac={Mac}",
            $"model={Model}",
            $"firmware_version={FirmwareVersion}",
            $"selected_cipher_suite={CipherSuite}",
            $"pairing_auth={AuthCommunity}",
            "pairing_auth_epoch=0",
            $"pairing_policy={PolicyApp}",
            "confirm_timeout_seconds=0",
            $"mobile_pub={mobilePubB64}",
            $"device_pub={devicePubB64}",
            $"mobile_nonce={mobileNonceB64}",
            $"device_nonce={deviceNonceB64}");

        var transcriptHash = SHA256.HashData(Encoding.UTF8.GetBytes(transcript));
        var (mobileTx, mobileRx, sessionId) = DeriveSessionKeys(shared, mobileNonce, devNonce, transcriptHash);
        CryptographicOperations.ZeroMemory(shared);

        _rxKey = mobileTx;
        _txKey = mobileRx;
        _sessionIdB64 = MuseBase64Url.Encode(sessionId);
        State = SessionState.WaitClientFinished;

        return new JsonObject
        {
            ["type"] = "pairing_ready",
            ["version"] = Version,
            ["device_id"] = DeviceId,
            ["node_id"] = NodeId,
            ["mac"] = Mac,
            ["model"] = Model,
            ["firmware_version"] = FirmwareVersion,
            ["pairing_auth"] = AuthCommunity,
            ["pairing_auth_epoch"] = 0,
            ["pairing_policy"] = PolicyApp,
            ["device_pub"] = devicePubB64,
            ["device_nonce"] = deviceNonceB64,
            ["transcript_hash"] = MuseBase64Url.Encode(transcriptHash),
            ["session_id"] = _sessionIdB64,
        };
    }

    public string Decrypt(JsonObject envelope)
    {
        if (State == SessionState.Idle || _rxKey is null)
        {
            Reset();
            throw new MusePairingException("error_pairing_decrypt");
        }
        try
        {
            var counterText = envelope.Str("counter");
            if (string.IsNullOrEmpty(counterText) || !counterText.All(char.IsAsciiDigit) ||
                !ulong.TryParse(counterText, out var counter) ||
                envelope.Str("session_id") != _sessionIdB64 ||
                counter != _rxCounter)
            {
                throw new MusePairingException("error_pairing_decrypt");
            }

            var ct = MuseBase64Url.Decode(envelope.Str("ciphertext"), maxChars: 16384);
            var tag = MuseBase64Url.Decode(envelope.Str("tag"));
            if (tag.Length != 16) throw new MusePairingException("error_pairing_decrypt");

            var nonce = RecordNonce(0, _rxCounter);
            var aad = RecordAad(_sessionIdB64, 0, _rxCounter);
            var pt = new byte[ct.Length];
            using (var aes = new AesGcm(_rxKey, 16))
            {
                aes.Decrypt(nonce, ct, tag, pt, aad);
            }
            var text = new UTF8Encoding(false, true).GetString(pt);
            _rxCounter++;
            return text;
        }
        catch
        {
            Reset();
            throw new MusePairingException("error_pairing_decrypt");
        }
    }

    public bool HandleClientFinished(JsonObject command)
    {
        if (command.Count != 1 || command.Str("action") != "pairing_client_finished" ||
            State != SessionState.WaitClientFinished || _rxCounter != 1)
        {
            Reset();
            return false;
        }
        State = SessionState.Ready;
        return true;
    }

    public bool MarkProvisioning()
    {
        if (State == SessionState.Ready) State = SessionState.Provisioning;
        return State == SessionState.Provisioning;
    }

    public JsonObject? EncryptJson(string plaintext)
    {
        if (State == SessionState.Idle || _txKey is null) return null;
        var counter = _txCounter;
        var pt = Encoding.UTF8.GetBytes(plaintext);
        var ct = new byte[pt.Length];
        var tag = new byte[16];
        using (var aes = new AesGcm(_txKey, 16))
        {
            aes.Encrypt(RecordNonce(1, counter), pt, ct, tag, RecordAad(_sessionIdB64, 1, counter));
        }
        _txCounter++;
        return new JsonObject
        {
            ["type"] = "pairing_encrypted",
            ["session_id"] = _sessionIdB64,
            ["counter"] = counter.ToString(),
            ["ciphertext"] = MuseBase64Url.Encode(ct),
            ["tag"] = MuseBase64Url.Encode(tag),
        };
    }

    public JsonObject? EncryptStatus(string status)
    {
        var msg = new JsonObject
        {
            ["type"] = "status",
            ["status"] = status,
        };
        if (!string.IsNullOrEmpty(_sdkToken) && status == "pairing_confirmed")
            msg["sdk_token"] = _sdkToken;
        return EncryptJson(MuseJsonUtil.SerializeSorted(msg));
    }

    public static byte[] ExportUncompressedPub(ECDiffieHellman key)
    {
        var p = key.ExportParameters(false);
        var pub = new byte[65];
        pub[0] = 0x04;
        CopyFixed32(p.Q.X!, pub.AsSpan(1, 32));
        CopyFixed32(p.Q.Y!, pub.AsSpan(33, 32));
        return pub;
    }

    private static void CopyFixed32(byte[] src, Span<byte> dst)
    {
        if (src.Length == 32) src.CopyTo(dst);
        else if (src.Length < 32) src.CopyTo(dst[(32 - src.Length)..]);
        else src.AsSpan(src.Length - 32, 32).CopyTo(dst);
    }

    public static (byte[] mobileTx, byte[] mobileRx, byte[] sessionId) DeriveSessionKeys(
        byte[] ecdhSecret, byte[] mobileNonce, byte[] deviceNonce, byte[] transcriptHash)
    {
        var salt = Sha256Concat(mobileNonce, deviceNonce, transcriptHash);
        var sessionSecret = HKDF.DeriveKey(HashAlgorithmName.SHA256, ecdhSecret, 32, salt, Encoding.UTF8.GetBytes(RecordLabel));
        var mobileTx = HKDF.Expand(HashAlgorithmName.SHA256, sessionSecret, 32, Encoding.UTF8.GetBytes("mobile->device"));
        var mobileRx = HKDF.Expand(HashAlgorithmName.SHA256, sessionSecret, 32, Encoding.UTF8.GetBytes("device->mobile"));
        var sessionId = Sha256Concat(SessionIdLabel, transcriptHash, ecdhSecret)[..16];
        CryptographicOperations.ZeroMemory(sessionSecret);
        return (mobileTx, mobileRx, sessionId);
    }

    public static byte[] RecordNonce(byte direction, ulong counter)
    {
        var iv = new byte[12];
        iv[0] = direction;
        BinaryPrimitives.WriteUInt64BigEndian(iv.AsSpan(4, 8), counter);
        return iv;
    }

    public static byte[] RecordAad(string sessionIdB64, byte direction, ulong counter) =>
        Encoding.UTF8.GetBytes($"{RecordLabel}|{sessionIdB64}|{(direction == 0 ? "m2d" : "d2m")}|{counter}");

    private static byte[] Sha256Concat(params byte[][] parts)
    {
        using var sha = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        foreach (var p in parts) sha.AppendData(p);
        return sha.GetHashAndReset();
    }
}

internal sealed class PairingResponder
{
    private static readonly HashSet<string> Sensitive = new(StringComparer.Ordinal)
    {
        "provision", "provision_v2", "wifi_scan", "ota", "device.ota", "unpair", "set_wifi", "set_auth"
    };

    public abstract record Outgoing
    {
        public abstract List<byte[]> ToPackets(int mtu);
        public sealed record Json(JsonObject Message) : Outgoing
        {
            public override List<byte[]> ToPackets(int mtu) =>
                MuseBleFraming.EncodeChunks(Encoding.UTF8.GetBytes(MuseJsonUtil.SerializeSorted(Message)), mtu);
        }
        public sealed record RawStatus(string Status) : Outgoing
        {
            public override List<byte[]> ToPackets(int mtu) => [Encoding.UTF8.GetBytes(Status)];
        }
    }

    public sealed record StepResult(List<Outgoing> Outgoing, MusePairingRecord? Provisioned, string LastAction);

    public MusePairingSession Session { get; }
    private readonly string _sdkToken;
    private readonly MuseBleChunkAssembler _assembler = new();
    private bool _plaintextBlocked;
    public bool Completed { get; private set; }

    public PairingResponder(MusePairingSession session, string sdkToken)
    {
        Session = session;
        _sdkToken = sdkToken;
    }

    public StepResult Receive(byte[] write)
    {
        var message = _assembler.Feed(write);
        if (message is null) return new StepResult([], null, "chunk_buffered");
        var outgoing = new List<Outgoing>();
        var (record, action) = Handle(message, decrypted: false, outgoing);
        return new StepResult(outgoing, record, action);
    }

    public List<Outgoing> Verified(bool ok)
    {
        if (ok) Completed = true;
        return [MakeStatus(ok ? "auth_ok" : "error_auth_failed")];
    }

    public void Disconnected()
    {
        if (Completed) return;
        _assembler.Reset();
        _plaintextBlocked = false;
        Session.Reset();
    }

    private (MusePairingRecord? record, string action) Handle(byte[] raw, bool decrypted, List<Outgoing> outgoing)
    {
        var obj = MuseJsonUtil.ParseObject(raw);
        if (obj is null) { outgoing.Add(MakeStatus("error_invalid_command")); return (null, "invalid_json"); }
        var action = obj.Str("action") ?? "";

        if (!decrypted && action == "pairing_client_hello")
        {
            try
            {
                outgoing.Add(new Outgoing.Json(Session.HandleHello(obj)));
                _plaintextBlocked = true;
            }
            catch (MusePairingException ex) { outgoing.Add(MakeStatus(ex.Status)); }
            return (null, action);
        }
        if (!decrypted && action == "pairing_encrypted")
        {
            try
            {
                var inner = Session.Decrypt(obj);
                return Handle(Encoding.UTF8.GetBytes(inner), decrypted: true, outgoing);
            }
            catch (MusePairingException ex) { outgoing.Add(MakeStatus(ex.Status)); }
            return (null, "pairing_encrypted_err");
        }
        if (action == "get_device_info")
        {
            outgoing.Add(new Outgoing.Json(Session.DeviceInfo(networkReady: true)));
            return (null, action);
        }
        if (!decrypted && _plaintextBlocked) return (null, $"blocked_plaintext:{action}");
        if (!decrypted && Sensitive.Contains(action))
        {
            outgoing.Add(MakeStatus("error_encryption_required"));
            return (null, action);
        }
        if (decrypted && action == "pairing_client_finished")
        {
            outgoing.Add(MakeStatus(Session.HandleClientFinished(obj) ? "pairing_confirmed" : "error_pairing_decrypt"));
            return (null, action);
        }
        if (decrypted && Sensitive.Contains(action) && !Session.IsConfirmed)
        {
            outgoing.Add(MakeStatus("error_pairing_confirm_required"));
            return (null, action);
        }
        if (decrypted && action == "wifi_scan")
        {
            var wifiResp = new JsonObject
            {
                ["type"] = "wifi_scan_result",
                ["networks"] = new JsonArray
                {
                    new JsonObject
                    {
                        ["ssid"] = "Use current connection",
                        ["rssi"] = -40,
                        ["secure"] = false,
                    }
                }
            };
            var enc = Session.EncryptJson(MuseJsonUtil.SerializeSorted(wifiResp));
            if (enc is not null) outgoing.Add(new Outgoing.Json(enc));
            return (null, action);
        }
        if (decrypted && action == "provision_v2")
        {
            return (Provision(obj, outgoing), action);
        }

        outgoing.Add(MakeStatus("error_unknown_action"));
        return (null, $"unknown:{action}");
    }

    private MusePairingRecord? Provision(JsonObject cmd, List<Outgoing> outgoing)
    {
        string S(string k) => cmd.Str(k) ?? "";
        if (cmd.Str("ssid") is null || cmd.Str("password") is null ||
            string.IsNullOrEmpty(S("access_token")) || string.IsNullOrEmpty(S("refresh_token")) ||
            S("token_type") != "device")
        {
            outgoing.Add(MakeStatus("error_missing_credentials"));
            return null;
        }
        var apiUrl = S("api_url");
        var apiUrlV2 = S("api_url_v2");
        var noiseHost = S("noise_host");
        if (!MuseBleConstants.ApiAllowed(apiUrl) || !MuseBleConstants.ApiAllowed(apiUrlV2) || !MuseBleConstants.NoiseAllowed(noiseHost))
        {
            outgoing.Add(MakeStatus("error_invalid_host"));
            return null;
        }
        if (!Session.MarkProvisioning())
        {
            outgoing.Add(MakeStatus("error_pairing_confirm_required"));
            return null;
        }
        outgoing.Add(MakeStatus("wifi_connecting"));
        outgoing.Add(MakeStatus("wifi_connected"));
        return new MusePairingRecord(
            NodeId: Session.NodeId,
            AccessToken: S("access_token"),
            RefreshToken: S("refresh_token"),
            Username: S("username"),
            ApiUrl: apiUrl,
            ApiUrlV2: string.IsNullOrEmpty(apiUrlV2) ? MuseBleConstants.DefaultApiBase : apiUrlV2,
            NoiseHost: string.IsNullOrEmpty(noiseHost) ? MuseBleConstants.DefaultNoiseHost : noiseHost,
            PreferredVmId: SanitizePreferredVm(cmd.Str("preferred_vm_id")),
            SdkToken: _sdkToken);
    }

    private Outgoing MakeStatus(string status) =>
        Session.EncryptStatus(status) is { } enc ? new Outgoing.Json(enc) : new Outgoing.RawStatus(status);

    private static string SanitizePreferredVm(string? value)
    {
        if (string.IsNullOrEmpty(value) || value.Length > 64) return "";
        return value.All(c => c >= 0x21 && c <= 0x7E) ? value : "";
    }
}
