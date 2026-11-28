Start-Transcript -Path "$env:TEMP\wb-stream-monitor\ipv6-step2.txt" -Force
try {
  Write-Host "Disable Meta adapters"
  Get-NetAdapter | Where-Object { $_.Name -match 'Meta' } | ForEach-Object {
    Write-Host "Disabling $($_.Name)"
    Disable-NetAdapter -Name $_.Name -Confirm:$false
  }
  Start-Sleep -Seconds 3

  Write-Host "Ethernet IPv6 now:"
  Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' | Format-List IPAddress,AddressState,PrefixOrigin

  Write-Host "Try static address"
  netsh interface ipv6 add address "以太网" 240e:391:ec1:d290::1006/64
  Write-Host "netsh exit=$LASTEXITCODE"

  Write-Host "Add default route via router link-local"
  netsh interface ipv6 add route ::/0 "以太网" nexthop=fe80::1af2:2cff:fe8f:134d
  Write-Host "route exit=$LASTEXITCODE"

  Start-Sleep -Seconds 2
  Write-Host "FINAL:"
  Get-NetIPAddress -AddressFamily IPv6 -InterfaceAlias '以太网' | Format-List IPAddress,AddressState,PrefixOrigin
  netsh interface ipv6 show address interface="以太网"
} catch {
  Write-Host "ERROR: $_"
}
Stop-Transcript
