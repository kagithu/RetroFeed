$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$toolsRoot = Join-Path $projectRoot 'tools'
$jdkRoot = Join-Path $toolsRoot 'jdk8'
$sdkRoot = Join-Path $toolsRoot 'android-sdk'
$gradle = Join-Path $toolsRoot 'gradle-4.1\bin\gradle.bat'
$java = Get-ChildItem -LiteralPath $jdkRoot -Filter java.exe -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $_.Directory.Name -eq 'bin' } |
    Select-Object -First 1

if (-not $java) {
    throw "JDK 8 is not installed under $jdkRoot. Run tools\prepare-legacy-build.ps1 first."
}
if (-not (Test-Path -LiteralPath $gradle)) {
    throw "Gradle 4.1 is not installed under $toolsRoot. Run tools\prepare-legacy-build.ps1 first."
}
if (-not (Test-Path -LiteralPath (Join-Path $sdkRoot 'platforms\android-26\android.jar'))) {
    throw "Android SDK Platform 26 is missing under $sdkRoot."
}
if (-not (Test-Path -LiteralPath (Join-Path $sdkRoot 'build-tools\26.0.2\aapt.exe'))) {
    throw "Android Build Tools 26.0.2 are missing under $sdkRoot."
}

$env:JAVA_HOME = Split-Path (Split-Path $java.FullName -Parent) -Parent
$env:ANDROID_HOME = $sdkRoot
$env:ANDROID_SDK_ROOT = $sdkRoot
$env:PATH = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:PATH

Push-Location (Join-Path $projectRoot 'legacy-viewer')
try {
    & $gradle '--no-daemon' 'clean' 'assembleDebug'
    if ($LASTEXITCODE -ne 0) {
        throw "Legacy Android build failed with exit code $LASTEXITCODE."
    }
    $apkOutput = Join-Path (Get-Location) 'build\outputs\apk'
    $apk = Get-ChildItem -LiteralPath $apkOutput -Filter *.apk -File -Recurse |
        Select-Object -First 1
    if (-not $apk) {
        throw 'Gradle reported success but the APK was not found.'
    }
    Write-Output "APK: $($apk.FullName)"
} finally {
    Pop-Location
}
