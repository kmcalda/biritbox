param(
    [Parameter(Mandatory = $true)]
    [string] $BaseUrl,
    [string] $VideoId = "9Lxm0iSnKNc"
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")

function Write-Step([string] $Text) {
    Write-Output ""
    Write-Output "== $Text"
}

function Invoke-CurlHeaders([string] $Url) {
    $headers = & curl.exe -s -D - -o NUL -H "Range: bytes=0-1023" $Url
    $status = ($headers | Select-String -Pattern "^HTTP/").Line
    $range = ($headers | Select-String -Pattern "^content-range:").Line
    $type = ($headers | Select-String -Pattern "^content-type:").Line
    return "$status | $range | $type"
}

try {
    Write-Step "Health"
    $health = Invoke-RestMethod -Uri "$BaseUrl/health" -TimeoutSec 90
    Write-Output ($health | ConvertTo-Json -Compress)

    Write-Step "Diagnostics"
    $diag = Invoke-RestMethod -Uri "$BaseUrl/api/diag?video_id=$VideoId" -TimeoutSec 180
    $diag | ConvertTo-Json -Depth 6
    if (-not $diag.extract_ok) {
        Write-Output ""
        Write-Output "RESULT: extraction FAILED from this server."
        exit 1
    }

    Write-Step "Resolve"
    $resolve = Invoke-RestMethod -Uri "$BaseUrl/api/resolve/$VideoId" -TimeoutSec 180
    Write-Output "title:        $($resolve.title)"
    Write-Output "duration:     $($resolve.duration)s"
    Write-Output "video:        $($resolve.video_format_id) $($resolve.video_mime) $($resolve.video_bytes) bytes"
    Write-Output "audio:        $($resolve.audio_format_id) $($resolve.audio_mime) $($resolve.audio_bytes) bytes"

    Write-Step "Video range"
    Write-Output (Invoke-CurlHeaders "$BaseUrl$($resolve.video_url)")

    if ($resolve.audio_url) {
        Write-Step "Audio range"
        Write-Output (Invoke-CurlHeaders "$BaseUrl$($resolve.audio_url)")
    }

    Write-Output ""
    Write-Output "RESULT: extraction and media proxying work."
    Write-Output "Open $BaseUrl/ in the browser and press Start playback."
}
catch {
    Write-Output ""
    Write-Output "RESULT: check failed: $($_.Exception.Message)"
    if ($_.ErrorDetails) {
        Write-Output $_.ErrorDetails.Message
    }
    exit 1
}
