mkdir -p shots
a() { timeout 60 adb "$@" || echo "FAILED: adb $*"; }
shot() { timeout 30 adb exec-out screencap -p > shots/$1.png; }
key() { a shell input keyevent "$1"; sleep "$2"; }
play() { a shell am force-stop filmandtv.soundtest; sleep 2; a shell am start -n filmandtv.soundtest/.MainActivity --es path "/sdcard/Movies/$1"; }
{
sleep 25
a shell settings put global verifier_verify_adb_installs 0
a shell mkdir -p /sdcard/Movies
a push films/. /sdcard/Movies/
for n in 1 2 3; do timeout 90 adb install --no-streaming -r -g soundtest.apk && break; echo "install again"; sleep 10; done
a logcat -c
a shell am start -n filmandtv.soundtest/.MainActivity; sleep 12
shot 0
play Film.A.Marked.DD5.1.mkv; sleep 6; shot 1a; sleep 14
key MEDIA_REWIND 5; shot 1b; sleep 17; shot 1c
key MEDIA_REWIND 1; key MEDIA_REWIND 1; shot 1d; sleep 20; shot 1e; key MEDIA_REWIND 2; shot 1f; key BACK 3
play Film.B.Unmarked.DD5.1.mkv; sleep 6; shot 2; key MEDIA_FAST_FORWARD 2; shot 2b; key BACK 3
play Film.C.Foreign.DD5.1.mkv; sleep 6; shot 3; key BACK 3
play Film.D.None.DD5.1.mkv; sleep 6; key MEDIA_REWIND 1; shot 4; key BACK 3
play Film.E.Described.DD5.1.mkv; sleep 6; shot 5; key BACK 3
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s SoundTest AndroidRuntime > shots/log.txt
