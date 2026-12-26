$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$toolsRoot = Join-Path $projectRoot 'tools'
$archives = Join-Path $toolsRoot 'archives'
$jdkRoot = Join-Path $toolsRoot 'jdk8'
$gradleRoot = Join-Path $toolsRoot 'gradle-4.1'
$sdkRoot = Join-Path $toolsRoot 'android-sdk'
$jdkArchive = Join-Path $archives 'OpenJDK8U-jdk_x64_windows_hotspot.zip'
$gradleArchive = Join-Path $archives 'gradle-4.1-bin.zip'
$sdkToolsArchive = Join-Path $archives 'android-sdk-tools-r25.2.5-windows.zip'

foreach ($archive in @($jdkArchive, $gradleArchive, $sdkToolsArchive)) {
    if (-not (Test-Path -LiteralPath $archive)) {
        throw "Required archive is missing: $archive"
    }
}

$tar = Get-Command tar.exe -ErrorAction SilentlyContinue
if (-not $tar) {
    throw 'Windows tar.exe is required to extract the legacy tool archives.'
}

function Expand-ToolArchive($archive, $stage) {
    if (Test-Path -LiteralPath $stage) {
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $stage | Out-Null
    & $tar.Source '-xf' $archive '-C' $stage
    if ($LASTEXITCODE -ne 0) {
        throw "Could not extract archive: $archive"
    }
}

New-Item -ItemType Directory -Force -Path $toolsRoot, $sdkRoot | Out-Null

$jdk = Get-ChildItem -LiteralPath $jdkRoot -Filter java.exe -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $_.Directory.Name -eq 'bin' } |
    Select-Object -First 1
if (-not $jdk) {
    $stage = Join-Path $toolsRoot 'prepare-stage-jdk'
    Expand-ToolArchive $jdkArchive $stage
    $extracted = Get-ChildItem -LiteralPath $stage -Directory | Select-Object -First 1
    if (-not $extracted -or -not (Test-Path -LiteralPath (Join-Path $extracted.FullName 'bin\java.exe'))) {
        throw 'JDK archive did not contain the expected java.exe.'
    }
    if (Test-Path -LiteralPath $jdkRoot) {
        Remove-Item -LiteralPath $jdkRoot -Recurse -Force
    }
    Move-Item -LiteralPath $extracted.FullName -Destination $jdkRoot
    Remove-Item -LiteralPath $stage -Recurse -Force
}

if (-not (Test-Path -LiteralPath (Join-Path $gradleRoot 'bin\gradle.bat'))) {
    $stage = Join-Path $toolsRoot 'prepare-stage-gradle'
    Expand-ToolArchive $gradleArchive $stage
    $extracted = Get-ChildItem -LiteralPath $stage -Directory | Select-Object -First 1
    if (-not $extracted -or -not (Test-Path -LiteralPath (Join-Path $extracted.FullName 'bin\gradle.bat'))) {
        throw 'Gradle archive did not contain the expected gradle.bat.'
    }
    if (Test-Path -LiteralPath $gradleRoot) {
        Remove-Item -LiteralPath $gradleRoot -Recurse -Force
    }
    Move-Item -LiteralPath $extracted.FullName -Destination $gradleRoot
    Remove-Item -LiteralPath $stage -Recurse -Force
}

$sdkManager = Join-Path $sdkRoot 'tools\bin\sdkmanager.bat'
if (-not (Test-Path -LiteralPath $sdkManager)) {
    $stage = Join-Path $toolsRoot 'prepare-stage-sdk'
    Expand-ToolArchive $sdkToolsArchive $stage
    $extractedTools = Join-Path $stage 'tools'
    if (-not (Test-Path -LiteralPath (Join-Path $extractedTools 'bin\sdkmanager.bat'))) {
        throw 'Android SDK tools archive did not contain the expected SDK Manager.'
    }
    $sdkTools = Join-Path $sdkRoot 'tools'
    $robocopy = Get-Command robocopy.exe -ErrorAction SilentlyContinue
    if (-not $robocopy) {
        throw 'Windows robocopy.exe is required to install Android SDK tools.'
    }
    & $robocopy.Source $extractedTools $sdkTools '/E' '/COPY:DAT' '/R:2' '/W:2' `
        '/NFL' '/NDL' '/NJH' '/NJS' '/NP'
    if ($LASTEXITCODE -ge 8) {
        throw "Could not copy extracted Android SDK tools (robocopy exit code $LASTEXITCODE)."
    }
    Remove-Item -LiteralPath $stage -Recurse -Force
}

Write-Output "Legacy toolchain files installed under $toolsRoot."
Write-Output 'Install platforms;android-26 and build-tools;26.0.2 with the SDK Manager.'
Write-Output "SDK Manager: $sdkManager"
