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
film 04-airplane 612 723
echo "airplane after $(adb shell settings get global airplane_mode_on)" >> out/states.txt
shot 05-after-airplane
for n in 2 3 4; do
  adb shell input tap 612 723; sleep 9
  echo "airplane after press $n: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
done
shot 06-after-again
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
film 13-landscape-airplane 640 384
sleep 6
echo "airplane after landscape press: $(adb shell settings get global airplane_mode_on)" >> out/states.txt
shot 14-landscape-after
adb shell cmd uimode night yes; shot 12-landscape-dark 5
adb logcat -d | grep -E "QuickPanel|FATAL|ANR in" | head -100 > out/log.txt
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -150 >> out/log.txt
for v in out/*.mp4; do ffmpeg -v error -i $v -vf "fps=6,scale=180:-1,tile=8x5" -frames:v 1 ${v%.mp4}-frames.png || true; done
# control: the system's own panel pressed by hand, without the app's help
state() { adb shell settings get global airplane_mode_on; }
adb shell settings put system user_rotation 0; adb shell input keyevent 3; sleep 3
for n in 1 2; do
  adb shell cmd statusbar expand-settings; sleep 4
  adb exec-out screencap -p > out/control$n.png
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml out/ui$n.xml >/dev/null
  xy=$(python3 -I -c "
import re,sys
s=open('out/ui$n.xml').read()
for m in re.finditer(r'<node [^>]*>', s):
    t=m.group(0)
    if 'irplane' in t:
        a=[int(x) for x in re.findall(r'\d+', re.search(r'bounds=\"([^\"]*)', t).group(1))]
        print((a[0]+a[2])//2, (a[1]+a[3])//2); break
")
  before=$(state)
  [ -n "$xy" ] && adb shell input tap $xy
  sleep 5
  echo "by hand, tile at $xy: $before -> $(state)" >> out/states.txt
  adb shell cmd statusbar collapse; sleep 2
done
true
