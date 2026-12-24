# Builds the Zinema app and puts code and APKs on GitHub. Started by PUBLISH.bat, or by hand / by an AI:
#   powershell -ExecutionPolicy Bypass -File tools\publish.ps1 -Notes "What is new" -Yes
#   -Version 1.8   a version name of your own     -DryRun   everything except uploading     -Yes   ask nothing
param([string]$Notes = '', [string]$Version = '', [switch]$DryRun, [switch]$Yes)
$ErrorActionPreference = 'Stop'; [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$root = Split-Path $PSScriptRoot; $android = Join-Path $root 'android'; $toolDir = 'C:\ZinemaTools'
$log = Join-Path $env:TEMP 'zinema-build.log'; $versionFile = Join-Path $android 'version.properties'; $before = $null
function Say($t) { Write-Host ''; Write-Host $t -ForegroundColor Yellow }
function Ask($t) { if ($Yes) { return $true }; (Read-Host "$t  [Y/N]") -match '^\s*y' }
function Text($p, $t) { [IO.File]::WriteAllText($p, $t, (New-Object Text.UTF8Encoding $false)) }
function Read-Trim($p) { ([IO.File]::ReadAllText($p)).Trim() }
function Refresh-Path { $env:Path = [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User') + ";$env:LOCALAPPDATA\Microsoft\WinGet\Links;$env:ProgramFiles\Git\cmd;$env:ProgramFiles\GitHub CLI" }
function Need($exe, $id, $site) {
    if (Get-Command $exe -ErrorAction SilentlyContinue) { return }
    Refresh-Path; if (Get-Command $exe -ErrorAction SilentlyContinue) { return }
    if (-not (Get-Command winget -ErrorAction SilentlyContinue)) { throw "Install $exe from $site, then run PUBLISH again." }
    if (-not (Ask "$exe is missing. Install it now?")) { throw "$exe is needed: $site" }
    winget install --id $id -e --source winget --accept-package-agreements --accept-source-agreements | Out-Host
    Refresh-Path; if (-not (Get-Command $exe -ErrorAction SilentlyContinue)) { throw "$exe could not be installed. Get it from $site, then run PUBLISH again." }
}
function Get-Checked($url, $to, $algorithm, $sum) {
    Write-Host "Downloading $(Split-Path $to -Leaf)"; $ProgressPreference = 'SilentlyContinue'
    Invoke-WebRequest $url -OutFile $to -UseBasicParsing
    if ((Get-FileHash $to -Algorithm $algorithm).Hash -ne $sum) { Remove-Item $to; throw "The download of $url was damaged. Run PUBLISH again." }
}
# A pendrive has no Windows owner, which git refuses without this. Only for this run.
$env:GIT_CONFIG_COUNT = '2'; $env:GIT_CONFIG_KEY_0 = 'safe.directory'; $env:GIT_CONFIG_VALUE_0 = '*'; $env:GIT_CONFIG_KEY_1 = 'core.safecrlf'; $env:GIT_CONFIG_VALUE_1 = 'false'
function Git { & git.exe -C $root @args; if ($LASTEXITCODE) { throw "git $($args[0]) did not work." } }
# Signs in to GitHub as the account of gh, whatever this PC has stored.
$asGh = @('-c', 'credential.helper=', '-c', 'credential.helper=!gh auth git-credential')

try {
    Say '1 of 6  Checking the folder'
    foreach ($f in 'porda.jks', 'keystore.properties') { if (-not (Test-Path (Join-Path $android $f))) { throw "android\$f is missing. It is the signing key: without it phones refuse the update. Copy it from your backup into the android folder." } }
    Need 'git' 'Git.Git' 'https://git-scm.com'
    Need 'gh' 'GitHub.cli' 'https://cli.github.com'
    if (-not (Test-Path (Join-Path $root '.git'))) { throw 'The hidden .git folder is missing. Copy the whole folder with COPY-TO-PENDRIVE, not only some files.' }

    Say '2 of 6  GitHub account'
    $ErrorActionPreference = 'Continue'; $me = & gh api user --jq .login 2>$null; $ErrorActionPreference = 'Stop'
    if (-not $me) {
        if ($Yes) { throw 'Not signed in to GitHub. Run: gh auth login' }
        Write-Host 'A browser opens. Sign in and type the code that is shown here.'
        & gh auth login --hostname github.com --git-protocol https --web
        $me = & gh api user --jq .login; if (-not $me) { throw 'The sign-in to GitHub did not work.' }
    }
    $id = & gh api user --jq .id
    $repo = Read-Trim (Join-Path $android 'repo.txt'); $moved = $false
    function May-Push($r) { $ErrorActionPreference = 'Continue'; (& gh api "repos/$r" --jq .permissions.push 2>$null) -eq 'true' }
    if (-not (May-Push $repo)) {
        Write-Host "You are signed in as $me, which may not change $repo." -ForegroundColor Red
        if ($Yes) { throw "Sign in with an account that may change $repo, or run PUBLISH.bat by hand to choose another repository." }
        Write-Host '  1  Sign in with another account'; Write-Host "  2  Use a repository of $me from now on"; Write-Host '  3  Stop'
        switch (Read-Host 'Choose 1, 2 or 3') {
            '1' { & gh auth login --hostname github.com --git-protocol https --web; $me = & gh api user --jq .login; $id = & gh api user --jq .id; if (-not (May-Push $repo)) { throw "$me may not change $repo either." } }
            '2' {
                $repo = "$me/zinema"; $moved = $true
                Write-Host 'Phones that already have the app keep looking at the old repository.'
                Write-Host 'They need the new APK installed by hand once; after that they follow the new one.'
                if (-not (Ask "Publish to https://github.com/$repo as a PUBLIC repository?")) { throw 'Stopped. Nothing was changed.' }
                if (-not $DryRun -and -not (May-Push $repo)) { & gh repo create $repo --public --description 'Home film site and Android app for local h5ai media servers'; if ($LASTEXITCODE) { throw 'The repository could not be made.' } }
            }
            default { throw 'Stopped. Nothing was changed.' }
        }
    }
    Write-Host "Account $me, repository $repo"
    $url = "https://github.com/$repo.git"

    Say '3 of 6  Tools for building'
    $places = @($env:ZINEMA_TOOLS, $toolDir) + @(Get-PSDrive -PSProvider FileSystem | ForEach-Object { "$($_.Root)android-tools" }) | Where-Object { $_ -and (Test-Path $_) }
    $jdk = $places | ForEach-Object { Get-ChildItem $_, "$_\jdk" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue } | Where-Object { Test-Path "$($_.FullName)\bin\javac.exe" } | Select-Object -First 1 -ExpandProperty FullName
    $sdk = @($places | ForEach-Object { "$_\sdk" }) + @($env:ANDROID_HOME, "$env:LOCALAPPDATA\Android\Sdk") | Where-Object { $_ -and (Test-Path "$_\platforms\android-36") -and (Test-Path "$_\build-tools\36.0.0") } | Select-Object -First 1
    if (-not $jdk -or -not $sdk) {
        Write-Host "This PC needs Java 17 and the Android SDK, about 0.7 GB, kept in $toolDir."
        Write-Host 'The Android SDK has a licence from Google: https://developer.android.com/studio/terms'
        if (-not (Ask 'Download them and accept that licence?')) { throw 'Stopped. Nothing was changed.' }
        New-Item -ItemType Directory -Force $toolDir | Out-Null; $tar = "$env:SystemRoot\System32\tar.exe"
        if (-not $jdk) {
            $a = (Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/17/hotspot?os=windows&architecture=x64&image_type=jdk')[0].binary.package
            Get-Checked $a.link "$toolDir\jdk.zip" 'SHA256' $a.checksum; & $tar -xf "$toolDir\jdk.zip" -C $toolDir; Remove-Item "$toolDir\jdk.zip"
            $jdk = (Get-ChildItem $toolDir -Directory -Filter 'jdk-17*' | Select-Object -First 1).FullName
        }
        if (-not $sdk) {
            $sdk = "$toolDir\sdk"; New-Item -ItemType Directory -Force "$sdk\cmdline-tools" | Out-Null
            if (-not (Test-Path "$sdk\cmdline-tools\latest")) {
                Get-Checked 'https://dl.google.com/android/repository/commandlinetools-win-17093898_latest.zip' "$toolDir\clt.zip" 'SHA1' '967ec3b35648fec8bb5720e2745b04073767a1ce'
                & $tar -xf "$toolDir\clt.zip" -C "$sdk\cmdline-tools"; Rename-Item "$sdk\cmdline-tools\cmdline-tools" 'latest'; Remove-Item "$toolDir\clt.zip"
            }
            Text "$toolDir\packages.txt" "platforms;android-36`nbuild-tools;36.0.0`nplatform-tools`n"; Text "$toolDir\yes.txt" ("y`r`n" * 40)
            $env:JAVA_HOME = $jdk; Write-Host 'Installing the Android SDK. This takes a few minutes.'
            & cmd /c "`"$sdk\cmdline-tools\latest\bin\sdkmanager.bat`" --sdk_root=$sdk --package_file=$toolDir\packages.txt < $toolDir\yes.txt > $toolDir\sdk.log 2>&1"
            if (-not (Test-Path "$sdk\build-tools\36.0.0")) { throw "The Android SDK was not installed. See $toolDir\sdk.log" }
        }
    }
    $env:JAVA_HOME = $jdk; $env:ANDROID_HOME = $sdk; Text (Join-Path $android 'local.properties') ('sdk.dir=' + $sdk.Replace('\', '/').Replace(':', '\:') + "`n")
    Write-Host "Java: $jdk"; Write-Host "Android SDK: $sdk"

    Say '4 of 6  Version'
    if (-not $moved) {   # someone may have published from another PC
        Git @asGh fetch --quiet $url main
        $new = [int](& git.exe -C $root rev-list --count HEAD..FETCH_HEAD)
        if ($new) {
            Write-Host "GitHub has $new newer change(s). Taking them in first."
            $dirty = & git.exe -C $root status --porcelain
            if ($dirty) { Git stash push --include-untracked --quiet }
            & git.exe -C $root merge --ff-only --quiet FETCH_HEAD; $ok = $LASTEXITCODE -eq 0
            if (-not $ok) { & git.exe -C $root -c user.name=$me -c "user.email=$id+$me@users.noreply.github.com" merge --no-edit --quiet FETCH_HEAD; $ok = $LASTEXITCODE -eq 0; if (-not $ok) { & git.exe -C $root merge --abort } }
            if ($dirty) { & git.exe -C $root stash pop --quiet; if ($LASTEXITCODE) { throw 'Your changes and the ones on GitHub touch the same lines. Files marked <<<<<<< need to be put right by hand or by an AI, then run PUBLISH again.' } }
            if (-not $ok) { throw 'Your changes and the ones on GitHub touch the same lines. Ask an AI or a developer to merge origin/main, then run PUBLISH again.' }
        }
    }
    $before = [IO.File]::ReadAllText($versionFile); $v = @{}; foreach ($l in $before -split "`n") { if ($l -match '^\s*(\w+)=(.*)$') { $v[$matches[1]] = $matches[2].Trim() } }
    $live = $null; try { $live = (New-Object Net.WebClient).DownloadString("https://github.com/$repo/releases/latest/download/version.json") | ConvertFrom-Json } catch { }
    $code = [int]$v.code; if ($live) { $code = [Math]::Max($code, [int]$live.code); Write-Host "On GitHub now: $($live.name)" }
    $code++; $last = if ($live) { $live.name } else { $v.name }; $p = $last.Split('.'); if ($p.Count -eq 2 -and $p[1] -eq '9') { $next = "$([int]$p[0] + 1).0" } else { $p[-1] = [string]([int]$p[-1] + 1); $next = $p -join '.' }
    if (-not $Version) { $Version = $next; if (-not $Yes) { $a = Read-Host "New version [Enter = $next]"; if ($a.Trim()) { $Version = $a.Trim() } } }
    if ($Version -notmatch '^\d+(\.\d+){1,3}$') { throw "'$Version' is not a version such as 1.8" }
    if (-not $Notes -and -not $Yes) { $Notes = Read-Host 'What is new? (one line)' }
    if (-not $Notes) { $Notes = 'Fixes and improvements' }
    Text $versionFile "code=$code`nname=$Version`n"; $repoBefore = Read-Trim (Join-Path $android 'repo.txt'); Text (Join-Path $android 'repo.txt') "$repo`n"

    Say "5 of 6  Building Zinema $Version. The first time on a PC takes several minutes."
    & cmd /c "cd /d `"$android`" && .\gradlew.bat --console=plain :app:testDebugUnitTest --tests *IntroTest* --tests *DeleteTest* --tests *FeatureTest* :app:assembleRelease > `"$log`" 2>&1"
    if ($LASTEXITCODE) { Get-Content $log | Select-String '^e: |error:|What went wrong' -Context 0, 3 | Select-Object -First 8 | Out-Host; throw "The app could not be built. The whole report: $log" }
    $out = Join-Path $android 'app\build\outputs\apk\release'; $apk = Join-Path $root 'apk'; New-Item -ItemType Directory -Force $apk | Out-Null
    $big = "Zinema-$Version.apk"; $old = "Zinema-$Version-old-devices.apk"; Get-ChildItem $apk -Filter 'Zinema*.apk' | Remove-Item
    Copy-Item "$out\app-arm64-v8a-release.apk" "$apk\$big"; Copy-Item "$out\app-armeabi-v7a-release.apk" "$apk\$old"
    $signer = Read-Trim (Join-Path $android 'signer.txt'); $parts = @{}
    foreach ($n in $big, $old) {
        $f = "$apk\$n"; $c = & "$sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs $f
        if ($LASTEXITCODE -or -not ($c -match $signer)) { throw "$n is not signed with the right key, so phones would refuse it. Put your own porda.jks and keystore.properties back." }
        $b = & "$sdk\build-tools\36.0.0\aapt2.exe" dump badging $f | Select-Object -First 1; if ($b -notmatch "versionCode='$code' versionName='$([regex]::Escape($Version))'") { throw "$n is not version $Version." }
        $parts[$n] = [ordered]@{ file = $n; size = (Get-Item $f).Length; sha256 = (Get-FileHash $f -Algorithm SHA256).Hash.ToLower() }
    }
    # The Windows app, where its tools are: windows\node_modules (npm install in windows) and windows\bin (ffmpeg.exe, ffprobe.exe, LICENSE).
    $exe = $null; $w = Join-Path $root 'windows'
    if ((Test-Path "$w\node_modules\electron\dist\electron.exe") -and (Test-Path "$w\bin\ffmpeg.exe")) {
        Write-Host 'Building the Windows app. This takes a few minutes.'
        $env:ZINEMA_VERSION = $Version; $env:CSC_IDENTITY_AUTO_DISCOVERY = 'false'; $whole = $Version; while ($whole.Split('.').Count -lt 3) { $whole += '.0' }
        & cmd /c "cd /d `"$w`" && node_modules\.bin\electron-builder.cmd --win nsis --x64 --publish never -c.extraMetadata.version=$whole > `"$log`" 2>&1"
        $exe = "Zinema-$Version.exe"; if ($LASTEXITCODE -or -not (Test-Path "$w\dist\$exe")) { throw "The Windows app could not be built. The whole report: $log" }
        Get-ChildItem $apk -Filter 'Zinema*.exe' | Remove-Item; Copy-Item "$w\dist\$exe" "$apk\$exe"
        $parts[$exe] = [ordered]@{ file = $exe; size = (Get-Item "$apk\$exe").Length; sha256 = (Get-FileHash "$apk\$exe" -Algorithm SHA256).Hash.ToLower() }
    } else { Write-Host 'The Windows app is left out: windows\node_modules or windows\bin is missing.' -ForegroundColor Yellow }
    $all = [ordered]@{ code = $code; name = $Version; arm64 = $parts[$big]; arm = $parts[$old] }; if ($exe) { $all.exe = $parts[$exe] }
    Text "$apk\version.json" (($all | ConvertTo-Json -Compress) + "`n")
    Write-Host "Built and signed: $apk"

    Say '6 of 6  GitHub'
    Git add -A
    $bad = & git.exe -C $root ls-files | Where-Object { $_ -match '\.(jks|keystore)$|keystore\.properties$|local\.properties$|tmdb\.txt$' }
    if ($bad) { & git.exe -C $root rm --cached --quiet $bad; throw "Private files were about to become public ($bad). They were taken out; check .gitignore, then run PUBLISH again." }
    if ($DryRun) { Git reset --quiet; Text $versionFile $before; Text (Join-Path $android 'repo.txt') "$repoBefore`n"; Say "TEST RUN DONE. Nothing was uploaded. Zinema $Version would go to $repo."; exit 0 }
    if (-not (Ask "Publish Zinema $Version to https://github.com/$repo ?")) { Git reset --quiet; throw 'Stopped before uploading.' }
    & git.exe -C $root diff --cached --quiet
    if ($LASTEXITCODE) { Git -c user.name=$me -c "user.email=$id+$me@users.noreply.github.com" commit --quiet -m "Zinema $Version" -m $Notes }
    $before = $null   # from here on the new version stays
    if ((& git.exe -C $root remote) -contains 'origin') { Git remote set-url origin $url } else { Git remote add origin $url }
    Git @asGh push --quiet origin HEAD:main
    Write-Host 'Uploading the APKs. This can take a few minutes.'
    $nf = Join-Path $env:TEMP 'zinema-notes.txt'; $story = $Notes; $cl = Join-Path $root 'CHANGELOG.md'
    if (Test-Path $cl) { $m = [regex]::Match([IO.File]::ReadAllText($cl), "(?ms)^## $([regex]::Escape($Version))\s*?\r?\n(.*?)(?=^## |\z)"); if ($m.Success) { $story = "## What is new`n`n" + $m.Groups[1].Value.Trim() } }
    $story += "`n`n## Which file`n`n- **$big** for phones and most TVs`n- **$old** when the first one does not install$(if ($exe) { "`n- **$exe** for Windows 10 and 11. Windows may say it does not know the publisher: choose More info, Run anyway" })`n`nInstall it over the old version: history and downloads stay. Zinema 1.5 and newer also find this update in Settings, App."
    Text $nf $story
    & gh release create "v$Version" "$apk\$big" "$apk\$old" $(if ($exe) { "$apk\$exe" }) "$apk\version.json" --repo $repo --title "Zinema $Version" --notes-file $nf
    if ($LASTEXITCODE) { throw 'The release was not finished. Check the internet and run PUBLISH again; it takes the next version number.' }
    # Asked directly: the public address can show the version before for a few minutes.
    $got = ''; foreach ($i in 1..6) { $got = & gh api "repos/$repo/releases/latest" --jq .tag_name; if ($got -eq "v$Version") { break }; Start-Sleep 3 }
    if ($got -ne "v$Version") { throw "Uploaded, but GitHub does not name it as the newest. Look at https://github.com/$repo/releases" }
    Say "DONE. Zinema $Version is on https://github.com/$repo/releases/latest"
    Write-Host 'Phones with the app find it by themselves, or through Settings, App, Check for updates.' -ForegroundColor Green
} catch {
    if ($before) { Text $versionFile $before; if ($repoBefore) { Text (Join-Path $android 'repo.txt') "$repoBefore`n" } }
    Write-Host ''; Write-Host "STOPPED: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
