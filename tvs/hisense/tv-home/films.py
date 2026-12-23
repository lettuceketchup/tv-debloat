"""Turns video files into looping wallpapers the TV plays well: 1080p (all the app can show), at most 60 a second
and 20 seconds, no sound, colours labelled so the video and its still picture look the same."""
import contextlib, ctypes, getpass, json, os, subprocess, tempfile, threading, time, winreg
from pathlib import Path
from PIL import Image, ImageChops

BIN = Path("C:/Program Files/Jellyfin/Server")
ENGINE = Path("D:/Games/Installed/steamapps/common/wallpaper_engine/wallpaper64.exe")
FPS = 60
MAX, FADE = 20, 1.5  # seconds; longer videos are cut, and their end fades into their start


def probe(src):
    o = json.loads(subprocess.run([BIN / "ffprobe.exe", "-v", "error", "-select_streams", "v:0", "-of", "json", "-show_entries",
        "stream=width,height,avg_frame_rate,color_space:format=duration", str(src)], capture_output=True, check=True).stdout)
    s = o["streams"][0]; a, b = map(int, s["avg_frame_rate"].split("/"))
    return s["width"], s["height"], a / b, float(o["format"]["duration"]), s.get("color_space", "unknown")


def _ffmpeg(args, seconds=1, step=lambda part: None, timeout=600):
    """Runs ffmpeg and reports how much of its `seconds` of output is done."""
    p = subprocess.Popen([BIN / "ffmpeg.exe", "-v", "error", "-y", "-nostats", "-progress", "pipe:1", *args], stdout=subprocess.PIPE, text=True)
    stop = threading.Timer(timeout, p.kill); stop.start()
    try:
        for line in p.stdout:
            k, _, v = line.strip().partition("=")
            if k == "out_time_us" and v.isdigit(): step(min(1, int(v) / 1e6 / seconds))
        if p.wait(): raise subprocess.CalledProcessError(p.returncode, "ffmpeg")
    finally: stop.cancel()


def picture(src, out, at=0, matrix="bt709"):
    """Writes out.jpg, one picture of a video or image file."""
    _ffmpeg(["-ss", str(at), "-i", str(src), "-frames:v", "1", "-vf", f"scale=1920:1080:force_original_aspect_ratio=increase:flags=lanczos:in_color_matrix={matrix}:out_color_matrix=bt601:out_range=pc,crop=1920:1080", "-q:v", "2", str(out.with_suffix(".jpg"))])


def still(src, out):
    """Writes out.jpg, from the same moment of a video as the still picture of its moving version."""
    *_, length, space = probe(src)
    picture(src, out, min(FADE, length / 2), "bt601" if "170" in space or "470" in space else "bt709")


def convert(src, out, start=0, seconds=None, blend=None, rate=None, step=lambda text, part: None):
    """Writes out.mp4 and out.jpg, its first frame. blend: fade the end into the start (default: only if it is cut)."""
    w, h, fps, length, space = probe(src)
    rate = min(FPS, rate or fps)
    seconds = min(seconds or MAX, length - start)
    blend = seconds < length - .1 if blend is None else blend
    matrix = "bt601" if "170" in space or "470" in space else "bt709"  # unlabelled HD is bt709
    chain = f"scale=1920:1080:force_original_aspect_ratio=increase:flags=lanczos:in_color_matrix={matrix}:out_color_matrix=bt709:out_range=tv,crop=1920:1080,fps={rate:.3f},format=yuv420p,setsar=1"
    if blend:  # [FADE..end], where the last FADE seconds turn into [0..FADE], so the last frame leads into the first
        end = seconds - FADE  # only those go through xfade: it works in 4:4:4, which is slow and which the TV can't decode
        graph = (f"[0:v]{chain},settb=1/90000,split=3[a][b][c];[a]trim={FADE}:{end:.3f},setpts=PTS-STARTPTS[m];[b]trim={end:.3f}:{seconds:.3f},setpts=PTS-STARTPTS[x];[c]trim=0:{FADE},setpts=PTS-STARTPTS[y];"
            f"[x][y]xfade=fade:duration={FADE}:offset=0,format=yuv420p,settb=1/90000[z];[m][z]concat=n=2[v]")
    else: graph = f"[0:v]{chain}[v]"
    tmp = out.with_suffix(".part.mp4")
    _ffmpeg(["-ss", str(start), "-t", str(seconds), "-i", str(src), "-filter_complex", graph, "-map", "[v]", "-an", "-pix_fmt", "yuv420p",
        "-c:v", "h264_nvenc", "-preset", "p7", "-tune", "hq", "-rc", "vbr", "-cq", "23", "-b:v", "0", "-maxrate", "12M", "-bufsize", "24M", "-spatial-aq", "1", "-bf", "2",
        "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709", "-color_range", "tv", "-movflags", "+faststart", str(tmp)], seconds, lambda p: step("Converting", p))
    tmp.replace(out.with_suffix(".mp4"))
    picture(out.with_suffix(".mp4"), out)


def _quit():
    """Closes Wallpaper Engine the way it closes itself. If it is killed, it opens with a crash warning the next time."""
    u = ctypes.WinDLL("user32"); u.FindWindowW.restype = ctypes.c_void_p
    w = u.FindWindowW("WPEEventWindow", None)
    if w: u.PostMessageW(ctypes.c_void_p(w), 0x10, 0, 0)  # WM_CLOSE
    for _ in range(40):
        if ENGINE.name not in subprocess.run(["tasklist", "/fi", f"imagename eq {ENGINE.name}", "/nh"], capture_output=True, text=True).stdout: return
        time.sleep(.2)
    subprocess.run(["taskkill", "/f", "/im", ENGINE.name], capture_output=True); time.sleep(1)


