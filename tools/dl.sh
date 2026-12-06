#!/bin/bash
# Serve fixtures: python3 -m http.server 8001 -d tools/fixtures
# then pass URLs like http://10.0.2.2:8001/master_sep.m3u8
# usage: dl.sh NAME URL [extra am args...]  -> waits for a saved file or failure, pulls + probes it
SP=$(dirname "$0"); name=$1; url=$2; shift 2
before=$(adb shell 'ls /sdcard/Movies/Hudl-dl /sdcard/Download/Hudl-dl 2>/dev/null' | sort)
adb shell am start -a android.intent.action.VIEW -d "$url" "$@" -n dev.caleb.hudlgrab/.MainActivity >/dev/null
t0=$(date +%s)
for i in $(seq 1 180); do
  sleep 1
  after=$(adb shell 'ls /sdcard/Movies/Hudl-dl /sdcard/Download/Hudl-dl 2>/dev/null' | sort)
  new=$(comm -13 <(echo "$before") <(echo "$after") | grep -v '^/' | grep -v '^$' | grep -v '^\.pending' | head -1)
  if [ -n "$new" ]; then
    sleep 2
    remote=$(adb shell "ls -d /sdcard/Movies/Hudl-dl/'$new' /sdcard/Download/Hudl-dl/'$new' 2>/dev/null" | head -1 | tr -d '\r')
    mkdir -p $SP/out; adb pull "$remote" "$SP/out/$name.${new##*.}" >/dev/null
    echo "OK $name in $(( $(date +%s)-t0 ))s -> $remote"
    ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,channels:format=duration,format_name:format_tags=title,artist,comment -of compact "$SP/out/$name.${new##*.}"
    exit 0
  fi
  if adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml | grep -qE 'Download failed|Link expired'; then
    echo "FAILED $name:"; adb shell cat /sdcard/ui.xml | grep -oE 'resource-id="android:id/message"' >/dev/null; adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]{20,}"' | head -2
    exit 1
  fi
done
echo "TIMEOUT $name"; exit 2
