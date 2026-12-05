using System.Text;
using System.Text.Json;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace Hita.EasLogin;

internal static class Program
{
    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length != 2 || args[0] is not ("DIRECT" or "PROXY")) return 3;
        try
        {
            // Probe the installed evergreen runtime; never download or attach to a user's browser profile.
            if (string.IsNullOrEmpty(CoreWebView2Environment.GetAvailableBrowserVersionString())) return 4;
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            using var login = new LoginWindow(args[0] == "PROXY", args[1]);
            Application.Run(login);
            return login.Result;
        }
        catch (Exception)
        {
            // The plugin reports a generic fallback. Never include paths, URLs or session data in errors.
            return 4;
        }
    }
}

internal sealed class LoginWindow : Form
{
    private const string DirectHost = "jw.hitsz.edu.cn";
    private const string ProxyHost = "jw-hitsz-edu-cn.hitsz.edu.cn";
    private const string CasHost = "ids.hit.edu.cn";
    private const string TrustHost = "trust.hitsz.edu.cn";
    private static readonly string[] AcademicPaths =
        ["/authentication/main", "/student_index", "/user/me", "/xszykb", "/xsxk"];
    private static readonly string[] LoginPaths =
        ["login", "authserver", "/portal", "/authentication/require", "/trust"];

    private readonly string _host;
    private readonly string _entry;
    private readonly string _profileDirectory;
    private readonly HashSet<string> _keys;
    private readonly WebView2 _view = new() { Dock = DockStyle.Fill };
    private readonly Label _status = new() { Text = "独立登录窗，只同步本次教务会话。", AutoSize = true };
    private readonly System.Windows.Forms.Timer _poll = new() { Interval = 750 };
    private Uri? _loaded;
    private ulong _navigation;
    private bool _reading;
    private bool _done;
    private readonly long _startedAt = Environment.TickCount64;

    public int Result { get; private set; } = 2;

    public LoginWindow(bool proxy, string profileDirectory)
    {
        _host = proxy ? ProxyHost : DirectHost;
        _entry = proxy ? $"https://{ProxyHost}/authentication/main"
            : $"https://{CasHost}/authserver/login?service=https%3A%2F%2F{DirectHost}%2FcasLogin";
        _profileDirectory = profileDirectory;
        _keys = proxy ? ["SESSION"] : ["JSESSIONID", "route"];
        Text = "深圳教务 · 内嵌登录";
        ClientSize = new Size(920, 710);
        StartPosition = FormStartPosition.CenterScreen;
        var bar = new FlowLayoutPanel { Dock = DockStyle.Top, AutoSize = true, Padding = new Padding(8) };
        var cancel = new Button { Text = "取消", AutoSize = true };
        cancel.Click += (_, _) => Finish(2);
        bar.Controls.Add(_status);
        bar.Controls.Add(cancel);
        Controls.Add(_view);
        Controls.Add(bar);
        Shown += async (_, _) => await InitializeLogin();
        _poll.Tick += async (_, _) =>
        {
            if (Environment.TickCount64 - _startedAt >= 420_000) Finish(3);
            else await Collect();
        };
        FormClosing += (_, _) => { _done = true; _poll.Stop(); };
        FormClosed += (_, _) => _poll.Dispose();
    }

