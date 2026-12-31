mkdir -p shots
a() { timeout 60 adb "$@" || echo "FAILED: adb $*"; }
shot() { timeout 30 adb exec-out screencap -p > shots/$1.png; }
key() { a shell input keyevent "$1"; sleep "$2"; }
hold() { a shell input keyevent --longpress "$1"; sleep "$2"; }
{
sleep 25
a shell settings put global verifier_verify_adb_installs 0
for n in 1 2 3; do timeout 90 adb install --no-streaming -r -g filmandtv.apk && break; echo "install again"; sleep 10; done
a logcat -c
a shell am start -n filmandtv.app/.HomeActivity; sleep 6; shot 00
a shell mkdir -p /sdcard/Movies /sdcard/Download; a push films/. /sdcard/Movies/; a push filmandtv-copy.json /sdcard/Download/
key HOME 3; a shell am start -n filmandtv.app/.HomeActivity; sleep 8; shot 01
key DPAD_RIGHT 3; shot 02
key DPAD_DOWN 3; shot 03
key DPAD_DOWN 3; shot 04
key DPAD_CENTER 5; shot 05
key DPAD_RIGHT 3; shot 06
key BACK 2; key DPAD_UP 1; key DPAD_UP 2; key BACK 2; hold DPAD_CENTER 2; shot 07; key BACK 1
key DPAD_CENTER 2; shot 08; key DPAD_CENTER 8; shot 09
key DPAD_CENTER 1; shot 10; key DPAD_CENTER 1
a shell input keyevent DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT; sleep 1; shot 11; sleep 5
hold DPAD_CENTER 2; shot 12; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 3; shot 13
key DPAD_UP 3; key DPAD_UP 4; shot 14
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s FilmTV AndroidRuntime > shots/log.txt
