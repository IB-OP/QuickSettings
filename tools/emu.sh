#!/bin/bash
# Drives the popups on an emulator shaped like a 720x1600 phone and keeps screenshots and logs.
mkdir -p out
P=com.ibop.quickpanel
shot() { sleep ${2:-2}; adb exec-out screencap -p > out/$1.png; }
note() { echo "$1" >> out/states.txt; }
state() { note "$1: heads_up=$(adb shell settings get global heads_up_notifications_enabled | tr -d '\r') sms_notes=$(adb shell dumpsys notification --noredact | grep -c 'NotificationRecord.*messaging')"; }
# where a piece of text is on screen; reading it briefly unbinds the panel service, hence the wait
find() {
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml out/u.xml >/dev/null 2>&1
  python3 -c '
import re,sys,html
for m in re.finditer(r"<node [^>]*>", open("out/u.xml").read()):
    n=m.group(0); t=html.unescape(re.search(r" text=\"([^\"]*)\"",n).group(1))
    if t.lower()==sys.argv[1].lower():
        a,b,c,d=map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n).groups()); print((a+c)//2,(b+d)//2); break
' "$1"
}
press() {
  for i in 1 2 3 4 5 6 7; do
    xy=$(find "$1")
    if [ -n "$xy" ]; then y=${xy#* }; if [ $y -lt 1420 ]; then sleep 4; adb shell input tap $xy; return 0; fi; fi
    adb shell input swipe 360 1200 360 700 500; sleep 1
  done
  note "NOT FOUND: $1"; return 1
}
flip() {
  find "$1" >/dev/null
  xy=$(python3 -c '
import re,sys,html
nodes=[]
for m in re.finditer(r"<node [^>]*>", open("out/u.xml").read()):
    n=m.group(0); b=list(map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n).groups()))
    nodes.append((html.unescape(re.search(r" text=\"([^\"]*)\"",n).group(1)), "Switch" in n, b))
top=next(b for t,s,b in nodes if t==sys.argv[1])[1]
b=min((b for t,s,b in nodes if s), key=lambda b: abs((b[1]+b[3])/2-top-30)); print((b[0]+b[2])//2,(b[1]+b[3])//2)
' "$1")
  note "switch for $1 at $xy"; sleep 4; adb shell input tap $xy
}
app() { adb shell am start -n $P/.MainActivity >/dev/null; sleep 4; }
adb shell wm size 720x1600; adb shell wm density 320
adb install -g app/build/outputs/apk/release/*.apk
adb shell appops set $P WRITE_SETTINGS allow
adb shell cmd notification allow_dnd $P
adb shell cmd notification allow_listener $P/$P.MediaListener
adb shell settings put secure enabled_accessibility_services $P/$P.PanelService
adb shell settings put secure accessibility_enabled 1
adb shell input keyevent 82
adb logcat -c
: > out/states.txt
app
press "Show a test popup"; shot 01-attached-test 2
adb shell input swipe 300 130 300 300 250; shot 02-attached-open 2
adb shell input swipe 300 160 300 20 150; shot 03-flicked-away 2
# without the permission the switch explains itself
press "Hide Android's own popups"; sleep 1
flip "Hide Android's own popups"; shot 04-guide 3
state "no permission"
adb shell input keyevent 4; sleep 2
# a real incoming message
adb shell input keyevent 3; sleep 3
adb emu sms send 5551234 "Are you coming tonight? We meet at seven near the park."
shot 05-sms-attached 3
state "sms arrived"
adb shell input swipe 150 130 650 140 200; shot 06-sms-swiped 3
state "sms swiped"
app
press "Floating"; sleep 2
press "Show a test popup"; shot 07-floating-test 2
sleep 6; shot 08-timed-out 1
adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
press "Hide Android's own popups"; sleep 1
flip "Hide Android's own popups"; shot 09-hidden-on 3
state "switch on"
adb shell input keyevent 3; sleep 3
adb emu sms send 5557777 "Second message, only our card should show."
shot 10-sms-floating 3
state "second sms"
adb shell input tap 300 130; shot 11-after-tap 4
adb shell input keyevent 3; sleep 2
app
press "Notification popups"; flip "Notification popups"; shot 12-popups-off 3
state "popups off"
press "Attached" || true
flip "Notification popups"; sleep 3
state "popups on again"
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 3
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 6
adb emu sms send 5558888 "Landscape message."
shot 13-landscape 3
shot 14-landscape-later 7
# the panel still opens, and lists notifications
adb shell input swipe 800 5 800 600 300; shot 15-panel-landscape 4
adb logcat -d | grep -E "QuickPanel|FATAL|ANR in" | head -80 > out/log.txt
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -150 >> out/log.txt
rm -f out/u.xml
true
