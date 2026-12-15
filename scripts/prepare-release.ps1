<#
.SYNOPSIS
  Stage 1 of the Plusweb Location two-stage release process: prepare a LOCAL
  TESTING release candidate. This script NEVER publishes, tags, pushes, or
  modifies the public version.json. Publication requires the owner's explicit
  approval phrase and scripts/publish-approved-release.ps1 (see AGENT.md).

.DESCRIPTION
  Optional parameters:
    -NewVersion X.Y.Z   Target version. If build.gradle.kts already carries
                        this versionName, it is kept (idempotent rerun);
                        otherwise versionName is set to it and versionCode
                        is incremented by 1.
                        Default: patch bump of the current versionName.
    -SkipTests          Skip unit tests + lint (not recommended).

  Steps: inspect Git state, refuse duplicate tags / versionCode reuse,
  update versionName/versionCode, run tests + lint, build the debug
  Testing APK, verify package/version + signature with aapt/apksigner,
  compute SHA-256, copy into Testing-APK/ (previous testing APKs are
  preserved), and write a testing report. No tag is created and
  version.json is never touched at this stage.

  No secrets are read, requested, printed, or embedded. GitHub access, when
  used by the publish script, relies on the owner's existing gh/git
  authentication and the built-in GITHUB_TOKEN in GitHub Actions.
