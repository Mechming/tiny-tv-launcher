#!/usr/bin/env bash
# Installs the launcher on a TV over the network and sets it as the home screen.
# Usage: ./install.sh <tv-ip>[:port] [apk]
# It never disables another launcher; it only prints the command for that.
set -euo pipefail

pkg=io.github.mechming.tinytv
home=$pkg/.HomeActivity
die() { printf 'Error: %s\n' "$*" >&2; exit 1; }

if [ $# -lt 1 ] || [ $# -gt 2 ] || [[ $1 == -* ]]; then
  echo "Usage: $0 <tv-ip>[:port] [apk]" >&2
  echo "Example: $0 192.0.2.10" >&2
  exit 2
fi
tv=$1
[[ $tv == *:* ]] || tv=$tv:5555
apk=${2:-$(cd "$(dirname "$0")" && pwd)/tiny-tv-launcher.apk}

command -v adb >/dev/null || die "adb not found. Install the Android platform tools first."
[ -f "$apk" ] || die "APK not found: $apk. Build it with ./build.sh or pass its path as the second argument."

echo "Connecting to $tv (confirm the debugging prompt on the TV if it appears)"
adb connect "$tv" || true
state=
for _ in {1..30}; do
  state=$(adb -s "$tv" get-state 2>/dev/null || true)
  [ "$state" = device ] && break
  sleep 1
done
[ "$state" = device ] || die "no connection to $tv. Check the address, that network debugging is enabled on the TV, and that you accepted the prompt."

# Remember the current home screen, to print how to go back to it.
old=$(adb -s "$tv" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tr -d '\r' | tail -n 1 || true)
[[ $old =~ ^[A-Za-z0-9_.]+/[A-Za-z0-9_.\$]+$ && $old != android/* && $old != "$pkg"/* ]] || old=

echo "Installing $apk"
adb -s "$tv" install -r "$apk" || die "installation failed. If it says INSTALL_FAILED_UPDATE_INCOMPATIBLE, the installed copy was signed with another key: run 'adb -s $tv uninstall $pkg' and try again (this resets the tile order)."

echo "Setting it as the home screen"
out=$(adb -s "$tv" shell cmd package set-home-activity "$home" 2>&1 || true)
[[ $out == *Success* ]] || die "the app is installed, but the TV refused to set it as home: ${out:-no output}. Press HOME on the remote and choose it there if the TV asks."

echo
echo "Done. Press HOME on the remote."
if [ -n "$old" ]; then
  cat <<EOF

To go back to the previous launcher:
  adb -s $tv shell cmd package set-home-activity '$old'

Optional, not done by this script: if the previous launcher keeps coming back, you can disable it:
  adb -s $tv shell pm disable-user --user 0 ${old%%/*}
Enable it again before you uninstall this launcher, or the TV has no home screen:
  adb -s $tv shell pm enable ${old%%/*}
EOF
fi
