$ErrorActionPreference = 'Stop'
$ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Safari/537.36'
function Search([string]$q) {
    $enc = [uri]::EscapeDataString($q)
    try {
        $r = Invoke-WebRequest -Uri ("https://www.bing.com/search?q=" + $enc + "&setlang=zh-CN&count=20") -TimeoutSec 25 -UseBasicParsing -UserAgent $ua
        return $r.Content
    } catch {
        return ("ERROR " + $_.Exception.Message)
    }
}
$html = Search '陈智'
$html | Out-File -FilePath .\search-raw.html -Encoding UTF8

# 抽取搜索结果标题与摘要
$ms = [regex]::Matches($html, '<li class="b_algo".*?</li>', 'Singleline')
Write-Output ("RESULTS=" + $ms.Count)
$i = 0
foreach ($m in $ms) {
    $i++
    $b = $m.Value
    $t = [regex]::Match($b, '<h2[^>]*>\s*<a[^>]*>(.*?)</a>', 'Singleline')
    $h = [regex]::Match($b, '<a[^>]+href="([^"]+)"', 'Singleline')
    $p = [regex]::Match($b, '<p[^>]*>(.*?)</p>', 'Singleline')
    $clean = { param($s) ([regex]::Replace($s, '<[^>]+>', '')) }
    Write-Output ("--- " + $i + " ---")
    Write-Output ("TITLE: " + (& $clean $t.Groups[1].Value).Trim())
    Write-Output ("URL:   " + $h.Groups[1].Value)
    $snip = (& $clean $p.Groups[1].Value).Trim()
    if ($snip.Length -gt 320) { $snip = $snip.Substring(0,320) }
    Write-Output ("SNIP:  " + $snip)
}
