using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Advertisement;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Radios;
using Windows.Storage.Streams;

var serviceUuid = Guid.Parse("7fdd3d1c-38ea-46cf-8b46-314ecf5f240c");
var rxUuid = Guid.Parse("4d593029-28a2-4a6e-a1f0-3c2d5e8f9b01");
var txUuid = Guid.Parse("d75dc4ca-7b2b-4e9c-8f0a-1d2e3f4a5b6c");

var mode = args.FirstOrDefault()?.ToLowerInvariant() ?? "gatt";
if (mode == "selftest")
{
    Console.OutputEncoding = System.Text.Encoding.UTF8;
    return DirectPairRunner.RunSelfTest();
}
if (mode == "pair")
{
    Console.OutputEncoding = System.Text.Encoding.UTF8;
    var sdkToken = Environment.GetEnvironmentVariable("MUSE_SDK_TOKEN");
    if (string.IsNullOrWhiteSpace(sdkToken))
    {
        Console.Write("Paste Muse SDK Token (mgst_..., hidden or press Enter): ");
        sdkToken = Console.ReadLine()?.Trim();
    }
    if (string.IsNullOrWhiteSpace(sdkToken))
    {
        Console.Error.WriteLine("ERROR: Missing MUSE_SDK_TOKEN.");
        return 1;
    }
    var outPath = args.Length >= 2 ? args[1] : Path.Combine(AppContext.BaseDirectory, "muse-pairing.json");
    using var pairCts = new CancellationTokenSource();
    Console.CancelKeyPress += (_, e) => { e.Cancel = true; pairCts.Cancel(); };
    return await DirectPairRunner.RunLivePairAsync(sdkToken.Trim(), outPath, pairCts.Token);
}
if (mode == "relay")
{
    Console.OutputEncoding = System.Text.Encoding.UTF8;
    using var relayCts = new CancellationTokenSource();
    Console.CancelKeyPress += (_, e) =>
    {
        e.Cancel = true;
        relayCts.Cancel();
    };
    return await RelayRunner.RunAsync(args.Length >= 2 ? args[1] : null, relayCts.Token);
}

var durationSec = 90;
if (args.Length >= 2 && int.TryParse(args[1], out var parsedSec))
{
    durationSec = parsedSec;
}

Console.OutputEncoding = System.Text.Encoding.UTF8;
Console.WriteLine($"=== Windows BLE Muse Probe (mode={mode}, duration={durationSec}s) ===");
Console.WriteLine($"MachineName: {Environment.MachineName}");

var adapter = await BluetoothAdapter.GetDefaultAsync();
if (adapter is null)
{
    Console.Error.WriteLine("ERROR: No default Bluetooth adapter found.");
    return 1;
}

var radio = await adapter.GetRadioAsync();
Console.WriteLine($"BluetoothAddress: 0x{adapter.BluetoothAddress:X12}");
Console.WriteLine($"RadioState: {radio?.State}");
Console.WriteLine($"IsLowEnergySupported: {adapter.IsLowEnergySupported}");
Console.WriteLine($"IsPeripheralRoleSupported: {adapter.IsPeripheralRoleSupported}");
Console.WriteLine($"IsExtendedAdvertisingSupported: {adapter.IsExtendedAdvertisingSupported}");
Console.WriteLine($"MaxAdvertisementDataLength: {adapter.MaxAdvertisementDataLength}");

if (mode == "info")
{
    return 0;
}

if (!adapter.IsPeripheralRoleSupported)
{
    Console.Error.WriteLine("ERROR: This Bluetooth adapter does NOT support BLE Peripheral Role.");
    return 2;
}

if (radio is not null && radio.State != RadioState.On)
{
    Console.Error.WriteLine($"ERROR: Bluetooth radio is {radio.State}. Please turn on Bluetooth.");
    return 3;
}

var providerResult = await GattServiceProvider.CreateAsync(serviceUuid);
if (providerResult.Error != BluetoothError.Success)
{
    Console.Error.WriteLine($"ERROR: GattServiceProvider.CreateAsync failed: {providerResult.Error}");
    return 4;
}

var provider = providerResult.ServiceProvider;
var service = provider.Service;

var rxParams = new GattLocalCharacteristicParameters
{
    CharacteristicProperties = GattCharacteristicProperties.Write | GattCharacteristicProperties.WriteWithoutResponse,
    WriteProtectionLevel = GattProtectionLevel.Plain,
};
var rxResult = await service.CreateCharacteristicAsync(rxUuid, rxParams);
if (rxResult.Error != BluetoothError.Success)
{
    Console.Error.WriteLine($"ERROR: Create RX failed: {rxResult.Error}");
    return 5;
}
var rx = rxResult.Characteristic;

