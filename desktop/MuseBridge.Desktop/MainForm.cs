using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using MuseBridge.Desktop.Ble;
using MuseBridge.Desktop.Bridge;

namespace MuseBridge.Desktop;

public sealed class MainForm : Form
{
    private const string VirtualHostName = "app.musebridge.local";
    private readonly WebView2 _webView;
    private readonly WindowsBlePairingService _bleService;
    private readonly WebViewBridge _bridge;

    public MainForm()
    {
        Text = "MuseBridge — Windows 无线配对工作台";
        MinimumSize = new Size(940, 650);
        Size = new Size(1120, 740);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(248, 250, 252);

        _bleService = new WindowsBlePairingService();
        _webView = new WebView2
        {
            Dock = DockStyle.Fill,
            DefaultBackgroundColor = Color.Transparent,
        };
        Controls.Add(_webView);

        _bridge = new WebViewBridge(this, _webView, _bleService);
        Shown += async (_, _) => await InitializeWebViewAsync();
        FormClosing += (_, _) => _bleService.Dispose();
    }

    private async Task InitializeWebViewAsync()
    {
        try
        {
            var userDataDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "MuseBridge",
                "WebView2");
            Directory.CreateDirectory(userDataDir);

            var env = await CoreWebView2Environment.CreateAsync(null, userDataDir);
            await _webView.EnsureCoreWebView2Async(env);

            var core = _webView.CoreWebView2;
            core.Settings.AreDefaultContextMenusEnabled = false;
            core.Settings.AreDevToolsEnabled = true;
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.IsZoomControlEnabled = false;

            core.WebMessageReceived += async (_, args) =>
            {
                await _bridge.HandleMessageAsync(args.WebMessageAsJson);
            };

            var devUrl = Environment.GetEnvironmentVariable("MUSEBRIDGE_DEV_URL");
            if (!string.IsNullOrWhiteSpace(devUrl))
            {
                core.Navigate(devUrl);
                return;
            }

            var wwwroot = Path.Combine(AppContext.BaseDirectory, "wwwroot");
            if (!Directory.Exists(wwwroot) || !File.Exists(Path.Combine(wwwroot, "index.html")))
            {
                core.NavigateToString(
                    "<html><body style='font-family:Segoe UI,sans-serif;padding:32px;color:#0f172a'>" +
                    "<h2>前端资源尚未构建</h2>" +
                    "<p>请先在 <code>desktop/web</code> 目录执行 <code>npm run build</code>，然后重新生成桌面端。</p>" +
                    "</body></html>");
                return;
            }

            core.SetVirtualHostNameToFolderMapping(
                VirtualHostName,
                wwwroot,
                CoreWebView2HostResourceAccessKind.Allow);
            core.Navigate($"https://{VirtualHostName}/index.html");
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                $"初始化 WebView2 界面失败：{ex.Message}\n\n请确认系统已安装 Microsoft Edge WebView2 Runtime。",
                "MuseBridge 启动失败",
                MessageBoxButtons.OK,
                MessageBoxIcon.Error);
        }
    }
}
