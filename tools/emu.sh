#!/bin/bash
# Drives the app on an emulator shaped like a 720x1600 phone and keeps screenshots and logs.
mkdir -p out
P=com.ibop.quickpanel
shot() { sleep ${2:-2}; adb exec-out screencap -p > out/$1.png; }
film() { adb shell screenrecord --time-limit 6 /sdcard/$1.mp4 & sleep 1.5; adb shell input tap $2 $3; wait; adb pull /sdcard/$1.mp4 out/$1.mp4 >/dev/null; }
adb shell wm size 720x1600; adb shell wm density 320
adb install -g app/build/outputs/apk/release/*.apk
adb shell appops set $P WRITE_SETTINGS allow
adb shell cmd notification allow_dnd $P
adb shell cmd notification allow_listener $P/$P.MediaListener
adb shell settings put secure enabled_accessibility_services $P/$P.PanelService
adb shell settings put secure accessibility_enabled 1
adb shell input keyevent 82
adb logcat -c
adb shell "cmd notification post -S bigtext -t 'Ali' a 'Are you coming tonight? We meet at seven near the park.'"
adb shell "cmd notification post -t 'Download finished' b 'update.zip'"
adb shell am start -n $P/.MainActivity; shot 01-app 6
adb shell input keyevent 3; sleep 3
adb shell input swipe 360 5 360 900 300; shot 02-panel 3
adb shell input tap 652 353; shot 03-volumes
adb shell input tap 652 353; sleep 2
echo "airplane before $(adb shell settings get global airplane_mode_on)" > out/states.txt
mark() { adb shell log -t QuickPanel "TEST $1"; }
mark "press 1"; film 04-airplane 612 723
sleep 10
echo "after press 1: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
shot 05-after-1 1
for n in 2 3 4 5 6; do
  mark "press $n"; adb shell input tap 612 723; sleep 14
  echo "after press $n: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
  shot 06-after-$n 1
done
# the home screen stays upright, so turn an app that rotates
adb shell input keyevent 3; sleep 2
echo "location before $(adb shell settings get secure location_mode)" >> out/states.txt
adb shell input swipe 360 5 360 900 300; sleep 3
film 07-location 612 854
echo "location after $(adb shell settings get secure location_mode)" >> out/states.txt
shot 07-after-location
adb shell input keyevent 4; adb shell input keyevent 3
adb shell am start -a android.settings.SETTINGS; sleep 3
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 6
shot 08-app-landscape 1
adb shell input swipe 800 5 800 600 300; shot 09-landscape 4
adb shell input swipe 300 500 300 200 400; shot 10-landscape-left
adb shell input swipe 1100 500 1100 200 400; shot 11-landscape-right
focus() { echo "$1: $(adb shell dumpsys window | grep -m1 mCurrentFocus)" >> out/states.txt; }
focus "behind before"
film 13-landscape-airplane 640 384
sleep 6
echo "airplane after landscape press: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
shot 14-landscape-after
focus "behind after turning on"
adb shell input tap 640 384; sleep 10
echo "airplane after second landscape press: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
shot 15-landscape-off
focus "behind after turning off"
adb shell cmd uimode night yes; shot 12-landscape-dark 5
adb logcat -d | grep -E "QuickPanel|FATAL|ANR in" | head -100 > out/log.txt
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -150 >> out/log.txt
for v in out/*.mp4; do ffmpeg -v error -i $v -vf "fps=6,scale=180:-1,tile=8x5" -frames:v 1 ${v%.mp4}-frames.png || true; done
true
