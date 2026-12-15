#!/usr/bin/env bash
# Run with the nodes screen open. Navigate, search and scroll during the sample.
# ANDROID_SERIAL selects the device when several devices are connected.
set -euo pipefail
package=${1:-com.flowzx.android}
seconds=${2:-30}
[[ $package == com.flowzx.android || $package == com.flowzx.android.debug ]] || exit 2
[[ $seconds =~ ^[1-9][0-9]*$ ]] || exit 2
command -v adb >/dev/null || { echo 'Android platform-tools (adb) required' >&2; exit 1; }
adb get-state >/dev/null
pid=$(adb shell pidof -s "$package" | tr -d '\r')
[[ -n $pid ]] || { echo 'Open FlowZX first' >&2; exit 1; }
adb shell getprop ro.product.cpu.abi
adb shell dumpsys meminfo "$package" | grep -E 'TOTAL PSS|TOTAL RSS|Java Heap|Native Heap'
adb shell dumpsys gfxinfo "$package" reset >/dev/null
echo "Exercise node search, scrolling and background/resume for $seconds seconds."
sleep "$seconds"
[[ $(adb shell pidof -s "$package" | tr -d '\r') == "$pid" ]] || { echo 'Process changed; repeat measurement' >&2; exit 1; }
adb shell dumpsys gfxinfo "$package" | grep -E 'Total frames|Janky frames|percentile'
adb shell dumpsys meminfo "$package" | grep -E 'TOTAL PSS|TOTAL RSS|Java Heap|Native Heap'