def _restart(change):
    """Stops Wallpaper Engine, changes its settings (it would overwrite them while running) and starts it again."""
    conf = ENGINE.with_name("config.json")
    _quit()
    c = json.loads(conf.read_text("utf-8-sig")); change(c[getpass.getuser()]["general"]["user"])
    new = conf.with_suffix(".tvhome"); new.write_text(json.dumps(c, indent="\t", ensure_ascii=False), "utf-8"); os.replace(new, conf)
    subprocess.Popen([ENGINE, "-silent"], cwd=ENGINE.parent, creationflags=8, stdin=-3, stdout=-3, stderr=-3); time.sleep(5)


KEEP = Path(__file__).with_name("engine-settings.json")  # the user's own settings, while ours are in use
GPU = r"Software\Microsoft\DirectX\UserGpuPreferences", str(ENGINE).replace("/", "\\")


def _gpu(new):
    """Sets which graphics chip Windows gives Wallpaper Engine (None: Windows decides). Returns what it was."""
    with winreg.CreateKeyEx(winreg.HKEY_CURRENT_USER, GPU[0], 0, winreg.KEY_ALL_ACCESS) as k:
        try: old = winreg.QueryValueEx(k, GPU[1])[0]
        except FileNotFoundError: old = None
        if new is not None: winreg.SetValueEx(k, GPU[1], 0, winreg.REG_SZ, new)
        elif old is not None: winreg.DeleteValue(k, GPU[1])
    return old


def restore():
    """Puts the user's Wallpaper Engine settings back, if they are not. Also run when the page starts, in case of a crash."""
    if not KEEP.exists(): return False
    old = json.loads(KEEP.read_text())
    _gpu(old.pop("gpu", None)); _restart(lambda u: u.update(old)); KEEP.unlink()
    return True


@contextlib.contextmanager
def recording():
    """Around record(): Wallpaper Engine draws at 60 on the fast graphics chip and doesn't pause, and the screen stays on
    (Windows draws about 4 pictures a second while it is off)."""
    new = {"fps": 60, "playbackmaximized": "run", "playbackfullscreen": "run", "playbackfocus": "run"}
    def on(u):
        if not KEEP.exists(): KEEP.write_text(json.dumps({**{k: u.get(k) for k in new}, "gpu": _gpu(None)}))
        _gpu("GpuPreference=2;"); u.update(new)
    ctypes.windll.kernel32.SetThreadExecutionState(0x80000003)
    ctypes.windll.user32.mouse_event(1, 1, 0, 0, 0); ctypes.windll.user32.mouse_event(1, -1, 0, 0, 0)  # wakes the screen
    try: _restart(on); yield
    finally:
        restore(); ctypes.windll.kernel32.SetThreadExecutionState(0x80000000)


def _moves(raw):
    """Whether anything in the recording changes: ten pictures of it, two seconds apart."""
    n = 960 * 540
    d = subprocess.run([BIN / "ffmpeg.exe", "-v", "error", "-ss", "2", "-i", str(raw), "-vf", "fps=1/2,scale=960:540,format=gray", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    first, *rest = [Image.frombytes("L", (960, 540), d[i:i + n]) for i in range(0, len(d) - n + 1, n)]
    return any(ImageChops.difference(first, p).getextrema()[1] > 12 for p in rest)


def record(project, out, step=lambda text, part: None, still=False):
    """Plays a scene or web wallpaper in a Wallpaper Engine window, records it and makes a loop of it: out.mp4 and out.jpg.
    still, or if nothing in it moves: only out.jpg. Use it inside recording()."""
    name = f"TV Home recording {threading.get_ident()}"
    step("Opening", 0)
    with tempfile.TemporaryDirectory() as tmp:
        raw = Path(tmp) / ("raw.png" if still else "raw.mp4")
        grab = ["-f", "lavfi", "-i", f"gfxcapture=window_title={name}:capture_cursor=0:max_framerate=144,hwdownload,format=bgra"]
        try:  # -x: far past the right edge of the screens, where it still draws at full speed
            subprocess.run([ENGINE, "-control", "openWallpaper", "-file", str(project), "-playInWindow", name, "-width", "1920", "-height", "1080", "-x", "20000", "-y", "0", "-borderless"], timeout=20)
            time.sleep(6)  # loading
            if still: _ffmpeg([*grab, "-frames:v", "1", str(raw)], timeout=20)
            else: _ffmpeg([*grab, "-t", str(MAX + 3), "-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p,crop=trunc(iw/2)*2:trunc(ih/2)*2", "-c:v", "h264_nvenc", "-preset", "p3", "-qp", "14", "-colorspace", "bt709", str(raw)],
                MAX + 3, lambda p: step("Recording", .15 + p * .6), MAX + 25)
        finally: subprocess.run([ENGINE, "-control", "closeWallpaper", "-location", name], timeout=20)
        if still: return picture(raw, out)
        if not _moves(raw): return picture(raw, out, 2)
        fps = probe(raw)[2]
        if fps < 52: raise ValueError(f"Wallpaper Engine only drew {fps:.0f} pictures a second, so it would look jerky")
        convert(raw, out, start=2, blend=True, rate=FPS, step=lambda text, p: step(text, .75 + p * .25))  # the first second can hang
