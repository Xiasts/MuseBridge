using System.Diagnostics;
using System.Text;
using System.Text.Json;
using Microsoft.Web.WebView2.WinForms;
using MuseBridge.Desktop.Ble;
using MuseBridge.Desktop.Sys;

namespace MuseBridge.Desktop.Bridge;

public sealed class WebViewBridge
{
    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
    };

    private readonly Form _hostForm;
    private readonly WebView2 _webView;
    private readonly WindowsBlePairingService _bleService;

    public WebViewBridge(Form hostForm, WebView2 webView, WindowsBlePairingService bleService)
    {
        _hostForm = hostForm;
        _webView = webView;
        _bleService = bleService;

        _bleService.StatusChanged += status => PostEvent("pairing.status", status);
        _bleService.LogEmitted += log => PostEvent("pairing.log", log);
    }

    public async Task HandleMessageAsync(string rawJson)
    {
        string? reqId = null;
        string? method = null;
        JsonElement paramsEl = default;

        try
        {
            using var doc = JsonDocument.Parse(rawJson);
            var root = doc.RootElement;
            reqId = root.TryGetProperty("id", out var idProp) ? idProp.GetString() : null;
            method = root.TryGetProperty("method", out var mProp) ? mProp.GetString() : null;
            if (root.TryGetProperty("params", out var pProp))
                paramsEl = pProp.Clone();
        }
        catch (Exception ex)
        {
            PostResponse(reqId, false, null, $"消息格式错误：{ex.Message}");
            return;
        }

        try
        {
            object? result = method switch
            {
                "env.inspect" => await EnvironmentInspector.InspectAsync(),
                "pairing.status" => _bleService.CurrentStatus,
                "pairing.start" => await HandleStartPairingAsync(paramsEl),
                "pairing.stop" => await HandleStopPairingAsync(),
                "pairing.clearSecret" => HandleClearSecret(),
                "pairing.exportJson" => HandleExportJson(),
                "host.switchToMgWin" => await HostNameManager.SwitchToPairingNameAsync(),
                "host.restoreOriginal" => await HandleRestoreHostAsync(paramsEl),
                "system.openUrl" => HandleOpenUrl(paramsEl),
                _ => throw new InvalidOperationException($"未知指令：{method}"),
            };

            PostResponse(reqId, true, result, null);
        }
        catch (Exception ex)
        {
            PostResponse(reqId, false, null, ex.Message);
        }
    }

    private async Task<object> HandleStartPairingAsync(JsonElement p)
    {
        var token = p.ValueKind == JsonValueKind.Object && p.TryGetProperty("sdkToken", out var t)
            ? t.GetString() ?? ""
            : "";
        await _bleService.StartAsync(token);
        return new { started = true };
    }

    private async Task<object> HandleStopPairingAsync()
    {
        await _bleService.StopAsync();
        return new { stopped = true };
    }

    private object HandleClearSecret()
    {
        _bleService.ClearSecret();
        return new { cleared = true };
    }

    private object HandleExportJson()
    {
        var record = _bleService.LastVerifiedRecord;
        if (record is null)
            throw new InvalidOperationException("当前内存中没有已验真的配对凭证，请先完成配对。");

        string? chosenPath = null;
        _hostForm.Invoke(() =>
        {
            using var dlg = new SaveFileDialog
            {
                Title = "导出 Muse 配对凭证（请妥善保管，导入手机后建议删除）",
                FileName = "muse-pairing.json",
                Filter = "JSON 文件 (*.json)|*.json",
                OverwritePrompt = true,
            };
            if (dlg.ShowDialog(_hostForm) == DialogResult.OK)
                chosenPath = dlg.FileName;
        });

        if (string.IsNullOrEmpty(chosenPath))
            return new { exported = false, path = "" };

        var json = JsonSerializer.Serialize(record.ToJson(), new JsonSerializerOptions { WriteIndented = true });
        File.WriteAllText(chosenPath, json, new UTF8Encoding(false));
        return new { exported = true, path = chosenPath };
    }

    private static async Task<HostNameActionResult> HandleRestoreHostAsync(JsonElement p)
    {
        var customName = p.ValueKind == JsonValueKind.Object && p.TryGetProperty("customName", out var c)
            ? c.GetString()
            : null;
        return await HostNameManager.RestoreOriginalNameAsync(customName);
    }

    private static object HandleOpenUrl(JsonElement p)
    {
        var url = p.ValueKind == JsonValueKind.Object && p.TryGetProperty("url", out var u)
            ? u.GetString() ?? ""
            : "";
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new InvalidOperationException("仅允许打开受信任的 HTTPS 链接。");

        Process.Start(new ProcessStartInfo(uri.ToString()) { UseShellExecute = true });
        return new { opened = true };
    }

    private void PostResponse(string? id, bool ok, object? data, string? error)
    {
        if (string.IsNullOrEmpty(id)) return;
        PostJson(new { type = "response", id, ok, data, error });
    }

    private void PostEvent(string eventName, object payload)
    {
        PostJson(new { type = "event", name = eventName, payload });
    }

    private void PostJson(object obj)
    {
        var json = JsonSerializer.Serialize(obj, JsonOpts);
        if (_hostForm.IsDisposed || _webView.IsDisposed) return;

        void Send()
        {
            if (!_hostForm.IsDisposed && !_webView.IsDisposed && _webView.CoreWebView2 is not null)
                _webView.CoreWebView2.PostWebMessageAsJson(json);
        }

        if (_hostForm.InvokeRequired)
            _hostForm.BeginInvoke(Send);
        else
            Send();
    }
}
