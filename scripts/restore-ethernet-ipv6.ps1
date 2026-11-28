$ErrorActionPreference = 'Continue'
$log = Join-Path $env:TEMP 'wb-stream-monitor\restore-ipv6.log'
New-Item -ItemType Directory -Force -Path (Split-Path $log) | Out-Null
function Log($m) {
  $line = "$(Get-Date -Format 'HH:mm:ss') $m"
  Add-Content -Path $log -Value $line
  Write-Output $line
}

Log "START elevated restore ethernet IPv6"

Log "BEFORE:"
Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' |
  ForEach-Object { Log ("  " + $_.IPAddress + " " + $_.AddressState + " " + $_.PrefixOrigin) }

# Enable RA / DHCPv6 on ethernet
Log "set interface flags"
netsh interface ipv6 set interface "以太网" routerdiscovery=enabled
netsh interface ipv6 set interface "以太网" managedaddress=enabled
netsh interface ipv6 set interface "以太网" otherstate=enabled

# Disable Clash-like default route hijack is separate; first renew adapter
Log "disable adapter"
Disable-NetAdapter -Name '以太网' -Confirm:$false
Start-Sleep -Seconds 3
Log "enable adapter"
Enable-NetAdapter -Name '以太网' -Confirm:$false
Start-Sleep -Seconds 10

Log "AFTER adapter bounce:"
Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' |
  ForEach-Object { Log ("  " + $_.IPAddress + " " + $_.AddressState + " " + $_.PrefixOrigin) }

# Force router solicitation / DHCPv6
Log "ipconfig renew6"
ipconfig /renew6 | Out-String | ForEach-Object { Log $_ }
Start-Sleep -Seconds 5

Log "FINAL:"
Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' |
  ForEach-Object { Log ("  " + $_.IPAddress + " " + $_.AddressState + " " + $_.PrefixOrigin) }

netsh interface ipv6 show address interface="以太网" | Out-String | ForEach-Object { Log $_ }

# Try to confirm global is back
$global = Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' |
  Where-Object { $_.IPAddress -like '240e:*' -or $_.IPAddress -like 'fd00:*' }
if ($global) {
  Log "SUCCESS global/ULA present"
} else {
  Log "WARN still no global/ULA"
}

Log "DONE"
