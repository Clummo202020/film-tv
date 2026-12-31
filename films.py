"""Short films for the trial: forced subtitles that say so, forced ones that don't, a foreign film, and one with none."""
import subprocess
def clock(s): return "00:%02d:%02d,000" % (s // 60, s % 60)
def srt(name, starts, text):
    open(name, "w").write("".join("%d\n%s --> %s\n%s %d\n\n" % (n + 1, clock(s), clock(s + 2), text, n + 1) for n, s in enumerate(starts)))
srt("full.srt", range(1, 118, 3), "FULL LINE"); srt("part.srt", (5, 90), "FOREIGN PART")
subprocess.check_call("ffmpeg -v error -y -f lavfi -i testsrc2=s=1280x720:r=24000/1001 -f lavfi -i sine=f=440:r=48000 -t 120 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a ac3 base.mkv".split())
def make(name, *more, sound="eng"): subprocess.check_call(["mkvmerge", "-q", "-o", "films/%s.mkv" % name, "--language", "1:" + sound, "base.mkv", *more])
make("Film.A.Marked.DD5.1", "--language", "0:eng", "full.srt", "--language", "0:eng", "--forced-display-flag", "0:yes", "part.srt")
make("Film.B.Unmarked.DD5.1", "--language", "0:eng", "part.srt", "--language", "0:eng", "full.srt", "--language", "0:fre", "full.srt")
make("Film.C.Foreign.DD5.1", "--language", "0:eng", "full.srt", sound="fre")
make("Film.D.None.DD5.1")
# the described track comes first, and says so only by its flag; the commentary only by its name
subprocess.call("mkvmerge -o films/Film.E.Described.DD5.1.mkv --visual-impaired-flag 1:yes --default-track-flag 1:yes --language 1:eng base.mkv -D --language 1:eng --track-name 1:Commentary --default-track-flag 1:no base.mkv -D --language 1:eng --default-track-flag 1:no base.mkv".split())
import os; assert os.path.getsize("films/Film.E.Described.DD5.1.mkv") > 1e6
