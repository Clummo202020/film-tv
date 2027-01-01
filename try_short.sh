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
again; key DPAD_DOWN 3; shot 50; key DPAD_RIGHT 2; a shell input keyevent DPAD_DOWN; shot 52; sleep 2; shot 53; key DPAD_DOWN 3; shot 54; for n in 1 2 3 4; do key DPAD_RIGHT 1; done; sleep 1; shot 55; key DPAD_DOWN 3; shot 56; key DPAD_DOWN 3; shot 57; key DPAD_DOWN 2; shot 58; key DPAD_UP 2; key DPAD_UP 3; shot 59; key DPAD_UP 2; key DPAD_UP 2; key DPAD_UP 3; shot 60; key DPAD_UP 3; shot 61
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s FilmTV AndroidRuntime > shots/log.txt
kill %1
