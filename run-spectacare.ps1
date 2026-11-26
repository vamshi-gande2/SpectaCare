param(
    [switch]$SkipBuild,
    [string]$AvdName = "SpectaCare_Pixel_API35"
)

$ErrorActionPreference = "Stop"

if (-not $env:JAVA_HOME) {
    $jbrCandidates = @(
        "C:\Program Files\JetBrains\IntelliJ IDEA Community Edition 2025.2.6.2\jbr",
        "C:\Users\vamsh\AppData\Local\Programs\IntelliJ IDEA 2026.1.1\jbr",
        "C:\Program Files\Android\Android Studio\jbr"
    )
    foreach ($candidate in $jbrCandidates) {
        if (Test-Path "$candidate\bin\java.exe") {
            $env:JAVA_HOME = $candidate
            break
        }
    }
}

$sdkDir = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$env:ANDROID_HOME = $sdkDir
$adb = "$sdkDir\platform-tools\adb.exe"
$emulator = "$sdkDir\emulator\emulator.exe"
$apkPath = "$PSScriptRoot\android\app\build\outputs\apk\debug\app-debug.apk"

if (-not $SkipBuild -or -not (Test-Path $apkPath)) {
    Write-Host "Building SpectaCare debug APK..."
    & "$PSScriptRoot\android\gradlew.bat" -p "$PSScriptRoot\android" assembleDebug --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle assembleDebug failed." }
}

$onlineDevices = (& $adb devices | Select-String -Pattern "\tdevice$")
if (-not $onlineDevices) {
    Write-Host "Starting Android Emulator ($AvdName)..."
    Start-Process -FilePath $emulator -ArgumentList "-avd", $AvdName, "-no-snapshot-load"
    & $adb wait-for-device
    do {
        Start-Sleep -Seconds 2
        $boot = (& $adb shell getprop sys.boot_completed 2>$null).Trim()
    } while ($boot -ne "1")
}

Write-Host "Installing SpectaCare..."
& $adb install -r $apkPath
if ($LASTEXITCODE -ne 0) { throw "adb install failed." }

Write-Host "Launching SpectaCare..."
& $adb shell am start -n "com.spectacare.app/.MainActivity"
