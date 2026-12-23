# Runs while the app closes: installs the new version in the same folder, then starts it.
# The app passes this text to PowerShell as an argument, so it must not contain double quotes.
$ErrorActionPreference = 'Stop'
$program = $env:VN_UPDATE_PROGRAM
$name = [IO.Path]::GetFileNameWithoutExtension($program)
$waited = 0
while (@(Get-Process -Name $name -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $program }).Count -gt 0) {
    # Another window of the app is open, maybe installing a patch.
    if ($waited -ge 600) { exit 1 }
    Start-Sleep -Milliseconds 200
    $waited++
}
$quote = [string][char]34
$arguments = @(
    '/i', ($quote + $env:VN_UPDATE_FILE + $quote),
    ('INSTALLDIR=' + $quote + $env:VN_UPDATE_FOLDER + $quote),
    '/passive', '/norestart'
)
Start-Process msiexec.exe -ArgumentList $arguments -Wait
# When it failed, this is still the old version.
Start-Process $program
