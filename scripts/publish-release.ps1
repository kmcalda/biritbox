param(
    [string]$Notes = "",
    [string]$NotesFile = "",
    [switch]$NoBuild,
    [switch]$NoUpload
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

$gradleFile = Join-Path $repoRoot "app\build.gradle.kts"
$gradleText = Get-Content $gradleFile -Raw
$versionCode = [int][regex]::Match($gradleText, "versionCode\s*=\s*(\d+)").Groups[1].Value
$versionName = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
if ($versionCode -le 0 -or -not $versionName) {
    throw "Could not read versionCode/versionName from app\build.gradle.kts"
}

if ($NotesFile) {
    $Notes = Get-Content $NotesFile -Raw
}
if (-not $Notes.Trim()) {
    $Notes = "BiritBox $versionName"
}

$tag = "v$versionName"
$apkName = "BiritBox-$versionName.apk"
$apkSource = Join-Path $repoRoot "app\build\outputs\apk\release\app-release.apk"
$releaseDir = Join-Path $repoRoot "build\release"
$apkPath = Join-Path $releaseDir $apkName
$manifestPath = Join-Path $releaseDir "version.json"

if (-not $NoBuild) {
    if (-not $env:JAVA_HOME) {
        $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
    }
    & (Join-Path $repoRoot "gradlew.bat") ":app:assembleRelease"
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle assembleRelease failed."
    }
}

if (-not (Test-Path $apkSource)) {
    throw "Release APK not found at $apkSource"
}

New-Item -ItemType Directory -Force $releaseDir | Out-Null
Copy-Item $apkSource $apkPath -Force
$apk = Get-Item $apkPath
$sha256 = (Get-FileHash $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()

$manifest = [ordered]@{
    versionCode = $versionCode
    versionName = $versionName
    apk = $apkName
    sha256 = $sha256
    sizeBytes = $apk.Length
    notes = $Notes.Trim()
}
$manifestJson = ($manifest | ConvertTo-Json -Depth 3) + "`n"
[System.IO.File]::WriteAllText($manifestPath, $manifestJson, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "Version:   $versionName ($versionCode)"
Write-Host "APK:       $apkPath"
Write-Host "Size:      $($apk.Length) bytes"
Write-Host "SHA-256:   $sha256"
Write-Host "Manifest:  $manifestPath"

if ($NoUpload) {
    Write-Host "NoUpload set; GitHub release was not touched."
    exit 0
}

$token = $env:GITHUB_TOKEN
if (-not $token) {
    $credential = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
    $token = ($credential | Where-Object { $_ -like "password=*" }) -replace "^password=", ""
}
if (-not $token) {
    throw "No GitHub token. Set GITHUB_TOKEN or sign in with git credentials."
}

$headers = @{
    Authorization = "Bearer $token"
    Accept = "application/vnd.github+json"
    "X-GitHub-Api-Version" = "2022-11-28"
    "User-Agent" = "BiritBox-Release"
}
$api = "https://api.github.com/repos/kmcalda/biritbox"

$existingTag = git tag --list $tag
if (-not $existingTag) {
    git tag $tag
    if ($LASTEXITCODE -ne 0) { throw "Could not create tag $tag" }
}
git push origin $tag
if ($LASTEXITCODE -ne 0) {
    throw "Could not push tag $tag. Push the commit and run the script again."
}

$release = $null
try {
    $release = Invoke-RestMethod -Headers $headers -Uri "$api/releases/tags/$tag" -TimeoutSec 30
} catch {
    $release = $null
}

if (-not $release) {
    $body = @{
        tag_name = $tag
        name = "BiritBox $versionName"
        body = $Notes.Trim()
        draft = $false
        prerelease = $false
    } | ConvertTo-Json -Depth 3
    $release = Invoke-RestMethod -Method Post -Headers $headers -ContentType "application/json" `
        -Body $body -Uri "$api/releases" -TimeoutSec 60
    Write-Host "Created release: $($release.html_url)"
}

function Publish-Asset {
    param(
        [object]$Release,
        [string]$Path,
        [string]$Name,
        [string]$ContentType
    )

    $current = Invoke-RestMethod -Headers $headers -Uri "$api/releases/$($Release.id)" -TimeoutSec 30
    foreach ($asset in @($current.assets | Where-Object { $_.name -eq $Name })) {
        Invoke-RestMethod -Method Delete -Headers $headers `
            -Uri "$api/releases/assets/$($asset.id)" -TimeoutSec 30
    }
    $uploadUrl = ($Release.upload_url -replace "\{.*$", "") + "?name=$([uri]::EscapeDataString($Name))"
    $uploaded = Invoke-RestMethod -Method Post -Headers $headers -ContentType $ContentType `
        -InFile $Path -Uri $uploadUrl -TimeoutSec 900
    Write-Host "Uploaded $Name ($($uploaded.size) bytes)"
    return $uploaded
}

$apkAsset = Publish-Asset -Release $release -Path $apkPath -Name $apkName `
    -ContentType "application/vnd.android.package-archive"
Publish-Asset -Release $release -Path $manifestPath -Name "version.json" `
    -ContentType "application/json" | Out-Null

$latestManifest = "https://github.com/kmcalda/biritbox/releases/latest/download/version.json"
$downloadUrl = "https://github.com/kmcalda/biritbox/releases/download/$tag/$apkName"
Write-Host ""
Write-Host "Release:   $($release.html_url)"
Write-Host "APK:       $downloadUrl"
Write-Host "Manifest:  $latestManifest"
