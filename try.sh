[ -f quick ] && exec bash try_short.sh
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
# folders, artwork, a recording's episode and picture, and deleting what has been watched
again; key DPAD_LEFT 2; hold DPAD_CENTER 2; for n in 1 2 3 4; do key DPAD_DOWN 1; done; shot 20; key DPAD_CENTER 4; key DPAD_CENTER 4; shot 21; key DPAD_DOWN 1; key DPAD_CENTER 4; shot 22
hold DPAD_CENTER 2; for n in 1 2 3 4 5; do key DPAD_DOWN 1; done; key DPAD_CENTER 12; shot 23; key DPAD_DOWN 1; key DPAD_CENTER 4; shot 24
key DPAD_DOWN 2; hold DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_DOWN 1; shot 25; key DPAD_CENTER 2; key DPAD_CENTER 5; shot 26; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 4; shot 27
again; key DPAD_UP 2; key DPAD_LEFT 2; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16; do key DPAD_DOWN 0; done; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; shot 28; key DPAD_CENTER 2; shot 29; key DPAD_CENTER 2; key DPAD_CENTER 2; shot 41; for n in 1 2 3; do key DPAD_DOWN 1; done; key DPAD_CENTER 2; key DPAD_CENTER 4; shot 42; sleep 4; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16; do key DPAD_DOWN 0; done; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8; do key DPAD_DOWN 0; done; sleep 1; shot 45; key DPAD_CENTER 2; shot 46; for n in 1 2 3; do key DPAD_DOWN 1; done; key DPAD_CENTER 4; shot 47; for n in 1 2 3 4 5; do key DPAD_DOWN 0; done; sleep 1; key DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 48; key DPAD_RIGHT 1; key DPAD_CENTER 4; shot 49; key BACK 2
key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16; do key DPAD_DOWN 0; done; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_CENTER 3; shot 43; key DPAD_CENTER 1; shot 44; key BACK 2
# an OpenSubtitles account, subtitles found by themselves, and some chosen from a list
again; sleep 8; key DPAD_UP 2; key DPAD_UP 2; shot 89; key DPAD_LEFT 2; key DPAD_CENTER 4; shot 86; key DPAD_CENTER 3; a shell input text salt; key ENTER 1; key BACK 1; key DPAD_DOWN 1; key DPAD_CENTER 4; shot 87; key DPAD_CENTER 9; shot 88; key BACK 3; shot 98; key DPAD_DOWN 2; key DPAD_LEFT 2; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7 8 9 10 11 12; do key DPAD_DOWN 0; done; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; key DPAD_UP 1; shot 90; key DPAD_CENTER 3; shot 91; key TAB 1; a shell input text secret1; sleep 1; shot 92; key ENTER 4; shot 93
again; key DPAD_UP 2; key DPAD_UP 2; key DPAD_UP 2; key DPAD_UP 2; key DPAD_RIGHT 2; key DPAD_CENTER 16; shot 94; hold DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_DOWN 1; shot 95; key DPAD_CENTER 4; shot 96; key DPAD_CENTER 5; shot 97; key BACK 3; a shell "ls /sdcard/Movies | grep srt"
if [ ! -f quick ]; then
# a film and an episode arrive, one goes, and one is still arriving
add "$L/New Movies/Silver.Lake.2022.1080p.WEB-DL.mkv"; add "$L/New TV/The Harbour Line S03E01 720p.mkv"; a shell "rm '$L/New Movies/Copper.Street.2021.mkv'"; a push new/short.mkv "$L/New Movies/Too.Soon.2020.mkv"; a shell "touch '$L/New Movies/Too.Soon.2020.mkv'"
hold DPAD_CENTER 2; shot 02
for n in 1 2 3 4; do key DPAD_DOWN 1; done; shot 03; key DPAD_CENTER 4; shot 04; sleep 5
key DPAD_DOWN 2; key DPAD_RIGHT 2; shot 05
hold DPAD_CENTER 2; key DPAD_DOWN 1; shot 06; key DPAD_CENTER 2; shot 07; key ENTER 3; shot 08
key DPAD_DOWN 1; key DPAD_CENTER 4; shot 09
key DPAD_DOWN 1; key DPAD_CENTER 4; shot 19
again; key DPAD_DOWN 2; key DPAD_DOWN 3; shot 18; key DPAD_CENTER 3; shot 17; key DPAD_RIGHT 3; shot 16
key DPAD_LEFT 2; hold DPAD_CENTER 2; key DPAD_DOWN 1; shot 30; key DPAD_CENTER 5; shot 31
key DPAD_RIGHT 3; shot 32; key DPAD_CENTER 2; shot 33; key DPAD_CENTER 1; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 34; key BACK 1
key DPAD_RIGHT 2; key DPAD_RIGHT 3; shot 35; key DPAD_RIGHT 2; shot 36; key DPAD_RIGHT 3; key DPAD_CENTER 4; shot 37
# concerts and channels, from a pretend YouTube
again; sleep 14; key DPAD_UP 2; key DPAD_UP 3; shot 50; key DPAD_RIGHT 2; shot 51; hold DPAD_CENTER 2; shot 52; key DPAD_CENTER 3; shot 53; key DPAD_RIGHT 2; key DPAD_CENTER 4; shot 54; key DPAD_CENTER 4; shot 55; key DPAD_CENTER 1; shot 56; key BACK 2; key BACK 3
key DPAD_UP 3; shot 57; key DPAD_RIGHT 3; shot 58; hold DPAD_CENTER 2; shot 59; key DPAD_CENTER 6; shot 60; key DPAD_DOWN 1; key DPAD_CENTER 3; shot 61; hold DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 3; shot 62; key DPAD_DOWN 2; key DPAD_DOWN 2; key DPAD_LEFT 2; shot 63; key DPAD_CENTER 2; shot 64; key BACK 1
again; shot 38; key DPAD_RIGHT 2; shot 39; key DPAD_UP 2; key DPAD_LEFT 2; key DPAD_CENTER 2; shot 40; key BACK 1
# the intro is offered, and skipped; then a film that has a scene after its credits
again; key DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_CENTER 14; shot 70; key DPAD_CENTER 3; key DPAD_CENTER 1; shot 71; key BACK 3
again; key DPAD_UP 2; key DPAD_UP 2; key DPAD_UP 2; key DPAD_UP 2; key DPAD_RIGHT 2; key DPAD_CENTER 10; key DPAD_UP 3; key DPAD_UP 4; shot 72; key DPAD_CENTER 2; shot 73; key DPAD_CENTER 2; shot 74; key DPAD_RIGHT 1; shot 75; key DPAD_LEFT 1; key DPAD_CENTER 2; shot 76; key DPAD_CENTER 1; key BACK 2; shot 77; key DPAD_RIGHT 2; shot 78; sleep 4; key DPAD_CENTER 1; key DPAD_RIGHT 1; key DPAD_RIGHT 1; key DPAD_CENTER 3; shot 79
# a recording is watched to the end and deleted, and then a film
again; key DPAD_LEFT 3; shot 80; key DPAD_CENTER 38; shot 81; key DPAD_RIGHT 1; key DPAD_CENTER 3; shot 82; a shell "ls -R '$L/New TV'"
key DPAD_DOWN 3; hold DPAD_CENTER 2; for n in 1 2 3 4 5 6; do key DPAD_DOWN 1; done; shot 83; key DPAD_CENTER 2; shot 84; key DPAD_CENTER 2; a shell "ls '$L/New Movies'"
hold DPAD_CENTER 2; for n in 1 2 3 4 5 6; do key DPAD_DOWN 1; done; key DPAD_CENTER 2; key DPAD_RIGHT 1; key DPAD_CENTER 3; shot 85; a shell "ls '$L/New Movies'"
# the drive goes away: nothing may be lost
a shell "mv $L /sdcard/Gone"; key HOME 2; a shell am force-stop filmandtv.app; a shell am start -n filmandtv.app/.HomeActivity; sleep 9; shot 10
a shell "mv /sdcard/Gone $L"; key BACK 1
fi
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s FilmTV AndroidRuntime > shots/log.txt
kill %1
