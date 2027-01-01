mkdir -p shots
a() { timeout 60 adb "$@" || echo "FAILED: adb $*"; }
shot() { timeout 30 adb exec-out screencap -p > shots/$1.png; }
key() { a shell input keyevent "$1"; sleep "$2"; }
hold() { a shell input keyevent --longpress "$1"; sleep "$2"; }
add() { a push new/short.mkv "$1"; a shell "touch -d 2026-12-01T10:00:00 '$1'"; }
python3 fake_tmdb.py & 
{
sleep 25
a shell settings put global verifier_verify_adb_installs 0
L=/sdcard/Library
a shell "mkdir -p '$L/New Movies' '$L/New TV' /sdcard/Movies /sdcard/Download"
a push films/. /sdcard/Movies/; a push filmandtv-copy.json /sdcard/Download/
for f in Copper.Street.2021 Quiet.Orbit.2024 The.Last.Ferry.2019; do add "$L/New Movies/$f.mkv"; done
a shell "mkdir -p '$L/New TV/Harbour News'"; add "$L/New TV/Harbour News/Harbour News_20261201_2100.mkv"; a shell "echo x > '$L/New Movies/Quiet.Orbit.2024.en.srt'"
for n in 1 2 3; do timeout 90 adb install --no-streaming -r -g filmandtv.apk && break; echo "install again"; sleep 10; done
a logcat -c
a shell am start -n filmandtv.app/.HomeActivity; sleep 9; shot 01
again() { a shell am force-stop filmandtv.app; a shell am start -n filmandtv.app/.HomeActivity; sleep 7; }
a shell "cp /sdcard/Movies/film.mkv /sdcard/Movies/12-8.mkv; cp /sdcard/Movies/film.mkv /sdcard/Movies/24-27.mkv"
# a pretend USB drive, with a library folder on it: the backup goes there, and is found again
key DPAD_CENTER 1; a shell sm set-virtual-disk true; sleep 5; D=$(timeout 20 adb shell sm list-disks | tr -d '\r' | tail -1); a shell sm partition $D public; sleep 10; a shell sm list-volumes; a shell ls /storage; U=$(timeout 20 adb shell ls /storage | tr -d '\r' | grep -vE 'emulated|self' | head -1); echo "drive $U"
a shell "mkdir -p /storage/$U/Films"; a shell "run-as filmandtv.app ls /storage; echo as the app: \$?"; a shell 'rm -r "/sdcard/Film and TV backup"'
again; key DPAD_UP 2; key DPAD_LEFT 2; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19; do key DPAD_DOWN 0; done; sleep 1; key DPAD_UP 1; shot 20; key DPAD_CENTER 3; shot 21
key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19; do key DPAD_DOWN 0; done; sleep 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_CENTER 2; key DPAD_CENTER 3; shot 22; key DPAD_DOWN 1; key DPAD_CENTER 3; shot 23; key DPAD_DOWN 1; for n in 1 2 3; do key DPAD_DOWN 0; done; key DPAD_CENTER 2; shot 24; key DPAD_CENTER 6
key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19; do key DPAD_DOWN 0; done; sleep 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_CENTER 5; shot 25; a shell "ls -lR /storage/$U | head -20"; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19; do key DPAD_DOWN 0; done; sleep 1; key DPAD_UP 1; key DPAD_CENTER 3; shot 26; key DPAD_CENTER 2; key DPAD_RIGHT 1; key DPAD_CENTER 10; shot 27
a shell 'rm /sdcard/Download/filmandtv-copy.json'; a shell pm clear filmandtv.app; a shell pm grant filmandtv.app android.permission.READ_EXTERNAL_STORAGE; a shell pm grant filmandtv.app android.permission.WRITE_EXTERNAL_STORAGE; again; shot 28; key DPAD_CENTER 12; shot 29
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s FilmTV AndroidRuntime > shots/log.txt
kill %1
