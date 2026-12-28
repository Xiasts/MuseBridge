using System.Diagnostics;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace MuseBridge.Desktop.Sys;

public sealed record HostNameActionResult(
    bool Ok,
    string Message,
    string TargetName,
    bool RebootRequired
);

public static partial class HostNameManager
{
    public const string PairingHostName = "MG-WIN";

    private sealed record HostBackupRecord(string OriginalName, DateTimeOffset SavedAtUtc);

    [GeneratedRegex("^[A-Za-z0-9][A-Za-z0-9-]{0,14}$")]
    private static partial Regex ValidNetBiosNameRegex();

    private static string BackupFilePath
    {
        get
        {
            var dir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "MuseBridge");
            Directory.CreateDirectory(dir);
            return Path.Combine(dir, "hostname-backup.json");
        }
    }

    public static string? ReadBackupOriginalName()
    {
        try
        {
            if (!File.Exists(BackupFilePath)) return null;
            var json = File.ReadAllText(BackupFilePath, Encoding.UTF8);
            var rec = JsonSerializer.Deserialize<HostBackupRecord>(json);
            if (rec is null || string.IsNullOrWhiteSpace(rec.OriginalName)) return null;
            return rec.OriginalName.Trim();
        }
        catch
        {
            return null;
        }
    }

    private static void SaveOriginalNameIfMissing(string currentName)
    {
        if (EnvironmentInspector.IsCompatibleHostName(currentName)) return;
        if (ReadBackupOriginalName() is not null) return;
        var rec = new HostBackupRecord(currentName.Trim(), DateTimeOffset.UtcNow);
        var json = JsonSerializer.Serialize(rec, new JsonSerializerOptions { WriteIndented = true });
        File.WriteAllText(BackupFilePath, json, new UTF8Encoding(false));
    }

    public static void ClearBackup()
    {
        try
        {
            if (File.Exists(BackupFilePath)) File.Delete(BackupFilePath);
        }
        catch
        {
            // Ignore non-fatal cleanup errors.
        }
    }

    public static async Task<HostNameActionResult> SwitchToPairingNameAsync(CancellationToken ct = default)
    {
        var current = Environment.MachineName;
        if (string.Equals(current, PairingHostName, StringComparison.OrdinalIgnoreCase))
        {
            return new HostNameActionResult(true, $"当前电脑名已是 {PairingHostName}，无需重复修改。", PairingHostName, false);
        }

        SaveOriginalNameIfMissing(current);
        var (ok, err) = await RunElevatedRenameAsync(PairingHostName, ct);
        if (!ok)
        {
            return new HostNameActionResult(false, err, PairingHostName, false);
        }

        return new HostNameActionResult(
            true,
            $"已将电脑名设为 {PairingHostName}（原名 {ReadBackupOriginalName() ?? current} 已备份）。重启电脑后蓝牙广播名即生效。",
            PairingHostName,
            true);
    }

    public static async Task<HostNameActionResult> RestoreOriginalNameAsync(string? customFallbackName = null, CancellationToken ct = default)
    {
        var target = ReadBackupOriginalName();
        if (string.IsNullOrWhiteSpace(target)) target = customFallbackName?.Trim();

        if (string.IsNullOrWhiteSpace(target))
        {
            return new HostNameActionResult(false, "未找到自动备份的原电脑名，请手动输入你想恢复的电脑名（1-15 位字母、数字或短横线）。", "", false);
        }

        if (!ValidNetBiosNameRegex().IsMatch(target))
        {
            return new HostNameActionResult(false, $"电脑名「{target}」不符合 Windows 命名规则（仅支持 1-15 位字母、数字或短横线，且不能以短横线开头）。", target, false);
        }

        if (string.Equals(Environment.MachineName, target, StringComparison.OrdinalIgnoreCase))
        {
            ClearBackup();
            return new HostNameActionResult(true, $"当前电脑名已是 {target}。", target, false);
        }

        var (ok, err) = await RunElevatedRenameAsync(target, ct);
        if (!ok)
        {
            return new HostNameActionResult(false, err, target, false);
        }

        ClearBackup();
        return new HostNameActionResult(
            true,
            $"已提交恢复电脑名为 {target}，重启电脑后生效（不影响已完成的 Muse 配对）。",
            target,
            true);
    }

    private static async Task<(bool ok, string error)> RunElevatedRenameAsync(string newName, CancellationToken ct)
    {
        if (!ValidNetBiosNameRegex().IsMatch(newName))
            return (false, "目标电脑名格式无效。");

        // Escape single quotes just in case (regex already restricts to [A-Za-z0-9-]).
        var escaped = newName.Replace("'", "''");
        var psCommand = $"$ErrorActionPreference='Stop'; Rename-Computer -NewName '{escaped}' -Force";

        var psi = new ProcessStartInfo
        {
            FileName = "powershell.exe",
            Arguments = $"-NoProfile -NonInteractive -WindowStyle Hidden -Command \"{psCommand}\"",
            UseShellExecute = true,
            Verb = "runas",
            WindowStyle = ProcessWindowStyle.Hidden,
        };

        try
        {
            using var proc = Process.Start(psi);
            if (proc is null)
                return (false, "无法启动改名进程。");

            await proc.WaitForExitAsync(ct);
            if (proc.ExitCode != 0)
                return (false, $"修改电脑名失败（退出码 {proc.ExitCode}）。");

            return (true, "");
        }
        catch (System.ComponentModel.Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            return (false, "已取消管理员授权，未修改电脑名。");
        }
        catch (Exception ex)
        {
            return (false, $"修改电脑名时出错：{ex.Message}");
        }
    }
}
