mkdir -p shots
adb shell mkdir -p /sdcard/Movies; adb push films/. /sdcard/Movies/ >/dev/null
adb install -g soundtest.apk
adb logcat -c
adb shell am start -W -n filmandtv.soundtest/.MainActivity; sleep 8
adb exec-out screencap -p > shots/0.png
for n in 1 2 3 4; do
  adb shell input keyevent DPAD_CENTER; sleep 9; adb exec-out screencap -p > shots/$n.png
  adb shell input keyevent DPAD_RIGHT; sleep 2; adb shell input keyevent DPAD_DOWN; sleep 1
  adb shell input keyevent BACK; sleep 3; adb shell input keyevent DPAD_DOWN; sleep 1
done
adb exec-out screencap -p > shots/5.png
adb logcat -d -s SoundTest AndroidRuntime | tee shots/log.txt
