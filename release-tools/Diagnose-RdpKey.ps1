# SPDX-License-Identifier: Apache-2.0
# Captures low-level Windows keyboard events inside the RDP session.
# Run this ON THE WINDOWS HOST, not on the Android device.
param(
    [int]$Seconds = 30,
    [string]$OutputPath = ""
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
if (!$OutputPath) {
    $OutputPath = Join-Path (Get-Location) ("rdp-key-capture-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")
}
$source = @'
using System;
using System.Runtime.InteropServices;

public static class RdpKeyCapture
{
    private const int WH_KEYBOARD_LL = 13;
    private const int WM_KEYDOWN = 0x0100;
    private const int WM_KEYUP = 0x0101;
    private const int WM_SYSKEYDOWN = 0x0104;
    private const int WM_SYSKEYUP = 0x0105;

    [StructLayout(LayoutKind.Sequential)]
    private struct KBDLLHOOKSTRUCT
    {
        public uint vkCode;
        public uint scanCode;
        public uint flags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    private delegate IntPtr HookProc(int nCode, IntPtr wParam, IntPtr lParam);
    [DllImport("user32.dll")] private static extern IntPtr SetWindowsHookEx(int idHook, HookProc lpfn, IntPtr hMod, uint threadId);
    [DllImport("user32.dll")] private static extern bool UnhookWindowsHookEx(IntPtr hhk);
    [DllImport("user32.dll")] private static extern IntPtr CallNextHookEx(IntPtr hhk, int nCode, IntPtr wParam, IntPtr lParam);
    [DllImport("kernel32.dll")] private static extern IntPtr GetModuleHandle(string name);
    [DllImport("user32.dll")] private static extern IntPtr GetKeyboardLayout(uint thread);
    [DllImport("user32.dll")] private static extern short GetKeyState(int key);

    private static HookProc proc;
    private static IntPtr hook = IntPtr.Zero;
    private static Action<string> sink;

    public static void Start(Action<string> output)
    {
        sink = output;
        proc = Callback;
        hook = SetWindowsHookEx(WH_KEYBOARD_LL, proc, GetModuleHandle(null), 0);
        if (hook == IntPtr.Zero) throw new InvalidOperationException("keyboard hook failed");
    }

    public static void Stop()
    {
        if (hook != IntPtr.Zero) UnhookWindowsHookEx(hook);
        hook = IntPtr.Zero;
        sink = null;
    }

    private static bool Down(int key) { return (GetKeyState(key) & 0x8000) != 0; }

    private static IntPtr Callback(int nCode, IntPtr wParam, IntPtr lParam)
    {
        if (nCode >= 0 && sink != null)
        {
            var data = Marshal.PtrToStructure<KBDLLHOOKSTRUCT>(lParam);
            int message = wParam.ToInt32();
            bool up = message == WM_KEYUP || message == WM_SYSKEYUP;
            bool extended = (data.flags & 0x01) != 0;
            uint layout = (uint)GetKeyboardLayout(0).ToInt64();
            string mods = string.Format(
                "shift={0} ctrl={1} alt={2} win={3} kana={4} caps={5}",
                Down(0x10), Down(0x11), Down(0x12), Down(0x5B) || Down(0x5C),
                Down(0x15), (GetKeyState(0x14) & 1) != 0);
            sink(string.Format(
                "{0:HH:mm:ss.fff} {1} vk=0x{2:X2} scan=0x{3:X2} ext={4} layout=0x{5:X8} {6}",
                DateTime.Now, up ? "UP  " : "DOWN", data.vkCode, data.scanCode,
                extended ? 1 : 0, layout, mods));
        }
        return CallNextHookEx(hook, nCode, wParam, lParam);
    }
}
'@
Add-Type -TypeDefinition $source -Language CSharp
$writer = {
    param([string]$line)
    Write-Host $line
    Add-Content -LiteralPath $OutputPath -Value $line -Encoding utf8
}
$header = @(
    "SWingRDP RDP key capture",
    "Run inside the RDP session on the Windows host.",
    "Do not type passwords or unrelated text while capturing.",
    "OS: $([Environment]::OSVersion.VersionString)",
    "Culture: $((Get-Culture).Name)",
    "File: $OutputPath",
    "Press A three times, then half/full-width, and repeat.",
    "Then compare with Alt+half/full-width.",
    ""
)
$header | ForEach-Object { & $writer $_ }
[RdpKeyCapture]::Start({ param($line) & $writer $line })
try {
    $end = (Get-Date).AddSeconds([Math]::Max(1, $Seconds))
    while ((Get-Date) -lt $end) {
        [System.Windows.Forms.Application]::DoEvents()
        Start-Sleep -Milliseconds 20
    }
}
finally {
    [RdpKeyCapture]::Stop()
}
"Capture complete: $OutputPath" | ForEach-Object { & $writer $_ }