    private async Task InitializeLogin()
    {
        try
        {
            _poll.Start();
            var environment = await CoreWebView2Environment.CreateAsync(null, _profileDirectory);
            if (_done) return;
            if (!string.Equals(Path.GetFullPath(environment.UserDataFolder), Path.GetFullPath(_profileDirectory),
                    StringComparison.OrdinalIgnoreCase))
            {
                Finish(4);
                return;
            }
            var options = environment.CreateCoreWebView2ControllerOptions();
            options.IsInPrivateModeEnabled = true;
            await _view.EnsureCoreWebView2Async(environment, options);
            if (_done) return;
            var browser = _view.CoreWebView2;
            browser.Settings.IsPasswordAutosaveEnabled = false;
            browser.Settings.IsGeneralAutofillEnabled = false;
            browser.Settings.AreDevToolsEnabled = false;
            browser.Settings.AreDefaultContextMenusEnabled = false;
            browser.Settings.IsWebMessageEnabled = false;
            browser.Profile.IsPasswordAutosaveEnabled = false;
            browser.Profile.IsGeneralAutofillEnabled = false;
            browser.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
            browser.DownloadStarting += (_, e) => e.Cancel = true;
            browser.LaunchingExternalUriScheme += (_, e) => e.Cancel = true;
            browser.NavigationStarting += (_, e) =>
            {
                _navigation = e.NavigationId;
                _loaded = null;
                BlockUnlessAllowed(e);
            };
            browser.FrameNavigationStarting += (_, e) => BlockUnlessAllowed(e);
            browser.NewWindowRequested += (sender, e) =>
            {
                e.Handled = true;
                if (Allowed(e.Uri, out _)) browser.Navigate(e.Uri);
                else _status.Text = "不支持此跳转，请使用系统浏览器。";
            };
            browser.NavigationCompleted += async (_, e) =>
            {
                if (_done || e.NavigationId != _navigation) return;
                if (!e.IsSuccess)
                {
                    if (e.WebErrorStatus != CoreWebView2WebErrorStatus.OperationCanceled)
                        _status.Text = "页面无法加载，请改用系统浏览器。";
                    return;
                }
                if (Allowed(browser.Source, out var uri)) _loaded = uri;
                await Collect();
            };
            browser.Navigate(_entry);
        }
        catch (Exception)
        {
            if (!_done) Finish(4);
        }
    }

    private bool Allowed(string? candidate, out Uri uri)
    {
        uri = null!;
        if (!Uri.TryCreate(candidate, UriKind.Absolute, out var parsed)
            || parsed.Scheme != Uri.UriSchemeHttps || parsed.Port != 443 || parsed.UserInfo.Length != 0
            || (parsed.IdnHost != _host && parsed.IdnHost != CasHost && parsed.IdnHost != TrustHost))
            return false;
        uri = parsed;
        return true;
    }

    private bool IsAcademic(Uri uri)
    {
        var path = uri.AbsolutePath.ToLowerInvariant();
        return uri.IdnHost == _host
            && !LoginPaths.Any(word => path.Contains(word, StringComparison.Ordinal))
            && AcademicPaths.Any(prefix => path == prefix || path.StartsWith(prefix + "/", StringComparison.Ordinal));
    }

    private void BlockUnlessAllowed(CoreWebView2NavigationStartingEventArgs args)
    {
        if (Allowed(args.Uri, out _)) return;
        args.Cancel = true;
        _status.Text = "不支持此跳转，请使用系统浏览器。";
    }

    private async Task Collect()
    {
        var uri = _loaded;
        if (_done || _reading || uri is null || !IsAcademic(uri)) return;
        var browser = _view.CoreWebView2;
        if (browser is null || !Allowed(browser.Source, out var current) || current != uri) return;
        _reading = true;
        var navigation = _navigation;
        try
        {
            var items = await browser.CookieManager.GetCookiesAsync(uri.AbsoluteUri);
            if (_done || navigation != _navigation || _loaded != uri
                || !Allowed(browser.Source, out current) || current != uri) return;
            var values = new Dictionary<string, string>();
            foreach (var item in items)
            {
                if (!string.Equals(item.Domain.TrimStart('.'), _host, StringComparison.OrdinalIgnoreCase)
                    || item.Path != "/" || !item.IsSecure || !_keys.Contains(item.Name)
                    || !item.IsSession && item.Expires.ToUniversalTime() <= DateTime.UtcNow
                    || item.Value.Length == 0 || Encoding.UTF8.GetByteCount(item.Value) > 4096) continue;
                if (!values.TryAdd(item.Name, item.Value)) return;
            }
            if (values.Count != _keys.Count) return;
            var payload = JsonSerializer.SerializeToUtf8Bytes(values);
            if (payload.Length > 16384) Finish(3);
            else Finish(0, payload);
        }
        catch (Exception)
        {
            if (!_done) Finish(3);
        }
        finally { _reading = false; }
    }

    private void Finish(int code, byte[]? payload = null)
    {
        if (_done) return;
        _done = true;
        _poll.Stop();
        if (payload is not null)
        {
            using var stdout = Console.OpenStandardOutput();
            stdout.Write(payload);
            stdout.Flush();
        }
        Result = code;
        Close();
    }
}
