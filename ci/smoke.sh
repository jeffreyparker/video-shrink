#!/usr/bin/env bash
# Runs the real, minified APK on an emulator: shares a video to it, converts, saves the result.
# Leaves screenshots and the converted file in smoke/. Usage: smoke.sh path/to.apk
set -euo pipefail
PKG=io.parker.videoshrink
mkdir -p smoke

shot() { adb exec-out screencap -p > "smoke/$1.png"; }

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/ui.xml 2>/dev/null || true; }

# Waits for some text to be on screen, scrolling down if it isn't, then taps it if asked to.
find_text() {
    local text=$1 tap=${2:-} xml bounds
    for i in $(seq 1 90); do
        xml=$(ui)
        bounds=$(python3 -c '
import re, sys
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if re.search(r" text=\"[^\"]*" + re.escape(sys.argv[1]), node, re.I):
        a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node).groups())
        print((a + c) // 2, (b + d) // 2)
        break' "$text" <<< "$xml")
        if [ -n "$bounds" ]; then
            [ -z "$tap" ] || adb shell input tap $bounds
            return 0
        fi
        [ $((i % 4)) -ne 0 ] || adb shell input swipe 500 1200 500 500 300
        sleep 1
    done
    shot "missing"
    echo "Never saw: $text. On screen:"
    grep -oE ' text="[^"]+"' <<< "$xml" || true
    adb logcat -b crash -d | tail -60
    return 1
}

adb install -r "$1"
adb push app/src/androidTest/assets/typical_12s.mp4 /sdcard/Movies/clip.mp4
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null
id=$(adb shell content query --uri content://media/external/video/media --projection _id --where "\"_display_name='clip.mp4'\"" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
uri=content://media/external/video/media/$id
echo "Sharing $uri"

# Opened plainly from the launcher.
adb shell am start -W -n $PKG/.MainActivity
find_text "Pick a video"
shot 1-empty
adb shell am force-stop $PKG

# Shared to from another app.
adb shell am start -W -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "$uri" --grant-read-uri-permission -d "$uri" -n $PKG/.MainActivity
find_text "0:12"
shot 2-loaded
find_text "Convert" tap
find_text "Done:"
shot 3-done
find_text "Save to gallery" tap
sleep 4
adb pull "/sdcard/Movies/Video Shrink/" smoke/saved
find_text "Share" tap
sleep 4
shot 4-share
adb shell input keyevent BACK
sleep 2
find_text "View" tap
sleep 6
shot 5-view
front=$(adb shell dumpsys activity activities | grep -m1 ResumedActivity || true)
echo "View opened: $front"
if [ -z "$front" ] || grep -q "$PKG/" <<< "$front"; then
    echo "View didn't open a player"
    exit 1
fi
if adb logcat -b crash -d | grep -q "Process: $PKG"; then
    adb logcat -b crash -d | tail -60
    exit 1
fi
ls -l smoke/saved
