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
# the history of another add-on, found in a backup of Kodi's folders
B="/sdcard/Kodi backup/.kodi/userdata/addon_data/plugin.video.x/databases"; a shell "mkdir -p '$B' '/sdcard/Other'"; a push new/watched.db "$B/watched.db"; a shell "echo x > /sdcard/Other/watched.db"
S() { key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24; do key DPAD_UP 0; done; sleep 1; for n in $(seq 1 $1); do key DPAD_DOWN 1; done; }
again; key DPAD_CENTER 2; key DPAD_UP 2; key DPAD_LEFT 2; S 8; shot 20; key DPAD_CENTER 3; shot 21
for n in 1 2 3 4 5 6 7; do key DPAD_DOWN 0; done; key DPAD_CENTER 8; shot 22; key DPAD_RIGHT 1; key DPAD_RIGHT 1; key DPAD_CENTER 2; shot 23; sleep 30; shot 24
key DPAD_CENTER 2; shot 25; key DPAD_CENTER 2; shot 26; key DPAD_CENTER 2; shot 27; key BACK 2
again; sleep 4; shot 28; key DPAD_CENTER 2; key DPAD_UP 2; key DPAD_LEFT 2; S 8; key DPAD_CENTER 3; shot 29; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 30
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s FilmTV AndroidRuntime > shots/log.txt
kill %1
