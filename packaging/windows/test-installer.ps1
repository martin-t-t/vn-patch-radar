# Installs an older version, uses it, updates it, and uninstalls it. Changes the computer, so for CI only.
param([Parameter(Mandatory)] [string] $Old, [Parameter(Mandatory)] [string] $New)
$ErrorActionPreference = 'Stop'
if (-not $env:CI) { throw 'Only run this on a CI machine.' }

$folder = Join-Path $env:LOCALAPPDATA 'VN Patch Radar'
$exe = Join-Path $folder 'VN Patch Radar.exe'
$data = Join-Path $env:LOCALAPPDATA 'vn-patch-radar\data.db'
$menu = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs'

function Invoke-Installer([string] $Action, [string] $Package) {
    $log = Join-Path $env:RUNNER_TEMP 'msi.log'
    $result = Start-Process msiexec -ArgumentList $Action, "`"$Package`"", '/qn', '/l*v', "`"$log`"" -Wait -PassThru
    if ($result.ExitCode -ne 0) { Get-Content $log -Tail 60; throw "msiexec $Action failed: $($result.ExitCode)" }
}

# The entry in the list of installed apps, which is where users uninstall. Windows reads all these places.
function Get-Entry {
    foreach ($root in 'HKCU:\Software', 'HKCU:\Software\WOW6432Node', 'HKLM:\SOFTWARE', 'HKLM:\SOFTWARE\WOW6432Node') {
        foreach ($key in Get-ChildItem "$root\Microsoft\Windows\CurrentVersion\Uninstall" -ErrorAction SilentlyContinue) {
            if ($key.GetValue('DisplayName') -eq 'VN Patch Radar' -and -not $key.GetValue('SystemComponent')) {
                [pscustomobject]@{ Key = $key.Name; DisplayVersion = $key.GetValue('DisplayVersion') }
            }
        }
    }
}

function Test-Start {
    $app = Start-Process $exe -PassThru
    Start-Sleep 15
    if ($app.HasExited) { throw "The app stopped with code $($app.ExitCode)" }
    if (-not (Test-Path $data)) { throw 'The app did not create its database' }
    Get-Process 'VN Patch Radar' | Stop-Process -Force
    Start-Sleep 2
}

Invoke-Installer '/i' $Old
if (-not (Test-Path $exe)) { throw "Not installed for this user in $folder" }
if (-not (Get-ChildItem $menu -Recurse -Filter 'VN Patch Radar.lnk')) { throw 'No Start menu entry' }
Test-Start
$entries = @(Get-Entry)
$entries | Format-List | Out-String | Write-Host
if ($entries.Count -ne 1) { throw "Expected one entry in the list of installed apps, found $($entries.Count)" }
$oldVersion = $entries[0].DisplayVersion

Set-Content (Join-Path (Split-Path $data) 'marker.txt') 'kept'
Invoke-Installer '/i' $New
$entries = @(Get-Entry)
$entries | Format-List | Out-String | Write-Host
if ($entries.Count -ne 1) { throw "Expected one installed version, found $($entries.Count)" }
if ($entries[0].DisplayVersion -eq $oldVersion) { throw 'The version did not change' }
Test-Start

Invoke-Installer '/x' $New
if (Test-Path $exe) { throw 'The app is still there after uninstalling' }
if (@(Get-Entry).Count -ne 0) { throw 'The entry is still there after uninstalling' }
if (-not (Test-Path $data) -or -not (Test-Path (Join-Path (Split-Path $data) 'marker.txt'))) { throw 'Uninstalling removed the data' }
"Installed $oldVersion, updated to $($entries[0].DisplayVersion), uninstalled. The data was kept."
