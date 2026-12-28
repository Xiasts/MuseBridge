namespace MuseBridge.Desktop;

internal static class Program
{
    [STAThread]
    private static void Main(string[] args)
    {
        if (args.Length > 0 && string.Equals(args[0], "--selftest", StringComparison.OrdinalIgnoreCase))
        {
            Environment.Exit(RunProtocolSelfTest());
            return;
        }

        ApplicationConfiguration.Initialize();
        Application.Run(new MainForm());
    }

    private static int RunProtocolSelfTest()
    {
        try
        {
            var session = Ble.MusePairingSession.CreateRandom("mgst_selftest_0000", "0.1.0");
            var responder = new Ble.PairingResponder(session, "mgst_selftest_0000");
            var step = responder.Receive(System.Text.Encoding.UTF8.GetBytes("""{"action":"get_device_info"}"""));
            if (step.LastAction != "get_device_info" || step.Outgoing.Count != 1)
                throw new Exception("Unexpected get_device_info response");

            // Also verify 512-byte chunk assembly (matching Android Muse App 21.0.0.28.138 behavior)
            var payload = new byte[1519];
            Random.Shared.NextBytes(payload);
            var assembler = new Ble.MuseBleChunkAssembler();
            var chunks = new List<byte[]>
            {
                new byte[] { 0xFE, 0, 3 }.Concat(payload[..509]).ToArray(),       // 512B
                new byte[] { 0xFE, 1, 3 }.Concat(payload[509..1018]).ToArray(),   // 512B
                new byte[] { 0xFE, 2, 3 }.Concat(payload[1018..]).ToArray(),      // 504B
            };
            byte[]? assembled = null;
            foreach (var c in chunks) assembled = assembler.Feed(c);
            if (assembled is null || !assembled.SequenceEqual(payload))
                throw new Exception("512B+512B+504B chunk reassembly failed");

            Console.WriteLine($"[SELFTEST PASS] node_id={session.NodeId}, 512B+512B+504B chunk reassembly verified.");
            return 0;
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine($"[SELFTEST FAIL] {ex.Message}");
            return 1;
        }
    }
}
