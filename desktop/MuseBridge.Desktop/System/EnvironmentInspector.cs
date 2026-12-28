using Windows.Devices.Bluetooth;
using Windows.Devices.Radios;

namespace MuseBridge.Desktop.Sys;

public sealed record EnvironmentReport(
    string MachineName,
    bool IsHostNameCompatible,
    string? OriginalHostNameBackup,
    bool HasBluetoothAdapter,
    string BluetoothAddress,
    string RadioState,
    bool IsLowEnergySupported,
    bool IsPeripheralRoleSupported,
    bool IsExtendedAdvertisingSupported,
    uint MaxAdvertisementDataLength,
    string OsVersion,
    bool ReadyForNativePairing,
    List<string> Warnings
);

public static class EnvironmentInspector
{
    public static bool IsCompatibleHostName(string name)
    {
        if (string.IsNullOrWhiteSpace(name)) return false;
        return name.StartsWith("MG-", StringComparison.OrdinalIgnoreCase)
            || name.StartsWith("MuseGadget", StringComparison.OrdinalIgnoreCase);
    }

    public static async Task<EnvironmentReport> InspectAsync(CancellationToken ct = default)
    {
        var machineName = Environment.MachineName;
        var isNameOk = IsCompatibleHostName(machineName);
        var backupName = HostNameManager.ReadBackupOriginalName();
        var warnings = new List<string>();

        BluetoothAdapter? adapter = null;
        try
        {
            adapter = await BluetoothAdapter.GetDefaultAsync();
        }
        catch (Exception ex)
        {
            warnings.Add($"无法读取系统蓝牙适配器：{ex.Message}");
        }

        if (adapter is null)
        {
            warnings.Add("未检测到可用蓝牙适配器，请确认电脑自带或已插入蓝牙网卡。");
            return new EnvironmentReport(
                MachineName: machineName,
                IsHostNameCompatible: isNameOk,
                OriginalHostNameBackup: backupName,
                HasBluetoothAdapter: false,
                BluetoothAddress: "N/A",
                RadioState: "Missing",
                IsLowEnergySupported: false,
                IsPeripheralRoleSupported: false,
                IsExtendedAdvertisingSupported: false,
                MaxAdvertisementDataLength: 0,
                OsVersion: Environment.OSVersion.VersionString,
                ReadyForNativePairing: false,
                Warnings: warnings
            );
        }

        var radioState = "Unknown";
        try
        {
            var radio = await adapter.GetRadioAsync();
            radioState = radio?.State.ToString() ?? "Unknown";
        }
        catch (Exception ex)
        {
            radioState = "Error";
            warnings.Add($"读取蓝牙无线电状态失败：{ex.Message}");
        }

        if (!string.Equals(radioState, nameof(RadioState.On), StringComparison.OrdinalIgnoreCase))
            warnings.Add("Windows 系统蓝牙开关未开启，请在系统设置中开启蓝牙。");

        if (!adapter.IsLowEnergySupported)
            warnings.Add("当前蓝牙网卡不支持低功耗蓝牙（BLE）。");

        if (!adapter.IsPeripheralRoleSupported)
            warnings.Add("当前蓝牙网卡不支持 BLE 外设模式（Peripheral Role），无法作为被扫描设备广播。");

        if (!isNameOk)
            warnings.Add($"当前电脑名为 {machineName}，官方 Muse App 扫描时会按前缀过滤；建议先在左侧一键改为 MG-WIN 并重启，配对完成后可一键还原。");

        var ready = string.Equals(radioState, nameof(RadioState.On), StringComparison.OrdinalIgnoreCase)
            && adapter.IsLowEnergySupported
            && adapter.IsPeripheralRoleSupported;

        return new EnvironmentReport(
            MachineName: machineName,
            IsHostNameCompatible: isNameOk,
            OriginalHostNameBackup: backupName,
            HasBluetoothAdapter: true,
            BluetoothAddress: $"0x{adapter.BluetoothAddress:X12}",
            RadioState: radioState,
            IsLowEnergySupported: adapter.IsLowEnergySupported,
            IsPeripheralRoleSupported: adapter.IsPeripheralRoleSupported,
            IsExtendedAdvertisingSupported: adapter.IsExtendedAdvertisingSupported,
            MaxAdvertisementDataLength: adapter.MaxAdvertisementDataLength,
            OsVersion: Environment.OSVersion.VersionString,
            ReadyForNativePairing: ready,
            Warnings: warnings
        );
    }
}
