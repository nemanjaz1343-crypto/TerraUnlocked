<#
Local in-place upgrade test. Publishes nothing and never needs the real signing key.

Builds the baseline (default: tag v0.5.51) and the current working tree with a
throwaway LOCAL TEST key, then on an emulator:
  install baseline -> write user data -> install -r candidate -> verify user data.

If the working tree still has the baseline versionCode, the candidate copy (not
the working tree) gets versionCode + 1 and versionName "<baseline>.1".

Usage: powershell -ExecutionPolicy Bypass -File scripts\test-upgrade-local.ps1 -Serial emulator-5580
#>
param(
    [string]$BaselineRef = 'v0.5.51',
    [string]$Serial = 'emulator-5580'
)
$ErrorActionPreference = 'Stop'
if ($Serial -notlike 'emulator-*') { throw 'This test uninstalls the app first; it only runs on an emulator.' }

$root = Split-Path $PSScriptRoot -Parent
$dev = Join-Path $env:USERPROFILE '.terra-dev'
$work = Join-Path $dev 'upgrade-test'
$pkg = 'com.terraunlocked'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$signer = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0\apksigner.bat'
$gradle = Join-Path $dev 'gradle-8.11.1\bin\gradle.bat'
$git = 'C:\Program Files\Git\cmd\git.exe'

function Get-AppVersion($dir) {
    $text = [IO.File]::ReadAllText("$dir\app\build.gradle.kts")
    [pscustomobject]@{
        Code = [int][regex]::Match($text, 'versionCode = (\d+)').Groups[1].Value
        Name = [regex]::Match($text, 'versionName = "([^"]+)"').Groups[1].Value
    }
}
function Invoke-Test($name, $expected, $previous) {
    $out = & $adb -s $Serial shell am instrument -w -r -e signedUpgrade true -e previousVersion $previous `
        -e expectedVersion $expected -e class "com.terraunlocked.BetaUpgradeInstrumentedTest#$name" `
        "$pkg.test/androidx.test.runner.AndroidJUnitRunner"
    $text = $out -join "`n"
    # Status -3/-4 means ignored/assumption failed: the test did not really run.
    if ($text -notmatch 'OK \(1 test\)' -or $text -match 'INSTRUMENTATION_STATUS_CODE: -[34]') { throw "FAILED: $name`n$text" }
    Write-Output "PASS  $name"
}
function Install-Apk([string[]]$options, $apk) {
    $out = (& $adb -s $Serial install @options $apk) -join ' '
    if ($out -notmatch 'Success') { throw "Install failed: $apk $out" }
}

# --- isolated source copies ---
if (Test-Path "$work\baseline") { Remove-Item "$work\baseline\app\src", "$work\candidate\app\src" -Recurse -Force -ErrorAction SilentlyContinue }
New-Item -ItemType Directory -Force "$work\baseline", "$work\candidate" | Out-Null
& $git -C $root archive --format=zip -o "$work\baseline.zip" $BaselineRef
if ($LASTEXITCODE) { throw 'git archive failed' }
Expand-Archive "$work\baseline.zip" "$work\baseline" -Force
robocopy $root "$work\candidate" /E /XD .git .gradle build .idea .kotlin /XF local.properties /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw 'Copy failed' }

$old = Get-AppVersion "$work\baseline"
$new = Get-AppVersion "$work\candidate"
if ($new.Code -le $old.Code) {
    $file = "$work\candidate\app\build.gradle.kts"
    $text = [IO.File]::ReadAllText($file)
    $text = $text -replace 'versionCode = \d+', "versionCode = $($old.Code + 1)"
    $text = $text -replace 'versionName = "[^"]+"', "versionName = `"$($old.Name).1`""
    [IO.File]::WriteAllText($file, $text)
    $new = Get-AppVersion "$work\candidate"
}
Write-Output "Upgrade: $($old.Name) ($($old.Code)) -> $($new.Name) ($($new.Code))"

# --- build both in parallel with the throwaway key ---
$env:TERRA_KEYSTORE_PATH = "$dev\local-test.jks"
$env:TERRA_KEYSTORE_PASSWORD = 'localtest'
$env:TERRA_KEY_ALIAS = 'localtest'
$env:TERRA_KEY_PASSWORD = 'localtest'
$env:TERRA_SIGNED_SMOKE = 'true'
$jobs = @(
    @{ Dir = 'baseline'; Tasks = ':app:assembleRelease' },
    @{ Dir = 'candidate'; Tasks = ':app:assembleRelease :app:assembleReleaseAndroidTest' }
) | ForEach-Object {
    $p = Start-Process $gradle -ArgumentList "-p `"$work\$($_.Dir)`" $($_.Tasks) --console=plain" -PassThru -NoNewWindow `
        -RedirectStandardOutput "$work\$($_.Dir).log" -RedirectStandardError "$work\$($_.Dir).err.log"
    $null = $p.Handle   # keeps ExitCode readable
    @{ Name = $_.Dir; Process = $p }
}
foreach ($job in $jobs) {
    $job.Process.WaitForExit()
    if ($job.Process.ExitCode) { throw "Build failed: $($job.Name); see $work\$($job.Name).err.log" }
    Write-Output "Built $($job.Name)"
}
$oldApk = "$work\baseline\app\build\outputs\apk\release\app-release.apk"
$newApk = "$work\candidate\app\build\outputs\apk\release\app-release.apk"
$rawTest = (Get-ChildItem "$work\candidate\app\build\outputs\apk\androidTest" -Recurse -Filter *.apk | Select-Object -First 1).FullName
$testApk = "$work\test.apk"
& $signer sign --ks $env:TERRA_KEYSTORE_PATH --ks-key-alias localtest --ks-pass env:TERRA_KEYSTORE_PASSWORD --key-pass env:TERRA_KEY_PASSWORD --out $testApk $rawTest
if ($LASTEXITCODE) { throw 'Signing the test APK failed' }

# --- upgrade on the emulator ---
# -u also lists removed packages whose data was kept; they block installing an older version.
$installed = (& $adb -s $Serial shell pm list packages -u $pkg) -join ' '
foreach ($p in "$pkg.test", $pkg) { if ($installed -match "package:$([regex]::Escape($p))(\s|$)") { & $adb -s $Serial uninstall $p | Out-Null } }
Install-Apk @() $oldApk
Install-Apk @('-t') $testApk
Invoke-Test seedPreviousRelease $new.Name $old.Name
Invoke-Test verifyOnDiskBeforeUpgrade $new.Name $old.Name
Install-Apk @('-r') $newApk
Write-Output 'Installed candidate over baseline'
Invoke-Test verifyUpdatedRelease $new.Name $old.Name
& $adb -s $Serial shell am force-stop $pkg
$start = (& $adb -s $Serial shell am start -W -n "$pkg/.MainActivity") -join ' '
if ($start -notmatch 'Status: ok') { throw "Launch failed: $start" }
Start-Sleep 8
if (-not (& $adb -s $Serial shell pidof $pkg)) { throw 'App crashed after launch' }
Write-Output 'PASS  app starts after upgrade'
Invoke-Test verifyUpdatedRelease $new.Name $old.Name
Write-Output 'UPGRADE TEST PASSED: user data preserved'
