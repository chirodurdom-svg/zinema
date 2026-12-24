# Makes this PC a host for the Zinema film site. Started by SETUP.bat.
param([string]$Target = 'C:\Porda', [string]$Owner = "$env:USERDOMAIN\$env:USERNAME", [int]$Port = 4600, [switch]$DryRun)
$ErrorActionPreference = 'Stop'
function Say($t) { Write-Host ''; Write-Host $t -ForegroundColor Yellow }
function Ask($t) { (Read-Host "$t  [Y/N]") -match '^\s*y' }

$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin -and -not $DryRun) {
    Write-Host 'Windows will ask for permission. Please choose Yes.'
    try { Start-Process powershell -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Owner `"$Owner`"" } catch { Write-Host 'Permission was not given, so nothing was changed.'; exit 1 }
    exit 0
}

try {
    Say '1 of 5  Checking Node.js and ffmpeg'
    function Refresh-Path { $env:Path = [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User') + ";$env:LOCALAPPDATA\Microsoft\WinGet\Links;$env:ProgramFiles\WinGet\Links;$env:ProgramFiles\nodejs" }
    function Find-Tool($n) { $c = Get-Command "$n.exe" -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1; if ($c) { $c.Source } }
    function Need-Tool($n, $id, $site) {
        Refresh-Path
        if (-not (Find-Tool $n)) {
            if (-not (Get-Command winget -ErrorAction SilentlyContinue)) { throw "This PC has no winget. Install $n yourself from $site, then run SETUP again." }
            Write-Host "Installing $id. This can take a few minutes."
            winget install --id $id -e --source winget --accept-package-agreements --accept-source-agreements | Out-Host
            Refresh-Path
        }
        $p = Find-Tool $n
        if (-not $p) { throw "$n could not be installed. Install it from $site, then run SETUP again." }
        Write-Host "$n is ready"; $p
    }
    $node = Need-Tool 'node' 'OpenJS.NodeJS.LTS' 'https://nodejs.org'
    $ffmpeg = Need-Tool 'ffmpeg' 'Gyan.FFmpeg' 'https://www.gyan.dev/ffmpeg/builds'
    $major = [int]((& $node -v) -replace '^v(\d+).*', '$1')
    if ($major -lt 20) { throw "Node.js $major is too old. Install the newest one from https://nodejs.org, then run SETUP again." }

    Say "2 of 5  Copying Porda to $Target"
    if (-not $DryRun) {
        if (Get-ScheduledTask -TaskName 'Porda' -ErrorAction SilentlyContinue) { Stop-ScheduledTask -TaskName 'Porda' }
        foreach ($c in Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) {
            $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($c.OwningProcess)"
            if ($p.CommandLine -match 'server\.mjs') { Stop-Process -Id $p.ProcessId -Force } else { throw "Another program ($($p.Name)) already uses port $Port." }
        }
    }
    New-Item -ItemType Directory -Force -Path "$Target\data" | Out-Null
    if ((Resolve-Path $PSScriptRoot).Path -ne (Resolve-Path $Target).Path) { Copy-Item -Path "$PSScriptRoot\*" -Destination $Target -Recurse -Force }
    # Where the tools are, so Porda also finds them when Windows starts it.
    $dirs = (@($node, $ffmpeg) | ForEach-Object { Split-Path $_ } | Select-Object -Unique) -join ';'
    [IO.File]::WriteAllText("$Target\data\paths.cmd", "@set `"PATH=$dirs;%PATH%`"`r`n", [Text.Encoding]::Default)

    Say '3 of 5  Letting phones and TVs in the house connect'
    if ($DryRun) { Write-Host 'test run: skipped' } else {
        netsh advfirewall firewall delete rule name=Porda | Out-Null
        netsh advfirewall firewall add rule name=Porda dir=in action=allow protocol=TCP localport=$Port profile=private remoteip=localsubnet | Out-Null
        if ($LASTEXITCODE) { throw 'The firewall rule could not be added.' }
        foreach ($n in Get-NetConnectionProfile | Where-Object { $_.NetworkCategory -eq 'Public' }) {
            Write-Host "Windows treats the network '$($n.Name)' as public, so phones cannot reach this PC."
            if (Ask 'Is this your own home network? Y marks it as private') { Set-NetConnectionProfile -InterfaceIndex $n.InterfaceIndex -NetworkCategory Private }
        }
    }

    Say '4 of 5  Starting Porda, now and each time this PC is switched on'
    if ($DryRun) { $env:PORT = $Port; $run = Start-Process wscript -ArgumentList "`"$Target\background.vbs`"" -PassThru } else {
        $a = New-ScheduledTaskAction -Execute 'wscript.exe' -Argument "`"$Target\background.vbs`"" -WorkingDirectory $Target
        $t = New-ScheduledTaskTrigger -AtLogOn -User $Owner
        $s = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
        $u = New-ScheduledTaskPrincipal -UserId $Owner -LogonType Interactive -RunLevel Limited
        Register-ScheduledTask -TaskName 'Porda' -Description 'Starts the Zinema film site at sign-in' -Action $a -Trigger $t -Settings $s -Principal $u -Force | Out-Null
        Start-ScheduledTask -TaskName 'Porda'
    }
    Write-Host 'Getting the list of films. The first time takes up to a minute.'
    $st = $null
    foreach ($i in 1..90) { Start-Sleep 1; try { $st = Invoke-RestMethod "http://localhost:$Port/api/status" -TimeoutSec 3; if ($st.lastSync -gt 0) { break } } catch { } }
    if (-not $st) { throw "Porda did not start. See $Target\data\server.log" }
    if (-not $st.ffmpeg) { Write-Host 'Warning: ffmpeg does not answer, so most films will not play.' -ForegroundColor Red }
    if (-not $st.titles) { Write-Host 'Warning: the film servers do not answer. Is this PC on your home internet?' -ForegroundColor Red }

    Say '5 of 5  Sleep'
    if (-not $DryRun -and (Ask 'The site stops when this PC sleeps. Keep it awake while plugged in?')) { powercfg /change standby-timeout-ac 0 }

    $net = Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway -and $_.NetAdapter.Status -eq 'Up' } | Select-Object -First 1
    $ip = $net.IPv4Address[0].IPAddress; $link = "http://${ip}:$Port"
    Say "DONE. $($st.titles) titles."
    Write-Host "Open this on any phone, TV or PC in the house:   $link" -ForegroundColor Green
    Write-Host "To keep this link the same, reserve it in the router:   $($net.NetAdapter.MacAddress)  ->  $ip"
    if (-not $DryRun) { "$link`r`nMAC $($net.NetAdapter.MacAddress)" | Set-Content "$Target\MY-LINK.txt"; Start-Process $link; Read-Host 'Press Enter to close' | Out-Null } else { "wscript $($run.Id)" }
} catch {
    Write-Host ''; Write-Host "SETUP STOPPED: $($_.Exception.Message)" -ForegroundColor Red
    if (-not $DryRun) { Read-Host 'Press Enter to close' | Out-Null }
    exit 1
}