var txParams = new GattLocalCharacteristicParameters
{
    CharacteristicProperties = GattCharacteristicProperties.Read | GattCharacteristicProperties.Notify,
    ReadProtectionLevel = GattProtectionLevel.Plain,
};
var txResult = await service.CreateCharacteristicAsync(txUuid, txParams);
if (txResult.Error != BluetoothError.Success)
{
    Console.Error.WriteLine($"ERROR: Create TX failed: {txResult.Error}");
    return 6;
}
var tx = txResult.Characteristic;

rx.WriteRequested += async (sender, e) =>
{
    using var deferral = e.GetDeferral();
    var req = await e.GetRequestAsync();
    if (req is null) return;
    var bytes = req.Value.ToArray();
    Console.WriteLine($"[EVENT] RX WriteRequested: {bytes.Length} bytes, option={req.Option}, offset={req.Offset}, text={System.Text.Encoding.UTF8.GetString(bytes)}");
    if (req.Option == GattWriteOption.WriteWithResponse)
    {
        req.Respond();
    }
};

tx.ReadRequested += async (sender, e) =>
{
    using var deferral = e.GetDeferral();
    var req = await e.GetRequestAsync();
    if (req is null) return;
    Console.WriteLine($"[EVENT] TX ReadRequested: offset={req.Offset}");
    var writer = new DataWriter();
    req.RespondWithValue(writer.DetachBuffer());
};

tx.SubscribedClientsChanged += (sender, argsObj) =>
{
    Console.WriteLine($"[EVENT] TX SubscribedClientsChanged: count={sender.SubscribedClients.Count}");
    foreach (var client in sender.SubscribedClients)
    {
        Console.WriteLine($"  - Client SessionId={client.Session.DeviceId.Id}, MaxPduSize={client.Session.MaxPduSize}");
    }
};

provider.AdvertisementStatusChanged += (sender, e) =>
{
    Console.WriteLine($"[EVENT] GattServiceProvider AdvertisementStatusChanged: Status={e.Status}, Error={e.Error}");
};

var advParams = new GattServiceProviderAdvertisingParameters
{
    IsConnectable = true,
    IsDiscoverable = true,
};

Console.WriteLine("Starting GattServiceProvider advertising...");
provider.StartAdvertising(advParams);
await Task.Delay(500);
Console.WriteLine($"GattServiceProvider Status: {provider.AdvertisementStatus}");

BluetoothLEAdvertisementPublisher? mfgPublisher = null;
if (mode is "gatt+mfg" or "gatt+mfg-ext" or "gatt+mfg-uuid" or "gatt+mfg-uuid-ext")
{
    var writer = new DataWriter();
    writer.WriteByte(0x00); // unpaired flag per muse-gadget-sdk ble_server.py
    var mfgData = new BluetoothLEManufacturerData(0xFFFF, writer.DetachBuffer());

    mfgPublisher = new BluetoothLEAdvertisementPublisher();
    if (mode is "gatt+mfg-uuid" or "gatt+mfg-uuid-ext")
    {
        mfgPublisher.Advertisement.ServiceUuids.Add(serviceUuid);
    }
    mfgPublisher.Advertisement.ManufacturerData.Add(mfgData);
    if (mode is "gatt+mfg-ext" or "gatt+mfg-uuid-ext")
    {
        mfgPublisher.UseExtendedAdvertisement = true;
    }
    mfgPublisher.StatusChanged += (s, e) =>
    {
        Console.WriteLine($"[EVENT] MfgPublisher StatusChanged: Status={e.Status}, Error={e.Error}");
    };
    Console.WriteLine($"Starting BluetoothLEAdvertisementPublisher (uuid={mfgPublisher.Advertisement.ServiceUuids.Count > 0}, 0xFFFF+0x00, ext={mfgPublisher.UseExtendedAdvertisement})...");
    mfgPublisher.Start();
    await Task.Delay(500);
    Console.WriteLine($"MfgPublisher Status: {mfgPublisher.Status}");
}

Console.WriteLine($"Advertising active for {durationSec}s. Open Muse App -> Devices -> Developer mode -> Community devices -> Add device.");
Console.WriteLine("Press Ctrl+C to stop early.");

using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(durationSec));
Console.CancelKeyPress += (s, e) =>
{
    e.Cancel = true;
    cts.Cancel();
};

try
{
    await Task.Delay(Timeout.Infinite, cts.Token);
}
catch (TaskCanceledException)
{
}

Console.WriteLine("Stopping advertising...");
mfgPublisher?.Stop();
provider.StopAdvertising();
Console.WriteLine("Done.");
return 0;
