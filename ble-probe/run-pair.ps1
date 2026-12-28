$ErrorActionPreference = 'Stop'
$exe = Join-Path $PSScriptRoot 'bin\Release\net9.0-windows10.0.22621.0\BleProbe.exe'
$outFile = Join-Path $PSScriptRoot 'muse-pairing.json'

Write-Host '=== Muse Windows 纯无线蓝牙首次配对验证 ===' -ForegroundColor Cyan
Write-Host '获取 SDK Token: https://gadgets.muse.ai/settings/sdk-tokens'
$sec = Read-Host -Prompt '请粘贴你的 SDK Token (mgst_...，输入内容不会回显)' -AsSecureString
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
try {
    $env:MUSE_SDK_TOKEN = [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr).Trim()
} finally {
    [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
}

try {
    & $exe pair $outFile
} finally {
    Remove-Item Env:MUSE_SDK_TOKEN -ErrorAction SilentlyContinue
}