#>
[CmdletBinding()]
param(
    [string]$NewVersion,
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$GradleFile = Join-Path $RepoRoot "native-app\app\build.gradle.kts"
$TestingDir = Join-Path $RepoRoot "Testing-APK"

function Write-Step([string]$Msg) { Write-Host "[prepare-release] $Msg" -ForegroundColor Cyan }
function Write-Warn2([string]$Msg) { Write-Host "[prepare-release] WARNING: $Msg" -ForegroundColor Yellow }

function Find-Git {
    $cmd = Get-Command git -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($candidate in @(
        "C:\Program Files\Git\bin\git.exe",
        "C:\Program Files\Git\cmd\git.exe",
        "$env:LOCALAPPDATA\Programs\Git\bin\git.exe"
    )) {
        if (Test-Path $candidate) { return $candidate }
    }
    return $null
}
$Git = Find-Git

# --- 1. Git working-tree inspection (informational; never discards work) ---
if ($Git) {
    Write-Step "Git status:"
    Push-Location $RepoRoot
    try {
        & $Git status --short
        $branch = & $Git rev-parse --abbrev-ref HEAD 2>$null
        Write-Step "Current branch: $branch"
    } finally { Pop-Location }
} else {
    Write-Warn2 "git was not found on PATH or in the usual install locations; continuing with the local testing build only. Install Git before publishing."
}

# --- 2. Read + validate current version -----------------------------------
$gradle = [IO.File]::ReadAllText($GradleFile)
if ($gradle -notmatch 'versionName\s*=\s*"([^"]+)"') { throw "Could not read versionName from $GradleFile" }
$currentName = $Matches[1]
if ($gradle -notmatch 'versionCode\s*=\s*(\d+)') { throw "Could not read versionCode from $GradleFile" }
$currentCode = [int]$Matches[1]

if (-not $NewVersion) {
    if ($currentName -notmatch '^(\d+)\.(\d+)\.(\d+)$') { throw "Current versionName '$currentName' is not strict semver." }
    $NewVersion = "{0}.{1}.{2}" -f [int]$Matches[1], [int]$Matches[2], ([int]$Matches[3] + 1)
}
if ($NewVersion -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$') {
    throw "Version '$NewVersion' is not strict semver MAJOR.MINOR.PATCH."
}
$tag = "v$NewVersion"

# --- 3. Duplicate-tag and versionCode-reuse guards --------------------------
if ($Git) {
    Push-Location $RepoRoot
    try {
        $existing = & $Git tag --list $tag
        if ($existing) { throw "Tag $tag already exists. Release tags are never reused." }
    } finally { Pop-Location }
}

$newCode = $currentCode
if ($NewVersion -ne $currentName) {
    $newCode = $currentCode + 1
    Write-Step "Bumping $currentName (code $currentCode) -> $NewVersion (code $newCode)"
    $gradle = $gradle -replace 'versionName\s*=\s*"[^"]+"', "versionName = `"$NewVersion`""
    $gradle = $gradle -replace 'versionCode\s*=\s*\d+', "versionCode = $newCode"
    [IO.File]::WriteAllText($GradleFile, $gradle, (New-Object Text.UTF8Encoding $false))
} else {
    Write-Step "versionName already $NewVersion (code $currentCode); keeping it (idempotent rerun)."
}

# --- 4. Tests + lint ----------------------------------------------------------
$nativeApp = Join-Path $RepoRoot "native-app"
$buildPs1 = Join-Path $nativeApp "build.ps1"
if (-not $SkipTests) {
    Write-Step "Running unit tests + lint..."
    & powershell -ExecutionPolicy Bypass -File $buildPs1 "testDebugUnitTest" "lintRelease"
    if ($LASTEXITCODE -ne 0) { throw "Tests or lint failed; no testing APK was produced." }
} else {
    Write-Warn2 "Tests/lint skipped by -SkipTests."
}

# --- 5. Build the local testing (debug) APK -----------------------------------
Write-Step "Building testing APK (assembleDebug)..."
& powershell -ExecutionPolicy Bypass -File $buildPs1 "assembleDebug"
if ($LASTEXITCODE -ne 0) { throw "assembleDebug failed." }
$debugApk = Join-Path $nativeApp "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $debugApk)) { throw "Debug APK not found at $debugApk" }

# --- 6. Verify package / version / signature ----------------------------------
$buildTools = Get-ChildItem "D:\android-toolchain\android-sdk-win\build-tools" -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | Select-Object -First 1
$aapt = $null; $apksigner = $null
if ($buildTools) {
    $aapt = Join-Path $buildTools.FullName "aapt.exe"
    $apksigner = Join-Path $buildTools.FullName "apksigner.bat"
}
$badging = ""
if ($aapt -and (Test-Path $aapt)) {
    $badging = (& $aapt dump badging $debugApk | Select-Object -First 1)
    Write-Step "Badging: $badging"
    $expected = "package: name='com.oneclick.locationfinder' versionCode='$newCode' versionName='$NewVersion'"
    if ($badging -notlike "$expected*") { throw "APK package/version mismatch. Expected prefix: $expected" }
} else {
    Write-Warn2 "aapt not found; package/version verification skipped."
}
$certLines = @()
if ($apksigner -and (Test-Path $apksigner)) {
    # apksigner needs JAVA_HOME (or java on PATH); build.ps1 sets it for its
    # own subprocess, so mirror that here instead of silently skipping.
    if (-not $env:JAVA_HOME -and (Test-Path "D:\android-toolchain\jdk-win")) {
        $env:JAVA_HOME = "D:\android-toolchain\jdk-win"
    }
    if ($env:JAVA_HOME) { $env:Path = "$env:JAVA_HOME\bin;$env:Path" }
    $certLines = @(& $apksigner verify --print-certs $debugApk 2>&1)
    if ($LASTEXITCODE -ne 0) { throw "apksigner verification FAILED for $debugApk : $($certLines -join ' ')" }
    $certLines | ForEach-Object { Write-Step "apksigner: $_" }
} else {
    Write-Warn2 "apksigner not found; signature verification skipped."
}

# --- 7. Hash + publish into Testing-APK/ (previous APK preserved) -------------
New-Item -ItemType Directory -Force -Path $TestingDir | Out-Null
$testsOutName = "Plusweb-Location-$tag-debug.apk"
$testsOut = Join-Path $TestingDir $testsOutName
if (Test-Path $testsOut) { throw "Testing APK $testsOut already exists; refusing to overwrite a previous testing build." }
Copy-Item $debugApk $testsOut
$sha = (Get-FileHash -Algorithm SHA256 $testsOut).Hash.ToLowerInvariant()
$size = (Get-Item $testsOut).Length
"$sha  $testsOutName" | Set-Content -Encoding ascii (Join-Path $TestingDir "SHA256.txt")
Write-Step "Testing APK: $testsOutName ($size bytes)"
Write-Step "SHA-256: $sha"

# --- 8. Testing report ---------------------------------------------------------
$reportPath = Join-Path $TestingDir "TESTING-REPORT-$tag.md"
$certText = ($certLines -join "`n")
$report = @"
# Plusweb Location $tag — Testing Report (Stage 1)

- Version: $NewVersion (versionCode $newCode)
- APK: $testsOutName ($size bytes)
- SHA-256: $sha
- Package: com.oneclick.locationfinder
- Badging: $badging
- Built: $(Get-Date -Format "yyyy-MM-dd HH:mm:ss")
- Tests/lint: $(if ($SkipTests) { "SKIPPED by operator" } else { "ran via build.ps1 (testDebugUnitTest + lintRelease)" })
- apksigner output:
``````
$certText
``````

## Approval
Install this exact APK (verify SHA-256 above), test on a real device, then
reply exactly: "Approve and publish version $NewVersion".
Nothing has been tagged, pushed, or published by this script, and
version.json was not modified.
"@
$report | Set-Content -Encoding utf8 $reportPath
Write-Step "Report: $reportPath"
Write-Step "Stage 1 complete. NOTHING was published. Await explicit approval: `"Approve and publish version $NewVersion`"."
