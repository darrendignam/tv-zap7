#!/usr/bin/env bash
# Joins a TV7 multicast group on the TV itself, the way the app does, and reports what arrives.
# Zero datagrams means the network, not the app: the router needs an IGMP proxy (WAN upstream, LAN downstream).
# Usage: tools/probe/probe.sh <group> [port] [seconds]     e.g. tools/probe/probe.sh 233.50.230.80
# Needs: adb connected to the TV (set ANDROID_SERIAL if several devices), a JDK, and ANDROID_HOME with build-tools.
set -euo pipefail
GROUP="${1:?usage: tools/probe/probe.sh <group> [port] [seconds]}"
PORT="${2:-5000}"
DURATION="${3:-6}"
[[ "$GROUP" =~ ^(22[4-9]|23[0-9])(\.[0-9]{1,3}){3}$ ]] || { echo "ERROR: $GROUP is not an IPv4 multicast address." >&2; exit 2; }
[[ "$PORT" =~ ^[0-9]{1,5}$ && "$DURATION" =~ ^[0-9]{1,3}$ ]] || { echo "ERROR: port and seconds must be numbers." >&2; exit 2; }

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME to the Android SDK}}"
D8="$(ls -d "$SDK"/build-tools/*/d8 2>/dev/null | sort -V | tail -1)"
[ -x "$D8" ] || { echo "ERROR: no d8 under $SDK/build-tools." >&2; exit 2; }
HERE="$(cd "$(dirname "$0")" && pwd)"
DEX=/data/local/tmp/zap7-probe.dex
WORK="$(mktemp -d)"
trap 'adb shell rm -f "$DEX" >/dev/null 2>&1 || true; rm -rf "$WORK"' EXIT

javac -Xlint:-options --release 8 -d "$WORK/classes" "$HERE/MulticastProbe.java"
"$D8" --min-api 26 --output "$WORK" "$WORK/classes/MulticastProbe.class"
pushed="$(adb push "$WORK/classes.dex" "$DEX" 2>&1)" || { echo "$pushed" >&2; exit 1; }
adb shell "CLASSPATH=$DEX app_process / MulticastProbe $GROUP $PORT $DURATION" | tr -d '\r'
