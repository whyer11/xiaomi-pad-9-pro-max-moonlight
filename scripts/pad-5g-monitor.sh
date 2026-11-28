#!/system/bin/sh
LOG=/sdcard/wb-stream-monitor.log
PC_TS=100.81.73.56
PC_LAN=192.168.0.117
DURATION=180

echo "=== MONITOR START $(date '+%F %T') pid=$$ ===" > "$LOG"
i=0
while [ $i -lt $DURATION ]; do
  TS=$(date '+%H:%M:%S')

  # active transports
  IFACES=$(ip -4 addr 2>/dev/null | awk '/inet /{print $NF"="$2}' | tr '\n' ' ')
  HAS_WLAN=$(ip addr show wlan0 2>/dev/null | grep -c 'inet ')
  HAS_RMNET=$(ip addr show 2>/dev/null | grep -E 'rmnet|ccmni|wwan' | grep -c 'inet ')
  HAS_TS=$(ip addr show tun1 2>/dev/null | grep -c 'inet ')

  # ping PC via Tailscale
  if ping -c 1 -W 2 $PC_TS >/dev/null 2>&1; then
    PING_TS=OK
  else
    PING_TS=FAIL
  fi

  # ping LAN (expect fail on 5G)
  if ping -c 1 -W 1 $PC_LAN >/dev/null 2>&1; then
    PING_LAN=OK
  else
    PING_LAN=FAIL
  fi

  # TCP to Sunshine control ports
  if nc -z -w 2 $PC_TS 47989 >/dev/null 2>&1; then T89=OK; else T89=FAIL; fi
  if nc -z -w 2 $PC_TS 47984 >/dev/null 2>&1; then T84=OK; else T84=FAIL; fi

  # default route
  ROUTE=$(ip route get $PC_TS 2>/dev/null | head -1)

  echo "$TS wlan=$HAS_WLAN cell=$HAS_RMNET ts=$HAS_TS ping_ts=$PING_TS ping_lan=$PING_LAN tcp89=$T89 tcp84=$T84 | $ROUTE | $IFACES" >> "$LOG"

  i=$((i+1))
  sleep 1
done
echo "=== MONITOR END $(date '+%F %T') ===" >> "$LOG"
