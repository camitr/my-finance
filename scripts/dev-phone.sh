#!/usr/bin/env bash
# Live development on a phone over Wi-Fi (Android 11+, Wireless debugging).
#   scripts/dev-phone.sh pair   once: pair this computer with the phone
#   scripts/dev-phone.sh        rebuild, install and open the app on every change
#   scripts/dev-phone.sh watch IP:port   same, if the phone is not found by itself
#                               (address from the main Wireless debugging screen)
#   scripts/dev-phone.sh enable   do this in the background from now on, also after a restart
#   scripts/dev-phone.sh disable  stop doing it
#   scripts/dev-phone.sh log      show what the background updater did
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

SDK=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null)}
ADB=${ADB:-$SDK/platform-tools/adb}
if [[ -z ${JAVA_HOME:-} && -d $HOME/dev/jdk17 ]]; then export JAVA_HOME=$HOME/dev/jdk17; fi
APP=io.github.camitr.myfinance
PHONE=${2:-}   # optional IP:port of the phone
APK=app/build/outputs/apk/debug/app-debug.apk
LAST=${XDG_STATE_HOME:-$HOME/.local/state}/my-finance/phone   # IP address the phone last had
UNIT=my-finance-phone.service
UNIT_FILE=${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/$UNIT

[[ -x $ADB ]] || { echo "adb not found at $ADB; set ANDROID_HOME" >&2; exit 1; }
say() { printf '\n[phone %(%H:%M:%S)T] %s\n' -1 "$*"; }

pair() {
  echo "On the phone: Developer options > Wireless debugging > Pair device with pairing code"
  echo "Keep that dialog open. Its port differs from the one on the main screen."
  read -rp "IP address & port shown in the pairing dialog: " addr
  # Accept "IP port" as well as "IP:port".
  if [[ $addr =~ ^[[:space:]]*([0-9.]+)[[:space:]:]+([0-9]+)[[:space:]]*$ ]]; then
    addr=${BASH_REMATCH[1]}:${BASH_REMATCH[2]}
  else
    echo "Expected an address like 192.168.1.6:38451" >&2; return 1
  fi
  read -rp "Wi-Fi pairing code: " code
  code=${code//[[:space:]]/}
  "$ADB" pair "$addr" "$code" && return
  echo "Pairing failed. Use the port and code from the open pairing dialog, not the main screen." >&2
  return 1
}

# Prints the serial of the first ready wireless device.
# The connection port changes, so rediscover it through mDNS when needed.
wireless_device() {
  "$ADB" devices | awk -F'\t' '$2 == "device" && $1 ~ /_adb-tls-connect|:[0-9]+$/ { print $1; exit }'
}
# Prints the open ports of one address, where wireless debugging can be. Needs about 10 seconds.
open_ports() {
  python3 -I - "$1" <<'PY'
import asyncio, sys
async def main(host):
    gate, found = asyncio.Semaphore(150), []
    async def check(port):
        async with gate:
            for _ in range(2):
                try:
                    _, w = await asyncio.wait_for(asyncio.open_connection(host, port), 1.5)
                    w.close(); found.append(port); return
                except asyncio.TimeoutError: pass
                except OSError: return
    await asyncio.gather(*(check(p) for p in range(30000, 61000)))
    print(*found, sep="\n")
asyncio.run(main(sys.argv[1]))
PY
}

find_phone() {
  local serial addr ip port
  serial=$(wireless_device)
  if [[ -z $serial ]]; then
    while read -r addr; do
      timeout 5 "$ADB" connect "$addr" >/dev/null 2>&1
    done < <([[ -z $PHONE ]] || echo "$PHONE"
             "$ADB" mdns services 2>/dev/null | awk '/_adb-tls-connect/ { print $NF }')
    serial=$(wireless_device)
  fi
  # Some networks block mDNS, so look for the port at the address the phone had before.
  ip=${PHONE%%:*}; [[ -n $ip || ! -r $LAST ]] || ip=$(<"$LAST")
  if [[ -z $serial && $ip =~ ^[0-9.]+$ ]] && ping -c1 -W2 "$ip" >/dev/null 2>&1; then
    while read -r port; do
      [[ -n $port ]] || continue
      timeout 8 "$ADB" connect "$ip:$port" >/dev/null 2>&1
      serial=$(wireless_device)
      [[ -z $serial ]] || break
      "$ADB" disconnect "$ip:$port" >/dev/null 2>&1   # something else uses this port
    done < <(open_ports "$ip")
  fi
  if [[ $serial =~ ^([0-9.]+):[0-9]+$ ]]; then
    mkdir -p "$(dirname "$LAST")" && echo "${BASH_REMATCH[1]}" > "$LAST"
  fi
  printf '%s' "$serial"
}

# True if the phone already has exactly this APK.
has_apk() {
  local path
  path=$(timeout 15 "$ADB" -s "$1" shell pm path "$APP" 2>/dev/null </dev/null | sed -n 's/^package://p' | tr -d '\r' | head -1)
  [[ -n $path && $(timeout 30 "$ADB" -s "$1" shell sha256sum "$path" 2>/dev/null </dev/null | cut -d' ' -f1) == "$2" ]]
}

enable() {
  mkdir -p "$(dirname "$UNIT_FILE")"
  cat > "$UNIT_FILE" <<EOF
[Unit]
Description=Installs My Finance on the phone when its code changes

[Service]
ExecStart="$PWD/scripts/dev-phone.sh" watch
Restart=always
RestartSec=30
Nice=10

[Install]
WantedBy=default.target
EOF
  systemctl --user daemon-reload && systemctl --user enable "$UNIT" && systemctl --user restart "$UNIT" &&
    echo "On. Each change is installed when the phone is on the same Wi-Fi with Wireless debugging on."
}

disable() {
  systemctl --user disable --now "$UNIT"
  rm -f "$UNIT_FILE"
  systemctl --user daemon-reload
}

watch() {
  # Gradle stops watching when stdin closes, so give it one that stays open.
  ./gradlew --continuous --console=plain assembleDebug < <(exec tail --pid=$$ -f /dev/null) &
  local gradle=$! serial hash previous="" installed="" waiting=""
  trap 'kill "$gradle" 2>/dev/null' EXIT
  trap 'exit 0' INT TERM

  while kill -0 "$gradle" 2>/dev/null; do
    sleep 2
    hash=$(sha256sum "$APK" 2>/dev/null | cut -d' ' -f1)
    # Require two equal readings, so a half-written APK is never installed.
    if [[ -z $hash || $hash != "$previous" ]]; then previous=$hash; continue; fi
    [[ $hash == "$installed" ]] && continue

    serial=$(find_phone)
    if [[ -z $serial ]]; then
      [[ -n $waiting ]] || say "Waiting for the phone: same Wi-Fi, Wireless debugging on, paired once."
      waiting=1
      sleep 30   # looking for the phone again and again would only use its battery
      continue
    fi
    waiting=""
    if has_apk "$serial" "$hash"; then installed=$hash; say "The phone is up to date. Watching for changes."; continue; fi
    say "Installing on $serial"
    if timeout 180 "$ADB" -s "$serial" install -r "$APK"; then
      installed=$hash
      # In the background, do not open the app over what the phone is being used for.
      [[ ! -t 1 ]] || "$ADB" -s "$serial" shell am start -n "$APP/.MainActivity" >/dev/null
      say "Updated. Watching for changes (Ctrl+C to stop)."
    elif [[ $(wireless_device) == "$serial" ]]; then
      installed=$hash   # The phone rejected this APK; wait for the next build.
      say "Install failed (see the message above)."
    fi
  done
  say "Gradle stopped."
  return 1
}

case ${1:-watch} in
  pair)  pair ;;
  watch) watch ;;
  enable|disable) "$1" ;;
  log)   journalctl --user -u "$UNIT" --since "7 days ago" --no-pager -o cat | grep '^\[phone\|FAILED\|^e:' | tail -20 ;;
  *)     echo "Usage: $0 [pair | watch [IP:port] | enable | disable | log]" >&2; exit 2 ;;
esac
