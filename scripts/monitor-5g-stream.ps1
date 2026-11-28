# Monitor Sunshine/Tailscale path during a Moonlight stream attempt.
# Samples every 500ms for up to 120s. Logs to timestamped file.

$ErrorActionPreference = 'Continue'
$outDir = Join-Path $env:TEMP 'wb-stream-monitor'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $outDir "monitor-$stamp.csv"
$summary = Join-Path $outDir "summary-$stamp.txt"
$sunLog = 'C:\Program Files\Sunshine\config\sunshine.log'
$padIp = '100.74.136.33'
$pcTs = '100.81.73.56'
$seconds = 120
$intervalMs = 500

"ts,event,detail" | Set-Content -Path $log -Encoding UTF8

function Write-Event([string]$event, [string]$detail) {
    $ts = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss.fff')
    "$ts,$event,`"$detail`"" | Add-Content -Path $log -Encoding UTF8
    Write-Host "[$ts] $event $detail"
}

Write-Event 'MONITOR_START' "pad=$padIp pc=$pcTs duration=${seconds}s interval=${intervalMs}ms"

# baseline sunshine log offset
$sunSize = (Get-Item $sunLog).Length
Write-Event 'SUNSHINE_LOG_OFFSET' "bytes=$sunSize"

$padOnlinePrev = $null
$establishedPrev = 0

for ($i = 0; $i -lt ($seconds * 1000 / $intervalMs); $i++) {
    $now = Get-Date

    # Tailscale peer state (throttled: every 2s)
    if ($i % 4 -eq 0) {
        try {
            $st = & tailscale status 2>&1 | Out-String
            $line = ($st -split "`n") | Where-Object { $_ -match 'pad|xiaomi' } | Select-Object -First 1
            Write-Event 'TS_STATUS' ($line -replace ',', ';')
        } catch {
            Write-Event 'TS_STATUS_ERR' $_.Exception.Message
        }
    }

    # Ping pad (every 1s)
    if ($i % 2 -eq 0) {
        $ping = Test-Connection -ComputerName $padIp -Count 1 -ErrorAction SilentlyContinue
        if ($ping) {
            Write-Event 'PING_PAD' "ms=$($ping.Latency)"
        } else {
            Write-Event 'PING_PAD' 'FAIL'
        }
    }

    # TCP 47984/47989 local listen
    if ($i % 4 -eq 0) {
        $listen = netstat -ano | Select-String ':47984|:47989' | Where-Object { $_ -match 'LISTENING' }
        Write-Event 'LISTEN' (($listen | ForEach-Object { ($_ -replace '\s+', ' ').Trim() }) -join ' | ')
    }

    # Established connections involving pad TS IP
    $est = Get-NetTCPConnection -ErrorAction SilentlyContinue |
        Where-Object { $_.RemoteAddress -eq $padIp -or $_.LocalAddress -eq $padIp }
    $estCount = @($est).Count
    if ($estCount -ne $establishedPrev) {
        $detail = ($est | ForEach-Object { "$($_.LocalAddress):$($_.LocalPort)->$($_.RemoteAddress):$($_.RemotePort)/$($_.State)" }) -join '; '
        Write-Event 'TCP_PAD' "count=$estCount $detail"
        $establishedPrev = $estCount
    }

    # New sunshine log lines
    $curSize = (Get-Item $sunLog).Length
    if ($curSize -gt $sunSize) {
        $fs = [IO.File]::Open($sunLog, 'Open', 'Read', 'ReadWrite')
        try {
            $fs.Seek($sunSize, 'Begin') | Out-Null
            $sr = New-Object IO.StreamReader($fs)
            $new = $sr.ReadToEnd()
            $sr.Close()
        } finally { $fs.Close() }
        $sunSize = $curSize
        foreach ($line in ($new -split "`r?`n")) {
            if ($line.Trim().Length -eq 0) { continue }
            if ($line -match 'CLIENT|CONNECT|DISCONNECT|WSASendMsg|error|Error|fail|Fail|47984|47989') {
                Write-Event 'SUNSHINE' $line.Trim()
            }
        }
    }

    Start-Sleep -Milliseconds $intervalMs
}

Write-Event 'MONITOR_END' "log=$log"

@(
    "Monitor complete: $log",
    "Look for: PING_PAD FAIL runs, TS_STATUS idle/offline, SUNSHINE CLIENT CONNECTED/DISCONNECTED, WSASendMsg, TCP_PAD spikes."
) | Set-Content -Path $summary -Encoding UTF8

Write-Host "DONE log=$log"
