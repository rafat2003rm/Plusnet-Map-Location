# Plusnet Map Location v3.1.0 — reproducible CLI build on this PC.
# Uses the pre-installed JDK 17 + Android SDK 34 under D:\android-toolchain
# and the existing Gradle user home (shared cache). No Android Studio,
# no emulator, no VM required. No Google Maps key is needed or accepted:
# embedded tiles are OpenStreetMap via OpenFreeMap (no API key).
#
# Usage:
#   .\build.ps1                     # unit tests + debug APK
#   .\build.ps1 assembleRelease     # release APK (unsigned without a keystore)

param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$AllArgs
)

$ErrorActionPreference = "Stop"
$env:JAVA_HOME = "D:\android-toolchain\jdk-win"
$env:ANDROID_HOME = "D:\android-toolchain\android-sdk-win"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = "D:\android-toolchain\gradle-home-win"

if ($AllArgs.Count -eq 0) { $AllArgs = @("testDebugUnitTest", "assembleDebug") }

# This PC: Windows Application Control blocks the AAPT2 binary downloaded
# into the Gradle cache ("Daemon startup failed"), while the SDK-signed
# build-tools copy runs. Point AGP at the SDK AAPT2 explicitly.
$argsList = @($AllArgs)
$argsList += "-Pandroid.aapt2FromMavenOverride=D:/android-toolchain/android-sdk-win/build-tools/34.0.0/aapt2.exe"

Push-Location $PSScriptRoot
try {
    & .\gradlew.bat @argsList
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}
