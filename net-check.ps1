$ErrorActionPreference = 'Stop'
try {
    $r = Invoke-WebRequest -Uri 'https://www.bing.com/search?q=%E9%99%88%E6%99%BA' -TimeoutSec 20 -UseBasicParsing
    Write-Output ("STATUS=" + $r.StatusCode)
    Write-Output ("LEN=" + $r.Content.Length)
} catch {
    Write-Output ("FAILED=" + $_.Exception.Message)
}
