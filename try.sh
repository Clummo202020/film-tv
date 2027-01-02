mkdir -p shots hls
a() { timeout 60 adb "$@" || echo "FAILED: adb $*"; }
shot() { timeout 30 adb exec-out screencap -p > shots/$1.png; }
key() { a shell input keyevent "$1"; sleep "$2"; }
hold() { a shell input keyevent --longpress "$1"; sleep "$2"; }
ffmpeg -v error -y -f lavfi -i testsrc2=s=1920x1080:r=50 -f lavfi -i sine=440 -t 240 -map 0 -map 1 -map 1 -metadata:s:a:0 language=spa -metadata:s:a:1 language=eng -c:v libx264 -preset ultrafast -b:v 4M -g 50 -pix_fmt yuv420p -c:a mp2 one.ts
ffmpeg -v error -y -f lavfi -i smptehdbars=s=1280x720:r=50 -f lavfi -i sine=300 -t 20 -c:v libx264 -preset veryfast -g 50 -pix_fmt yuv420p -c:a ac3 two.ts
ffmpeg -v error -y -i one.ts -t 60 -map 0:v -map 0:a:1 -c:v libx264 -preset ultrafast -b:v 2M -g 50 -c:a copy three.ts
ffmpeg -v error -re -stream_loop -1 -i two.ts -c copy -f hls -hls_time 2 -hls_list_size 5 -hls_flags delete_segments hls/live.m3u8 &
python3 fake_tv.py > shots/served.txt 2>&1 &
{
sleep 25
a shell settings put global verifier_verify_adb_installs 0
a shell settings put system time_12_24 12; a shell setprop persist.sys.timezone Europe/London
for n in 1 2 3; do timeout 90 adb install --no-streaming -r -g livetv.apk && break; echo "install again"; sleep 10; done
a logcat -c
a shell am start -n filmandtv.live/.MainActivity; sleep 6; shot 01
a shell input text 10.0.2.2:8000; key ENTER 1; a shell input text andy; key ENTER 1; a shell input text wrong; sleep 1; shot 02; key ENTER 1; key DPAD_CENTER 8; shot 03
key DPAD_UP 1; key DPAD_CENTER 2; for n in 1 2 3 4 5; do key DEL 0; done; a shell input text pass1; sleep 1; key ENTER 1; key DPAD_CENTER 8; shot 04; sleep 50; shot 05
if [ ! -f quick ]; then
key DPAD_DOWN 1; key DPAD_RIGHT 1; shot 06; key DPAD_RIGHT 1; key DPAD_RIGHT 1; key DPAD_RIGHT 2; shot 07; key DPAD_CENTER 5; shot 08; key BACK 2; shot 09
key DPAD_UP 1; key DPAD_UP 1; key DPAD_CENTER 4; shot 47; sleep 24; shot 48; key DPAD_DOWN 1; key DPAD_CENTER 6; shot 49; key BACK 2; key DPAD_LEFT 1; key DPAD_CENTER 1; key DPAD_DOWN 1; for n in 1 2 3 4; do key DPAD_DOWN 0; done; sleep 1; shot 10; key DPAD_CENTER 5; shot 11; sleep 4; shot 12
key DPAD_UP 1; shot 13; sleep 3; key DPAD_LEFT 2; shot 14; key DPAD_LEFT 2; shot 15; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 16; key DPAD_DOWN 1; key DPAD_CENTER 14; shot 17; key DPAD_UP 5; shot 18
hold DPAD_CENTER 2; shot 38; key DPAD_CENTER 2; shot 39; key DPAD_CENTER 3; hold DPAD_CENTER 2; for n in 1 2 3 4; do key DPAD_DOWN 0; done; key DPAD_CENTER 4; shot 40; key DPAD_CENTER 3; shot 32; key DPAD_CENTER 4; key BACK 3; shot 19; hold DPAD_CENTER 2; shot 20; key DPAD_CENTER 2; shot 21; key DPAD_LEFT 2; shot 22; for n in 1 2 3 4 5; do key DPAD_DOWN 0; done; sleep 1; key DPAD_CENTER 3; shot 23
key DPAD_LEFT 1; shot 24; key DPAD_CENTER 1; key DPAD_UP 1; shot 25; key DPAD_DOWN 1; shot 26; for n in 1 2 3 4 5; do key DPAD_DOWN 0; done; sleep 1; shot 33; key DPAD_CENTER 50; key DPAD_CENTER 3; shot 34; hold DPAD_CENTER 2; shot 35; key DPAD_CENTER 2; shot 36; sleep 5; key DPAD_CENTER 3; shot 37; key BACK 3; key DPAD_DOWN 2; key DPAD_CENTER 75; key DPAD_CENTER 3; shot 41; key BACK 3; key DPAD_UP 0; for n in 1 2 3 4 5 6; do key DPAD_UP 0; done; sleep 4; hold DPAD_CENTER 3; shot 42; key DPAD_DOWN 1; key DPAD_CENTER 3; shot 43; for n in 1 2 3 4 5; do key DPAD_DOWN 0; done; sleep 1; shot 44; key DPAD_CENTER 6; shot 45; key BACK 2; key DPAD_LEFT 1; for n in 1 2 3 4 5 6 7 8 9 10 11 12; do key DPAD_UP 0; done; key BACK 1; a shell am force-stop filmandtv.live; a shell am start -n filmandtv.live/.MainActivity; sleep 6; key DPAD_LEFT 1; shot 46; for n in 1 2 3; do key DPAD_UP 1; done; sleep 2; shot 51; key BACK 2; shot 50; key DPAD_LEFT 1; key DPAD_DOWN 3; key DPAD_CENTER 2; shot 52
key MENU 2; shot 27; key DPAD_CENTER 2; shot 28; key BACK 1; key BACK 2; a shell am force-stop filmandtv.live; a shell am start -n filmandtv.live/.MainActivity; sleep 8; shot 30
fi
# a second and a third supplier, and which of them are the same underneath
another() { key MENU 2; key DPAD_DOWN 1; for n in $(seq 1 $1); do key DPAD_DOWN 1; done; key DPAD_CENTER 2; a shell input text 10.0.2.2:8000; key ENTER 1; a shell input text $2; key ENTER 1; a shell input text pass1; sleep 1; key ENTER 1; key DPAD_CENTER 10; }
another 1 bob; another 2 cat; shot 61; key MENU 2; shot 62; if [ ! -f quick ]; then for n in 1 2 3 4; do key DPAD_DOWN 1; done; key DPAD_CENTER 20; shot 63; sleep 140; shot 64; key BACK 6; else key BACK 1; fi
key MENU 2; for n in 1 2 3 4 5; do key DPAD_DOWN 1; done; shot 66; key DPAD_CENTER 3; key DPAD_LEFT 2; shot 67
# recording: what is on, with the button on the remote, and from the guide every time it is on
key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_CENTER 8; shot 70; key MEDIA_RECORD 9; shot 71
hold DPAD_CENTER 2; shot 72; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_DOWN 1; shot 73; key DPAD_CENTER 2; shot 74; key DPAD_CENTER 5; shot 75
key DPAD_CENTER 3; key DPAD_RIGHT 1; shot 76; sleep 20; key MENU 2; key DPAD_CENTER 2; shot 77; key DPAD_CENTER 2; shot 78; key DPAD_CENTER 5; shot 79; key DPAD_RIGHT 4; shot 80; sleep 30; shot 81; key BACK 4
key DPAD_RIGHT 1; key DPAD_RIGHT 1; key DPAD_CENTER 4; shot 82; key MENU 2; key DPAD_CENTER 2; shot 83; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 84; key BACK 1
# one whose stream keeps stopping, and one that has none
key BACK 3; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_DOWN 1; key DPAD_DOWN 2; key MEDIA_RECORD 2; key DPAD_DOWN 2; key MEDIA_RECORD 3; shot 85; key DPAD_UP 1; key DPAD_UP 1; sleep 190; shot 86
# more at once than there are suppliers
key DPAD_UP 0; key DPAD_UP 0; key DPAD_UP 5; key MEDIA_RECORD 6; shot 97; key DPAD_DOWN 0; key DPAD_DOWN 0; key DPAD_DOWN 3; key MEDIA_RECORD 2; key DPAD_CENTER 4; shot 98; key DPAD_CENTER 2; key DPAD_UP 0; key DPAD_UP 0; key DPAD_UP 4; key MEDIA_RECORD 8; shot 99; key DPAD_DOWN 0; key DPAD_DOWN 0; key DPAD_DOWN 3
# from standby
key MENU 2; key DPAD_CENTER 2; for n in 1 2 3 4 5 6 7; do key DPAD_DOWN 0; done; sleep 1; shot 87; key DPAD_CENTER 3; shot 88; key SLEEP 2; a shell dumpsys deviceidle force-idle; a shell dumpsys power | grep -E "mWakefulness=|deviceidle|mLightDeviceIdle"; sleep 330; a shell dumpsys power | grep -E "mWakefulness="; key WAKEUP 4; a shell dumpsys deviceidle unforce; shot 89; key BACK 1; key MENU 2; key DPAD_CENTER 2; shot 90; key BACK 1; shot 92; key MENU 2; key DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 91; key DPAD_CENTER 3; shot 93; sleep 4; key DPAD_RIGHT 0; key DPAD_RIGHT 0; key DPAD_RIGHT 2; shot 94; key DPAD_CENTER 1; shot 95; key DPAD_CENTER 4; key BACK 3; key MENU 2; key DPAD_CENTER 2; key DPAD_DOWN 1; key DPAD_CENTER 2; shot 96; key BACK 1
a shell "ls -l '/sdcard/Movies/Live TV'"; mkdir -p made; a pull "/sdcard/Movies/Live TV" made/; for f in made/*/*.ts; do echo "$f $(ffprobe -v error -show_entries format=duration -of csv=p=0 "$f")"; done; a shell dumpsys alarm | grep -A3 "filmandtv.live" | head -12
a shell dumpsys meminfo filmandtv.live | grep -E "TOTAL|Java Heap"
} 2>&1 | tee shots/steps.txt
timeout 30 adb logcat -d -s LiveTV AndroidRuntime > shots/log.txt
kill %1 %2
