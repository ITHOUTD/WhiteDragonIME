#Requires -Version 7
[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$SdkRoot = '',
    [string]$Serial = '',
    [ValidatePattern('^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$')]
    [string]$Package = 'com.whale.inputmethod.deepseek.debug',
    [ValidatePattern('^(current|[0-9]+)$')]
    [string]$AndroidUser = 'current',
    [ValidateSet('Diagnose', 'Restore', 'EnableAndRestore')]
    [string]$Action = 'Diagnose'
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/lib/android-sdk.ps1"
$repo = Split-Path -Parent $PSScriptRoot
$sdk = Resolve-SdkRoot -Repo $repo -Explicit $SdkRoot
$adbName = if ($IsWindows) { 'adb.exe' } else { 'adb' }
$adb = if ($sdk) { Join-Path $sdk "platform-tools/$adbName" } else { $null }
if (!$adb -or !(Test-Path -LiteralPath $adb)) {
    $adb = (Get-Command adb -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source
}
if (!$adb) { throw '找不到 ADB。请安装 Android SDK Platform-Tools 或指定 -SdkRoot。' }

$target = if ($Serial) { @('-s', $Serial) } else { @() }
function Read-Adb {
    param([string[]]$Arguments)
    $result = & $adb @target @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { return $null }
    return (($result | ForEach-Object { [string]$_ }) -join "`n").Trim()
}

function Set-OwnInputMethod {
    param([string]$Operation, [string]$InputMethodId)
    $output = & $adb @target shell ime $Operation --user $AndroidUser $InputMethodId 2>&1
    if ($LASTEXITCODE -ne 0) { throw "Android 拒绝执行 ime $Operation。请检查当前用户和设备策略。" }
}

if ((Read-Adb @('get-state')) -ne 'device') {
    throw '没有已授权的目标设备。请检查设备端调试授权。连接多台设备时请指定 -Serial。'
}

$appPath = Read-Adb @('shell', 'pm', 'path', '--user', $AndroidUser, $Package)
$installed = $null -ne $appPath -and $appPath.StartsWith('package:')
if ($Action -ne 'Diagnose') {
    if ($Package -notmatch '^com\.whale\.inputmethod\.deepseek\.(debug|release)$' -or !$installed) {
        throw '恢复操作只针对当前用户已安装的小白龙输入法。'
    }
    $id = "$Package/com.whale.ime.ui.service.ImeService"
    if (!$PSCmdlet.ShouldProcess("$Package（用户 $AndroidUser）", $Action)) { return }
    if ($Action -eq 'EnableAndRestore') { Set-OwnInputMethod 'enable' $id }
    Set-OwnInputMethod 'set' $id
}

$api = Read-Adb @('shell', 'getprop', 'ro.build.version.sdk')
$default = Read-Adb @('shell', 'settings', '--user', $AndroidUser, 'get', 'secure', 'default_input_method')
$enabled = Read-Adb @('shell', 'settings', '--user', $AndroidUser, 'get', 'secure', 'enabled_input_methods')
if ($Action -ne 'Diagnose' -and $default -ne $id) {
    throw 'Android 返回成功，但尚未确认本输入法已成为默认。请看系统输入法设置。'
}
$legacyGrant = '无法判定'
if ($installed) {
    $packageDump = Read-Adb @('shell', 'dumpsys', 'package', $Package)
    if ($packageDump -match 'android\.permission\.WRITE_SECURE_SETTINGS:\s+granted=(true|false)') {
        $legacyGrant = if ($Matches[1] -eq 'true') { '已授权' } else { '未授权' }
    } elseif ($packageDump -and $packageDump -notmatch 'android\.permission\.WRITE_SECURE_SETTINGS') {
        $legacyGrant = '未声明，未发现授权'
    }
}

$enabledKnown = $null -ne $enabled -and $enabled -ne 'null'
$enabledIds = if ($enabledKnown) { @($enabled.Split(':') | ForEach-Object { ($_ -split ';', 2)[0] } |
    Where-Object { $_ -like '*/*' }) } else { @() }
$defaultStatus = if (!$default -or $default -eq 'null') { '无法读取' }
    elseif ($default.StartsWith("$Package/")) { '本应用' } else { '其他键盘' }
$ownEnabled = if (!$enabledKnown) { '无法读取' }
    elseif ($enabledIds | Where-Object { $_.StartsWith("$Package/") }) { '是' } else { '否' }

[pscustomobject]@{
    'Android API' = if ($api -match '^\d+$') { $api } else { '未知' }
    '应用已安装' = $installed
    '当前默认' = $defaultStatus
    '本应用已启用' = $ownEnabled
    '已启用输入法数量' = if ($enabledKnown) { @($enabledIds).Count } else { '未知' }
    '旧版安全设置授权' = $legacyGrant
}
