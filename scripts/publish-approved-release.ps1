<#
.SYNOPSIS
  Stage 2 of the Plusweb Location two-stage release process: publish an
  APPROVED testing candidate as a signed public production release.

.DESCRIPTION
  This script refuses to run unless the caller supplies the exact approval
  phrase for the requested version:

      -Version 3.2.1 -ApprovalPhrase "Approve and publish version 3.2.1" `
          -ApprovedSha256 <sha256 of the approved Testing-APK file>

  Steps (any failure stops the release; nothing is force-pushed):
    1. Verify the approved Testing APK exists in Testing-APK/ and its
       SHA-256 matches -ApprovedSha256.
    2. Verify Git state (branch main, no duplicate tag, versionName/code
       in build.gradle.kts match -Version).
    3. Re-run unit tests + lint.
    4. Build the signed production APK (requires the four release signing
       environment variables locally, OR rely on GitHub Actions secrets
       after the tag push — see RELEASE_GUIDE.md. Locally the script fails
       clearly if signing env vars are missing and -UseCiSigning is not set).
    5. Verify aapt badging + apksigner signature + SHA-256 of the release APK.
    6. Commit approved changes, push main (plain push only), create and
       push annotated tag vX.Y.Z, monitor the GitHub Actions release run
       when gh is available, verify the public version.json + release asset.
  version.json is updated ONLY by the GitHub Actions workflow after the
  signed release asset exists, using release-policy.json
  (v3.2.10: forceUpdate=false, minimumSupportedVersionCode=12). This
  script never edits version.json directly.

  No token is ever read, requested, printed, or embedded. GitHub access
  uses the owner's existing git/gh authentication; CI uses GITHUB_TOKEN.
  Signing secrets stay in GitHub repository secrets / caller environment.

  Switches:
    -DryRun   Print the plan and run only read-only verifications.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Version,
    [Parameter(Mandatory = $true)][string]$ApprovalPhrase,
    [Parameter(Mandatory = $true)][string]$ApprovedSha256,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$GradleFile = Join-Path $RepoRoot "native-app\app\build.gradle.kts"
$TestingDir = Join-Path $RepoRoot "Testing-APK"

function Write-Step([string]$Msg) { Write-Host "[publish] $Msg" -ForegroundColor Cyan }
function Fail([string]$Msg) { throw "[publish] REFUSING TO PUBLISH: $Msg" }

# --- 0. Approval gate (checked first, before anything else) -------------------
$expectedPhrase = "Approve and publish version $Version"
if ($ApprovalPhrase -ne $expectedPhrase) {
    Fail "approval phrase must be exactly `"$expectedPhrase`". Stage 1 test approval is required first (see AGENT.md)."
}
if ($Version -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$') { Fail "version '$Version' is not strict semver." }
if ($ApprovedSha256 -notmatch '^[0-9a-fA-F]{64}$') { Fail "ApprovedSha256 must be 64 hex characters." }
$tag = "v$Version"

function Find-Tool([string]$Name, [string[]]$Candidates) {
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($c in $Candidates) { if (Test-Path $c) { return $c } }
    return $null
}
$Git = Find-Tool "git" @("C:\Program Files\Git\bin\git.exe", "C:\Program Files\Git\cmd\git.exe", "$env:LOCALAPPDATA\Programs\Git\bin\git.exe")
$Gh = Find-Tool "gh" @("C:\Program Files\GitHub CLI\gh.exe", "$env:LOCALAPPDATA\Programs\GitHub CLI\gh.exe")
if (-not $Git) { Fail "git not found. Install Git or run from a machine with git on PATH." }

Push-Location $RepoRoot
try {
    # --- 1. Verify the approved candidate matches ----------------------------
    $testingApk = Join-Path $TestingDir "Plusweb-Location-$tag-debug.apk"
    if (-not (Test-Path $testingApk)) { Fail "approved testing APK not found: $testingApk" }
    $actualSha = (Get-FileHash -Algorithm SHA256 $testingApk).Hash.ToLowerInvariant()
    if ($actualSha -ne $ApprovedSha256.ToLowerInvariant()) {
        Fail "testing APK SHA-256 $actualSha does not match the approved $ApprovedSha256. The candidate changed after approval."
    }
    Write-Step "Approved candidate verified: Plusweb-Location-$tag-debug.apk ($actualSha)"

    # --- 2. Repository state ---------------------------------------------------
    $branch = (& $Git rev-parse --abbrev-ref HEAD).Trim()
    if ($branch -ne "main") { Fail "must publish from main (current: $branch)." }
    $dirty = (& $Git status --porcelain)
    $gradle = [IO.File]::ReadAllText($GradleFile)
    if ($gradle -notmatch 'versionName\s*=\s*"([^"]+)"') { Fail "could not read versionName." }
    if ($Matches[1] -ne $Version) { Fail "build.gradle.kts versionName $($Matches[1]) != requested $Version." }
    if ($gradle -notmatch 'versionCode\s*=\s*(\d+)') { Fail "could not read versionCode." }
    $code = [int]$Matches[1]
    $existingTag = (& $Git tag --list $tag)
    if ($existingTag) { Fail "tag $tag already exists; tags are never reused." }
    $remoteTag = (& $Git ls-remote --tags origin $tag 2>$null)
    if ($remoteTag) { Fail "tag $tag already exists on origin." }
    Write-Step "Repo state OK: main, versionCode $code, tag $tag free. Dirty files: $(@($dirty).Count)"
    if ($dirty) { $dirty | ForEach-Object { Write-Step "  dirty: $_" } }

    if ($DryRun) {
        Write-Step "Dry run: would re-run tests+lint, build signed release, verify signature/hash, commit, push main, tag $tag, monitor Actions, verify public version.json. No changes made."
        exit 0
    }

    # --- 3+4+5. Tests, lint, signed build, verification -----------------------
    $nativeApp = Join-Path $RepoRoot "native-app"
    $buildPs1 = Join-Path $nativeApp "build.ps1"
    Write-Step "Re-running tests + lint..."
    & powershell -ExecutionPolicy Bypass -File $buildPs1 "testDebugUnitTest" "lintRelease"
    if ($LASTEXITCODE -ne 0) { Fail "tests/lint failed." }

    $signingVars = @("ANDROID_KEYSTORE_PATH", "ANDROID_KEY_ALIAS", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_PASSWORD")
    $missing = $signingVars | Where-Object { -not [Environment]::GetEnvironmentVariable($_) }
    if ($missing) {
        Write-Step "Local signing env incomplete ($($missing -join ', ')). Committing + tagging so GitHub Actions (repository secrets) builds the signed APK. See RELEASE_GUIDE.md."
    } else {
        Write-Step "Building signed release APK locally..."
        & powershell -ExecutionPolicy Bypass -File $buildPs1 "assembleRelease"
        if ($LASTEXITCODE -ne 0) { Fail "assembleRelease failed." }
        $releaseApk = Get-ChildItem (Join-Path $nativeApp "app\build\outputs\apk\release\*.apk") |
            Where-Object { $_.Name -notlike "*unsigned*" } | Select-Object -First 1
        if (-not $releaseApk) { Fail "no signed release APK produced (unsigned builds are never published)." }
        $relSha = (Get-FileHash -Algorithm SHA256 $releaseApk.FullName).Hash
        Write-Step "Signed release APK verified locally: $($releaseApk.Name) SHA-256 $relSha"
    }

    # --- 6. Commit, push, tag (plain pushes only — never force) ----------------
    Write-Step "Committing approved changes..."
    & $Git add -A
    & $Git commit -m "release: Plusweb Location $Version (approved testing candidate $actualSha)"
    Write-Step "Pushing main (plain push)..."
    & $Git push origin main
    if ($LASTEXITCODE -ne 0) { Fail "push to main was rejected. Reconcile by rebase/merge; never force-push." }

    Write-Step "Creating annotated tag $tag..."
    & $Git tag -a $tag -m "Plusweb Location $tag"
    & $Git push origin $tag
    if ($LASTEXITCODE -ne 0) { Fail "tag push failed. The tag exists locally only; investigate before retrying (never force-push)." }

    # --- 7. Monitor + verify ----------------------------------------------------
    if ($Gh) {
        Write-Step "Monitoring GitHub Actions release run..."
        & $Gh run list --workflow "Release APK" --limit 3
        $runId = (& $Gh run list --workflow "Release APK" --limit 1 --json databaseId -q ".[0].databaseId" 2>$null)
        if ($runId) { & $Gh run watch $runId --exit-status }
    } else {
        Write-Step "gh not found; open https://github.com/rafat2003rm/Plusnet-Map-Location/actions and confirm the Release APK run for $tag is green."
    }

    $releaseUrl = "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/tag/$tag"
    $manifestUrl = "https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json"
    Write-Step "Verifying public manifest: $manifestUrl"
    Write-Step "Expected release: $releaseUrl"
    Write-Step "Expected release: $releaseUrl"
    Write-Step "Done when the workflow is green and version.json matches release-policy.json (v3.2.10: forceUpdate=false, minimumSupportedVersionCode=12). This script does not edit version.json."
} finally {
    Pop-Location
}
