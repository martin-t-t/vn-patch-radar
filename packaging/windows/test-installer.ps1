# Installs an older version, uses it, updates it, and uninstalls it. Changes the computer, so for CI only.
param([Parameter(Mandatory)] [string] $Old, [Parameter(Mandatory)] [string] $New)
$ErrorActionPreference = 'Stop'
if (-not $env:CI) { throw 'Only run this on a CI machine.' }

$folder = Join-Path $env:LOCALAPPDATA 'VNPatcher'
$exe = Join-Path $folder 'VNPatcher.exe'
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
            if ($key.GetValue('DisplayName') -eq 'VNPatcher' -and -not $key.GetValue('SystemComponent')) {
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
    Get-Process 'VNPatcher' | Stop-Process -Force
    Start-Sleep 2
}

Invoke-Installer '/i' $Old
if (-not (Test-Path $exe)) { throw "Not installed for this user in $folder" }
if (-not (Get-ChildItem $menu -Recurse -Filter 'VNPatcher.lnk')) { throw 'No Start menu entry' }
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

# Java starts without the archive when it does not fit, and then the app opens slowly.
$classes = Join-Path $env:RUNNER_TEMP 'classes.log'
$env:JAVA_TOOL_OPTIONS = "-Xlog:class+load:file=`"$($classes -replace '\\', '/' -replace '^\w:', '')`""
Test-Start
$env:JAVA_TOOL_OPTIONS = $null
if (-not (Select-String 'vnpatchradar.*shared objects file \(top\)' $classes -Quiet)) {
    Get-Content $classes -TotalCount 5
    throw 'The archive for a fast start is not used'
}
'The archive for a fast start is used.'

Invoke-Installer '/x' $New
if (Test-Path $exe) { throw 'The app is still there after uninstalling' }
if (@(Get-Entry).Count -ne 0) { throw 'The entry is still there after uninstalling' }
if (-not (Test-Path $data) -or -not (Test-Path (Join-Path (Split-Path $data) 'marker.txt'))) { throw 'Uninstalling removed the data' }
"Installed $oldVersion, updated to $($entries[0].DisplayVersion), uninstalled. The data was kept."

# The app updates itself, here in a folder that the user chose.
$chosen = Join-Path $env:RUNNER_TEMP 'My apps\VNPatcher'
$log = Join-Path $env:RUNNER_TEMP 'msi.log'
$result = Start-Process msiexec -ArgumentList '/i', "`"$Old`"", "INSTALLDIR=`"$chosen`"", '/qn', '/l*v', "`"$log`"" -Wait -PassThru
if ($result.ExitCode -ne 0) { Get-Content $log -Tail 60; throw "Installing in a chosen folder failed: $($result.ExitCode)" }
$chosenExe = Join-Path $chosen 'VNPatcher.exe'
if (-not (Test-Path $chosenExe)) { throw 'Not installed in the chosen folder' }
Start-Process $chosenExe -ArgumentList '--install-update', "`"$New`""
$deadline = (Get-Date).AddMinutes(3)
do {
    Start-Sleep 2
    $entries = @(Get-Entry)
    $updated = $entries.Count -eq 1 -and $entries[0].DisplayVersion -ne $oldVersion
    $running = @(Get-Process 'VNPatcher' -ErrorAction SilentlyContinue | Where-Object MainWindowTitle -eq 'VNPatcher')
} until (($updated -and $running.Count -gt 0) -or (Get-Date) -gt $deadline)
$entries | Format-List | Out-String | Write-Host
Get-Process 'VNPatcher', powershell, msiexec -ErrorAction SilentlyContinue | Format-Table Id, Name, Path | Out-String | Write-Host
if (-not $updated) { throw 'The app did not update itself' }
if ($running.Count -eq 0) { throw 'The app did not start again after the update' }
if ($running[0].Path -ne $chosenExe) { throw "The update went to another folder: $($running[0].Path)" }
Get-Process 'VNPatcher' | Stop-Process -Force
Start-Sleep 2
Invoke-Installer '/x' $New
"Updated itself to $($entries[0].DisplayVersion) in $chosen and started again."

# The account of a CI machine is an administrator, so install once more as a user who is not.
# Windows Server, which CI uses, lets only administrators install MSI files. Use the default of Windows 10 and 11.
$policy = 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\Installer'
New-Item $policy -Force | Out-Null
Set-ItemProperty $policy -Name DisableMSI -Value 0 -Type DWord
$user = 'vn-test'
$password = ConvertTo-SecureString "Aa1!$([guid]::NewGuid())" -AsPlainText -Force
New-LocalUser $user -Password $password | Out-Null
Add-LocalGroupMember (Get-LocalGroup -SID 'S-1-5-32-545') $user
$shared = Join-Path $env:PUBLIC 'vn-test'
New-Item -ItemType Directory $shared -Force | Out-Null
icacls $shared /grant "${user}:(OI)(CI)M" | Out-Null
Copy-Item $New (Join-Path $shared 'app.msi')
$result = Start-Process msiexec -ArgumentList '/i', "$shared\app.msi", '/qn', '/l*v', "$shared\msi.log" -WorkingDirectory $shared `
    -Credential ([pscredential]::new($user, $password)) -LoadUserProfile -Wait -PassThru
if ($result.ExitCode -ne 0) { Get-Content "$shared\msi.log" -Tail 60; throw "Installing without administrator rights failed: $($result.ExitCode)" }
$profileFolder = "C:\Users\$user\AppData"
if (-not (Test-Path "$profileFolder\Local\VNPatcher\VNPatcher.exe")) { throw 'Not installed for the standard user' }
if (-not (Get-ChildItem "$profileFolder\Roaming\Microsoft\Windows\Start Menu\Programs" -Recurse -Filter 'VNPatcher.lnk')) {
    throw 'No Start menu entry for the standard user'
}
'Installed by a user without administrator rights.'
