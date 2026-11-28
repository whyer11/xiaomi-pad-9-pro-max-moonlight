Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;

public class DisplayMgmt {
    [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Ansi)]
    public struct DEVMODE {
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=32)] public string dmDeviceName;
        public short dmSpecVersion;
        public short dmDriverVersion;
        public short dmSize;
        public short dmDriverExtra;
        public int dmFields;
        public int dmPositionX;
        public int dmPositionY;
        public int dmDisplayOrientation;
        public int dmDisplayFixedOutput;
        public short dmColor;
        public short dmDuplex;
        public short dmYResolution;
        public short dmTTOption;
        public short dmCollate;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=32)] public string dmFormName;
        public short dmLogPixels;
        public int dmBitsPerPel;
        public int dmPelsWidth;
        public int dmPelsHeight;
        public int dmDisplayFlags;
        public int dmDisplayFrequency;
        public int dmICMMethod;
        public int dmICMIntent;
        public int dmMediaType;
        public int dmDitherType;
        public int dmReserved1;
        public int dmReserved2;
        public int dmPanningWidth;
        public int dmPanningHeight;
    }

    [DllImport("user32.dll", CharSet=CharSet.Ansi)]
    public static extern bool EnumDisplaySettingsA(string deviceName, int modeNum, ref DEVMODE devMode);

    [DllImport("user32.dll", CharSet=CharSet.Ansi)]
    public static extern int ChangeDisplaySettingsExA(string deviceName, ref DEVMODE devMode, IntPtr hwnd, int flags, IntPtr lParam);

    [DllImport("user32.dll", CharSet=CharSet.Ansi)]
    public static extern int ChangeDisplaySettingsExA(string deviceName, IntPtr devMode, IntPtr hwnd, int flags, IntPtr lParam);

    public const int ENUM_CURRENT_SETTINGS = -1;
    public const int CDS_UPDATEREGISTRY = 0x01;
    public const int CDS_SET_PRIMARY = 0x10;
    public const int CDS_NORESET = 0x10000000;
    public const int CDS_RESET = 0x40000000;
    public const int DM_POSITION = 0x00000020;
    public const int DM_PELSWIDTH = 0x00080000;
    public const int DM_PELSHEIGHT = 0x00100000;
    public const int DM_DISPLAYFREQUENCY = 0x00400000;
}
"@

function Get-DevMode([string]$device) {
    $dm = New-Object DisplayMgmt+DEVMODE
    $dm.dmSize = [System.Runtime.InteropServices.Marshal]::SizeOf($dm)
    $ok = [DisplayMgmt]::EnumDisplaySettingsA($device, [DisplayMgmt]::ENUM_CURRENT_SETTINGS, [ref]$dm)
    if (-not $ok) { return $null }
    return $dm
}

Write-Host "Before:"
[System.Windows.Forms.Screen]::AllScreens | ForEach-Object { "  $($_.DeviceName) primary=$($_.Primary) $($_.Bounds)" }

$all = [System.Windows.Forms.Screen]::AllScreens
$target = $all | Where-Object { -not $_.Primary } | Select-Object -First 1
if (-not $target) { $target = $all | Where-Object { $_.DeviceName -ne '\\.\DISPLAY21' } | Select-Object -First 1 }
if (-not $target) { Write-Host "No target"; exit 1 }
$targetName = $target.DeviceName
Write-Host "Target primary: $targetName"

$tdm = Get-DevMode $targetName
$tdm.dmPositionX = 0
$tdm.dmPositionY = 0
$tdm.dmFields = [DisplayMgmt]::DM_POSITION -bor [DisplayMgmt]::DM_PELSWIDTH -bor [DisplayMgmt]::DM_PELSHEIGHT -bor [DisplayMgmt]::DM_DISPLAYFREQUENCY
$r1 = [DisplayMgmt]::ChangeDisplaySettingsExA($targetName, [ref]$tdm, [IntPtr]::Zero,
    ([DisplayMgmt]::CDS_SET_PRIMARY -bor [DisplayMgmt]::CDS_UPDATEREGISTRY -bor [DisplayMgmt]::CDS_NORESET), [IntPtr]::Zero)
Write-Host "SetPrimary=$r1"

foreach ($s in $all) {
    if ($s.DeviceName -eq $targetName) { continue }
    $r = [DisplayMgmt]::ChangeDisplaySettingsExA($s.DeviceName, [IntPtr]::Zero, [IntPtr]::Zero,
        [DisplayMgmt]::CDS_UPDATEREGISTRY, [IntPtr]::Zero)
    Write-Host "Detach $($s.DeviceName)=$r"
}

$r2 = [DisplayMgmt]::ChangeDisplaySettingsExA($null, [IntPtr]::Zero, [IntPtr]::Zero,
    [DisplayMgmt]::CDS_RESET, [IntPtr]::Zero)
Write-Host "Apply=$r2"

Start-Sleep -Seconds 2
Write-Host "After:"
[System.Windows.Forms.Screen]::AllScreens | ForEach-Object { "  $($_.DeviceName) primary=$($_.Primary) $($_.Bounds)" }
