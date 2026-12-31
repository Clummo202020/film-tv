mkdir -p shots
a() { timeout 60 adb "$@" || echo "FAILED: adb $*"; }
shot() { timeout 30 adb exec-out screencap -p > shots/$1.png; }
key() { a shell input keyevent "$1"; sleep "$2"; }
{
sleep 25
a shell settings put global verifier_verify_adb_installs 0
a shell settings put global package_verifier_enable 0
a shell mkdir -p /sdcard/Movies
a push films/. /sdcard/Movies/
for n in 1 2 3; do timeout 90 adb install --no-streaming -r -g soundtest.apk && break; echo "install again"; sleep 10; done
a logcat -c
a shell am start -n filmandtv.soundtest/.MainActivity; sleep 12
shot 0
for n in 1 2 3 4; do
  key DPAD_CENTER 10; shot $n
  key DPAD_RIGHT 2; key DPAD_CENTER 1; key DPAD_DOWN 1; shot ${n}b
  key BACK 3; key DPAD_DOWN 1
done
shot 5; key DPAD_CENTER 3; shot 6
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s SoundTest AndroidRuntime ActivityTaskManager > shots/log.txt
