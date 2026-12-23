"""Wallpaper manager for TV Home. Runs on this PC only.

python manage.py                 open the page (pick from Wallpaper Engine, order, hide, settings, send)
python manage.py push [address]  send files/ to the TV (or emulator-5554) without the page
python manage.py pull [address]  bring in changes made on the TV
python manage.py test            check how changes made on the TV and here are combined
python manage.py check           try every scene in the catalog and report which give a picture
"""
import contextlib, io, json, os, re, secrets, shutil, struct, subprocess, sys, threading, time, webbrowser
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import unquote
from PIL import Image
import films

HERE = Path(__file__).parent
FILES, PICS, CONFIG = HERE / "files", HERE / "files/wallpapers", HERE / "files/config.json"
ADDRESS = HERE / "tv-address.txt"  # git-ignored
READY = HERE / "converted"  # <Wallpaper Engine id>.mp4 (not for stills), .jpg and .json: converted, but not on the TV; git-ignored
RUNS = HERE / "runs.json"  # what the last conversions and imports did, newest first, git-ignored
SENT = HERE / "sent.json"  # the settings the TV last had, git-ignored
CHOICES = HERE / "choices.json"  # {Wallpaper Engine id: "want" (moving), "still" or "skip"}, git-ignored
STEAM = Path("D:/Games/Installed/steamapps")
CATALOG = STEAM / "workshop/content/431960"
ON_TV = "/sdcard/Android/media/io.github.lettuceketchup.tvhome"
TOKEN = secrets.token_hex(16)  # so other web pages can't post to this server
lock = threading.Lock()


# ---- Wallpaper Engine files

def lz4(src, size):
    """LZ4 block decompression (Wallpaper Engine packs raw textures with it)."""
    out, i, n = bytearray(), 0, len(src)
    while i < n:
        tok = src[i]; i += 1
        lit = tok >> 4
        if lit == 15:
            while True:
                b = src[i]; i += 1; lit += b
                if b != 255: break
        out += src[i:i + lit]; i += lit
        if i >= n: break
        off = src[i] | src[i + 1] << 8; i += 2
        run = tok & 15
        if run == 15:
            while True:
                b = src[i]; i += 1; run += b
                if b != 255: break
        run += 4
        at = len(out) - off
        if off >= run: out += out[at:at + run]
        else: out += (out[at:] * (run // off + 1))[:run]
    if len(out) != size: raise ValueError("bad LZ4 data")
    return bytes(out)


def textures(path):
    """(name, bytes) of every texture in a scene.pkg, biggest picture first."""
    d = path.read_bytes(); p = 0
    def text():
        nonlocal p
        n = struct.unpack_from("<I", d, p)[0]; p += 4 + n
        return d[p - n:p].decode("utf-8", "replace")
    text()
    count = struct.unpack_from("<I", d, p)[0]; p += 4
    found = []
    for _ in range(count):
        name = text(); off, size = struct.unpack_from("<II", d, p); p += 8
        if name.endswith(".tex"): found.append((name, off, size))
    res = []
    for name, off, size in found:
        t = d[p + off:p + off + size]
        if t[:8] == b"TEXV0005" and "mask" not in name.lower():
            w, h = struct.unpack_from("<2i", t, 34)
            if w >= 1000 and w > h: res.append((w * h, name, t))
    return [(n, t) for _, n, t in sorted(res, key=lambda r: -r[0])]


def picture(t):
    fmt, _, tw, th, w, h = struct.unpack_from("<6i", t, 18)
    for sig in (b"\xff\xd8\xff", b"\x89PNG\r\n\x1a\n"):  # stored as a normal image file
        i = t.find(sig, 46, 400)
        if i > 0:
            im = Image.open(io.BytesIO(t[i:])); im.load()
            return im.crop((0, 0, min(w, im.width), min(h, im.height))).convert("RGB")
    version = int(t[50:54]); p = 55 + 4  # after "TEXB000x\0" and the image count
    if version >= 3: p += 4
    if version >= 4: raise ValueError("unsupported texture")
    p += 4  # mip count
    mw, mh = struct.unpack_from("<2i", t, p); p += 8
    if version >= 2: packed, raw, size = struct.unpack_from("<3i", t, p); p += 12
    else: packed, raw, size = 0, 0, struct.unpack_from("<i", t, p)[0]; p += 0 if version >= 2 else 4
    data = t[p:p + size]
    if packed: data = lz4(data, raw)
    if fmt == 0: im = Image.frombytes("RGBA", (mw, mh), data)
    elif fmt in (4, 6, 7): im = Image.frombytes("RGBA", (mw, mh), data, "bcn", {7: 1, 6: 2, 4: 3}[fmt])
    else: raise ValueError(f"unsupported texture format {fmt}")
    return im.crop((0, 0, w, h)).convert("RGB")


def scene_picture(folder):
    err = "no large picture inside"
    for name, t in textures(folder / "scene.pkg")[:4]:
        try: return picture(t)
        except Exception as e: err = str(e)
    raise ValueError(err)


def project(wid):
    if not re.fullmatch(r"\d+", wid): raise ValueError("bad id")
    d = CATALOG / wid
    return d, json.loads((d / "project.json").read_text("utf-8-sig"))


def catalog():
    lists = {}
    try:
        we = json.loads((STEAM / "common/wallpaper_engine/config.json").read_text("utf-8-sig"))
        for user in we.values():
            if not isinstance(user, dict): continue
            for pl in user.get("general", {}).get("playlists", []):
                for item in pl.get("items", []):
                    m = re.search(r"431960/(\d+)/", str(item).replace("\\", "/"))
                    if m: lists.setdefault(m[1], []).append(pl.get("name", "?"))
    except (OSError, ValueError): pass
    res = []
    for d in CATALOG.iterdir():
        try: _, p = project(d.name)
        except (OSError, ValueError): continue
        kind = str(p.get("type")).lower()
        if kind in ("scene", "video", "web"):
            size = (d / p["file"]).stat().st_size if kind == "video" and (d / p["file"]).exists() else 0
            res.append({"size": size, "id": d.name, "title": p.get("title", d.name), "kind": kind, "lists": lists.get(d.name, []), "t": d.stat().st_mtime})
    return sorted(res, key=lambda r: -r["t"])


# ---- Our pictures and config

def save_picture(im, title):
    im = im.convert("RGB")
    k = max(1920 / im.width, 1080 / im.height)
    if k < 1: im = im.resize((round(im.width * k), round(im.height * k)), Image.LANCZOS)
    name = free_name(title) + ".jpg"
    im.save(PICS / name, quality=92)
    return name


def free_name(title):
    base = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")[:40] or "picture"
    PICS.mkdir(exist_ok=True)
    name, n = base, 2
    while (PICS / (name + ".jpg")).exists(): name, n = f"{base}-{n}", n + 1
    return name


def choices(): return json.loads(CHOICES.read_text("utf-8")) if CHOICES.exists() else {}


def choose(ids, what):
    c = choices()
    for id in ids:
        c.pop(id, None)
        if what in ("want", "still", "skip"): c[id] = what
        info = READY / (id + ".json")
        if what == "still" and info.exists():  # its picture is there already
            info.write_text(json.dumps({**json.loads(info.read_text("utf-8")), "still": True}), "utf-8"); (READY / (id + ".mp4")).unlink(missing_ok=True)
        if what == "move":  # a converted still that should move: convert it again
            c[id] = "want"
            for x in (".json", ".jpg"): (READY / (id + x)).unlink(missing_ok=True)
    CHOICES.write_text(json.dumps(c, indent=1), "utf-8")


# A wallpaper is on the TV (in the config, with its files in PICS), converted (its files in READY), or neither.
# "want" or "still" on a converted one means it goes along with the next import. The files are in one place only, so nothing is converted twice.

def ready():
    return {f.stem: {**json.loads(f.read_text("utf-8")), "size": sum(f.with_suffix(x).stat().st_size for x in (".mp4", ".jpg") if f.with_suffix(x).exists())} for f in READY.glob("*.json")} if READY.exists() else {}


def shelve(p):
    """Moves a picture taken off the TV list back to the converted ones."""
    try: title = project(p["id"])[1].get("title")
    except (OSError, ValueError): title = None
    READY.mkdir(exist_ok=True)
    if p.get("video"): shutil.move(PICS / p["video"], READY / (p["id"] + ".mp4"))
    shutil.move(PICS / p["file"], READY / (p["id"] + ".jpg"))
    (READY / (p["id"] + ".json")).write_text(json.dumps({"title": p.get("title") or title or p["file"][:-4], **({} if p.get("video") else {"still": True})}), "utf-8")


job = {"kind": "", "running": False, "text": "", "errors": [], "stop": False, "started": 0, "ended": 0, "items": []}


def item(title, img=""):
    """A line in the progress pane."""
    i = {"title": title, "img": img, "state": "wait", "text": "Waiting", "part": 0}; job["items"].append(i); return i


def runs(): return json.loads(RUNS.read_text("utf-8")) if RUNS.exists() else []


def start(kind, work, *a):
    if job["running"]: raise ValueError("still busy: " + job["text"])
    job.update(kind=kind, running=True, text="Starting", errors=[], stop=False, started=time.time(), ended=0, items=[])
    def run():
        try: job["text"] = work(*a)
        except Exception as e: job["text"] = "Stopped"; job["errors"].append(str(e) or type(e).__name__)
        finally:
            for i in job["items"]:
                if i["state"] in ("wait", "run"): i.update(state="skip" if i["state"] == "wait" else "fail", text="Stopped" if job["stop"] else "Not done")
            job["ended"] = time.time()
            try: RUNS.write_text(json.dumps([{k: v for k, v in job.items() if k not in ("running", "stop")}, *runs()][:20], ensure_ascii=False), "utf-8")
            finally: job["running"] = False
    threading.Thread(target=run, daemon=True).start()


def convert_wanted():
    """Converts every wanted wallpaper that isn't converted yet. What fails stays wanted. Doesn't touch the TV."""
    want, done = choices(), ready().keys() | {p.get("id") for p in read_config()["wallpaper"]["pictures"] if p.get("video")}
    todo = [c for c in catalog() if want.get(c["id"]) in ("want", "still") and c["id"] not in done]
    for c in todo: c["still"] = want[c["id"]] == "still"; c["job"] = item(c["title"], "/preview/" + c["id"])
    READY.mkdir(exist_ok=True); good = []
    def one(c, again=None):
        it = c["job"]; step = lambda text, part: it.update(state="run", text=text, part=part)
        if job["stop"]: return
        if choices().get(c["id"]) not in ("want", "still"): return it.update(state="skip", text="Not wanted any more")
        try:
            d, p = project(c["id"]); out = READY / c["id"]
            if c["kind"] != "video": films.record(d / "project.json", out, step, c["still"])
            elif c["still"]: films.still(d / p["file"], out)
            else: films.convert(d / p["file"], out, step=step)
            moving = out.with_suffix(".mp4").exists() and not c["still"]
            out.with_suffix(".json").write_text(json.dumps({"title": c["title"], **({} if moving else {"still": True})}), "utf-8")  # last: its files are complete
            size = out.with_suffix(".mp4" if moving else ".jpg").stat().st_size
            good.append(c); it.update(state="done", part=1, text=f"{size / 1e6:.0f} MB, moving" if moving else "Still picture" if c["still"] else "Nothing in it moves, so it is a still picture")
        except Exception as e:
            if again is not None: again.append(c); return it.update(state="wait", text="Will be tried again on its own", part=0)
            if isinstance(e, subprocess.CalledProcessError): e = f"the video converter failed ({e.returncode})"
            job["errors"].append(f'{c["title"]}: {e}'); it.update(state="fail", text=str(e) or type(e).__name__)
    live, videos = [c for c in todo if c["kind"] != "video"], [c for c in todo if c["kind"] == "video"]
    moving, stills = [c for c in live if not c["still"]], [c for c in live if c["still"]]
    with ThreadPoolExecutor(4) as ex:
        def groups(cs, n, *a):
            for i in range(0, len(cs), n): list(ex.map(lambda c: one(c, *a), cs[i:i + n]))
        if live:
            job["text"] = "Restarting Wallpaper Engine for recording"; again = []
            # Two record, then both convert, then the next two. Measured on heavy scenes: the RTX 3060 draws about 115 pictures a
            # second in all (4 at once: 28 each), and converting beside a recording, on it or on the processor, took it to 36-50.
            with films.recording():
                job["text"] = "Converting"
                groups(moving, 2, again); groups(stills, 4, again)
                for c in again: one(c)  # too heavy to share
                job["text"] = "Putting Wallpaper Engine's settings back"
        job["text"] = "Converting"; groups(videos, 2)
    return f"{len(good)} converted" + (", stopped before the rest" if job["stop"] else "")


def import_ready(address):
    """Adds the converted wallpapers that are wanted to the TV list and sends it. A still that is there already keeps its place."""
    with lock:
        want, have = choices(), ready(); ids = [i for i in have if want.get(i) in ("want", "still")]
        job["text"] = "Looking at the TV"
        room, need = free(device(address, 15)), sum(have[i]["size"] for i in ids)  # nothing has changed here if this fails
        if need > room - 400e6: raise ValueError(f"not enough room on the TV: {need / 1e6:.0f} MB to send, {room / 1e6:.0f} MB free, and 400 MB should stay free")
        pull(address, 60); conf = read_config(); pics = conf["wallpaper"]["pictures"]
        for i in ids:
            p = next((x for x in pics if x.get("id") == i), None)
            if not p: p = {"file": free_name(have[i]["title"]) + ".jpg", "title": have[i]["title"], "id": i}; pics.append(p)
            shutil.copyfile(READY / (i + ".jpg"), PICS / p["file"])
            if not have[i].get("still"): p["video"] = p["file"][:-4] + ".mp4"; shutil.copyfile(READY / (i + ".mp4"), PICS / p["video"])
        write_config(conf); choose(ids, "")
        for i in ids:
            for x in (".json", ".mp4", ".jpg"): (READY / (i + x)).unlink(missing_ok=True)
        job["text"] = f"Sending {need / 1e6:.0f} MB to the TV"
        try: push(address)
        except Exception as e: raise RuntimeError(f"{e}. The wallpapers are in the list under On the TV; press Send changes to the TV there to try again")
        ADDRESS.write_text(address)
        return f"{len(ids)} imported to the TV"


def send_changes(address):
    with lock:
        job["text"] = "Looking at the TV"
        push(address); ADDRESS.write_text(address)
        return "Sent to the TV"


def read_config(): return json.loads(CONFIG.read_text("utf-8"))


def save_settings(w, saver, status):
    names = [x[k] for x in w["pictures"] for k in ("file", "video") if x.get(k)]
    have = {f.name for f in PICS.iterdir()}
    if not set(names) <= have: raise ValueError("unknown picture")
    c = read_config(); old = c["wallpaper"]["pictures"]
    c["wallpaper"], c["screensaver"], c["status"] = w, saver, status
    write_config(c)
    for p in old:
        if p["file"] not in names and p.get("id"): shelve(p); have -= {p["file"], p.get("video")}
    for f in have - set(names): (PICS / f).unlink()  # these are copies; Wallpaper Engine's files are never touched


def merge(base, pc, tv):
    """The PC's settings plus what was changed on the TV since base, which both had. Changed on both: the PC's wins."""
    def fields(b, p, t, skip=()):
        out = dict(p)
        for k in (b.keys() | t.keys()) - set(skip):
            if t.get(k) != b.get(k) and p.get(k) == b.get(k):
                if k in t: out[k] = t[k]
                else: out.pop(k, None)
        return out
    out = dict(pc)
    for part in ("wallpaper", "screensaver"):
        out[part] = fields(base.get(part, {}), pc.get(part, {}), tv.get(part, {}), ("pictures",))
    b, p, t = ({x["file"]: x for x in c.get("wallpaper", {}).get("pictures", [])} for c in (base, pc, tv))
    both = p.keys() & t.keys() & b.keys()  # pictures are only added and removed here
    in_tv, in_pc, in_base = ([f for f in d if f in both] for d in (t, p, b))
    order = iter(in_tv if in_tv != in_base and in_pc == in_base else in_pc)
    names = [next(order) if f in both else f for f in p]
    out["wallpaper"]["pictures"] = [fields(b[f], p[f], t[f]) if f in both else p[f] for f in names]
    return out


def write_config(c):
    tmp = CONFIG.with_suffix(".tmp")
    tmp.write_text(json.dumps(c, indent=2, ensure_ascii=False) + "\n", "utf-8"); tmp.replace(CONFIG)


def device(address, wait=900):
    if not re.fullmatch(r"[\w.:-]+", address) or address[0] == "-": raise ValueError("bad address")
    def run(*a, timeout):
        r = subprocess.run(["adb", *a], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout)
        if r.returncode or "failed" in r.stdout or "cannot" in r.stdout: raise RuntimeError((r.stderr or r.stdout).strip()[-300:])
        return r.stdout
    if ":" in address: run("connect", address, timeout=min(wait, 15))
    return lambda *a: run("-s", address, *a, timeout=wait)


def free(adb): return int(adb("shell", "df -k /data | tail -1").split()[3]) * 1024


def pull(address, wait=6):
    """Brings changes made in the app into files/config.json. sent.json on the TV is what both sides last agreed on."""
    adb = device(address, wait)
    def get(name):
        text = adb("shell", f"[ -f {ON_TV}/{name} ] && cat {ON_TV}/{name}; true")
        return text, json.loads(text) if text.strip() else None
    (base, b), (now, t) = get("sent.json"), get("config.json")
    if t: SENT.write_text(json.dumps(t), "utf-8")
    if not b or not t or b == t: return False
    old = read_config(); new = merge(b, old, t)
    write_config(new)
    adb("shell", f"cp {ON_TV}/config.json {ON_TV}/sent.json")
    return new != old


def push(address):
    read_config()  # stop on a typo before it reaches the TV
    pull(address, 60)
    adb = device(address)
    # Videos are big: send only what changed, and drop what was removed here
    old = {}
    for line in adb("shell", f"mkdir -p {ON_TV}/wallpapers; cd {ON_TV}/wallpapers && for f in *; do [ -f \"$f\" ] && stat -c '%s %n' \"$f\"; done; true").splitlines():
        size, _, name = line.strip().partition(" ")
        old[name] = size
    new = {f.name: f for f in PICS.iterdir()}
    owner = {p[k]: p for p in read_config()["wallpaper"]["pictures"] for k in ("file", "video") if p.get(k)}
    todo = {}  # picture -> its files that the TV doesn't have
    for name, f in new.items():
        if old.get(name) != str(f.stat().st_size): todo.setdefault(owner.get(name, {}).get("file", name), []).append(f)
    lines = {k: item(owner.get(k, {}).get("title") or k[:-4].replace("-", " "), "/pic/" + k) for k in todo}
    gone = [n for n in old.keys() - new.keys() if re.fullmatch(r"[\w.-]+", n)]
    last = item("Order and settings")
    if gone: last["title"] += f", and {len({n[:-4] for n in gone})} removed"
    for name in gone: adb("shell", "rm", "-f", f"{ON_TV}/wallpapers/{name}")
    for k, fs in todo.items():
        size, sent = sum(f.stat().st_size for f in fs), 0
        for f in fs:
            to, done = f"{ON_TV}/wallpapers/{f.name}", threading.Event()
            def watch():  # adb only shows its progress in a terminal, so ask the TV how much has arrived
                while not done.wait(.7):
                    try: part = (sent + int(adb("shell", f"stat -c %s {to}"))) / size
                    except Exception: continue
                    if not done.is_set(): lines[k].update(part=min(part, 1))
            lines[k].update(state="run", text=f"Sending {size / 1e6:.1f} MB")
            t = threading.Thread(target=watch); t.start()
            try: adb("push", str(f), to)
            finally: done.set(); t.join()
            sent += f.stat().st_size
        lines[k].update(state="done", text="On the TV", part=1)
    last.update(state="run", text="Sending")
    for f in FILES.iterdir():
        if f.is_file() and f != CONFIG: adb("push", str(f), f"{ON_TV}/{f.name}")
    adb("push", str(CONFIG), f"{ON_TV}/config.json")  # last, once everything it names is there
    adb("shell", f"cp {ON_TV}/config.json {ON_TV}/sent.json")
    SENT.write_text(CONFIG.read_text("utf-8"), "utf-8")
    last.update(state="done", text="On the TV", part=1); job["free"] = free(adb)


# ---- The page

def state():
    c = read_config()
    return {"wallpaper": c["wallpaper"], "status": c.get("status", "side"), "screensaver": c.get("screensaver", {"minutes": 5, "background": "black"}), "address": ADDRESS.read_text().strip() if ADDRESS.exists() else "", "choices": choices(), "job": job, "runs": runs(),
        "ready": ready(), "size": sum(f.stat().st_size for f in PICS.iterdir()), "sent": json.loads(SENT.read_text("utf-8")) == c if SENT.exists() else None}


asked = time.monotonic()  # when a page last asked for something


def open_page(url):
    """In a window of its own, like an app, if Chrome or Edge is there."""
    for exe in (r"%ProgramFiles%\Google\Chrome\Application\chrome.exe", r"%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe"):
        exe = os.path.expandvars(exe)
        if os.path.exists(exe): subprocess.Popen([exe, "--app=" + url]); return
    webbrowser.open(url)


def stop_when_unused(srv):
    while job["running"] or time.monotonic() - asked < 600: time.sleep(20)
    srv.shutdown()


class Page(BaseHTTPRequestHandler):
    def log_message(self, *a): pass

    def send(self, body, kind="application/json", code=200, extra=()):
        if not isinstance(body, bytes): body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers(); self.wfile.write(body)

    def file(self, f):
        kind = {".jpg": "image/jpeg", ".png": "image/png", ".gif": "image/gif", ".mp4": "video/mp4", ".webm": "video/webm"}.get(f.suffix.lower(), "application/octet-stream")
        size = f.stat().st_size
        m = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if not m: return self.send(f.read_bytes(), kind, extra=[("Accept-Ranges", "bytes")])
        a = int(m[1]); b = min(int(m[2] or size - 1), size - 1, a + 4_000_000)
        with f.open("rb") as h: h.seek(a); data = h.read(b - a + 1)
        self.send(data, kind, 206, [("Content-Range", f"bytes {a}-{b}/{size}"), ("Accept-Ranges", "bytes")])

    def handle_safely(self, work):
        global asked; asked = time.monotonic()
        if self.headers.get("Host", "").split(":")[0] not in ("127.0.0.1", "localhost"): return self.send({"error": "host"}, code=403)
        try: work()
        except ConnectionError: pass
        except Exception as e: self.send({"error": str(e) or type(e).__name__}, code=400)

    def do_GET(self): self.handle_safely(self.get)
    def do_POST(self): self.handle_safely(self.post)

    def get(self):
        _, what, *rest = unquote(self.path.split("?")[0]).split("/")
        arg = rest[0] if rest else ""
        if what == "": return self.send((HERE / "manage.html").read_text("utf-8").replace("%TOKEN%", TOKEN).encode(), "text/html; charset=utf-8")
        if what == "state": return self.send(state())
        if what == "icon": return self.send((HERE / "icon.ico").read_bytes(), "image/x-icon")
        if what == "job": return self.send(job)
        if what == "catalog": return self.send(catalog())
        if what == "ready" and (READY / arg).parent == READY: return self.file(READY / arg)
        if what == "pic" and (PICS / arg).parent == PICS: return self.file(PICS / arg)
        if what in ("preview", "video"):
            d, p = project(arg)
            f = (d / p["preview" if what == "preview" else "file"]).resolve()
            if d.resolve() in f.parents: return self.file(f)
        self.send({"error": "not found"}, code=404)

    def post(self):
        if self.headers.get("X-Token") != TOKEN: return self.send({"error": "This page is from before a restart. Press F5 to reload it."}, code=403)
        body = self.rfile.read(int(self.headers["Content-Length"]))
        what = self.path.strip("/")
        if job["running"] and job["kind"] != "convert": raise ValueError("the TV is being updated, please wait")
        with lock:
            if what == "picture": return self.send({"file": save_picture(Image.open(io.BytesIO(body)), unquote(self.headers["X-Title"]))})
            q = json.loads(body)
            if what == "stop": job["stop"] = True; return self.send({})
            if what == "choose":
                if not all(re.fullmatch(r"\d+", i) for i in q["ids"]): raise ValueError("bad id")
                choose(q["ids"], q["as"]); return self.send({})
            if what == "convert": start(what, convert_wanted); return self.send({})
            if what == "import": start(what, import_ready, q["address"]); return self.send({})
            if what == "save": save_settings(q["wallpaper"], q["screensaver"], q["status"]); return self.send({})
            if what == "push": start(what, send_changes, q["address"]); return self.send({})
            if what == "pull": return self.send({"changed": pull(q["address"]), "free": free(device(q["address"], 6)), **state()})
        self.send({"error": "not found"}, code=404)


if __name__ == "__main__":
    if not sys.stdout:  # started from the Start menu with pythonw: run again with a hidden console, which adb and ffmpeg then share instead of flashing their own
        subprocess.Popen([Path(sys.executable).with_name("python.exe"), *sys.argv], creationflags=subprocess.CREATE_NO_WINDOW, stdin=-3, stdout=-3, stderr=-3); sys.exit()
    sys.stdout.reconfigure(encoding="utf-8")
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd == "push":
        push(sys.argv[2] if len(sys.argv) > 2 else ADDRESS.read_text().strip()); print("sent")
    elif cmd == "pull":
        print("changes brought in" if pull(sys.argv[2] if len(sys.argv) > 2 else ADDRESS.read_text().strip()) else "nothing new")
    elif cmd == "test":
        def c(files, minutes=10, hidden=(), **more): return {"dim": 0, "wallpaper": {"minutes": minutes, "pictures": [{"file": f, **({"hidden": True} if f in hidden else {})} for f in files], **more}}
        same = c("abc")
        assert merge(same, same, same) == {**same, "screensaver": {}}
        m = lambda pc, tv: merge(same, pc, tv)["wallpaper"]
        assert m(same, c("cab", 5, "a", moving=False)) == c("cab", 5, "a", moving=False)["wallpaper"]  # changed on the TV
        assert m(c("bac", 30, "b"), same) == c("bac", 30, "b")["wallpaper"]                            # changed here
        assert m(c("axbc", 30), c("cba", 5, "b")) == c("cxba", 30, "b")["wallpaper"]                   # both; added here
        assert m(c("ac"), c("cba", hidden="b")) == c("ca")["wallpaper"]                                # removed here
        assert merge(c("ab", hidden="a"), c("ab", hidden="a"), c("ab"))["wallpaper"] == c("ab")["wallpaper"]  # shown again
        print("merge OK")
    elif cmd == "check":
        from concurrent.futures import ProcessPoolExecutor
        ids = [c for c in catalog() if c["kind"] == "scene"]
        def_err = 0
        with ProcessPoolExecutor(6) as ex:
            for c, f in [(c, ex.submit(scene_picture, CATALOG / c["id"])) for c in ids]:
                try: f.result()
                except Exception as e: def_err += 1; print(f'{c["id"]} {c["title"][:40]}: {e}')
        print(f"{len(ids) - def_err} of {len(ids)} scenes give a picture")
    else:
        port = int(cmd) if cmd.isdigit() else 8765
        ThreadingHTTPServer.allow_reuse_address = False  # Windows would let a second copy start, and it would undo a recording's settings
        try: srv = ThreadingHTTPServer(("127.0.0.1", port), Page)
        except OSError:
            if not cmd: open_page(f"http://127.0.0.1:{port}")
            sys.exit(f"The page is already running: http://127.0.0.1:{port}")
        if films.restore(): print("Put Wallpaper Engine's settings back after an interrupted recording")
        print(f"http://127.0.0.1:{port}  (Ctrl+C to stop)")
        if not cmd:
            open_page(f"http://127.0.0.1:{port}")
            threading.Thread(target=stop_when_unused, args=(srv,), daemon=True).start()
        srv.serve_forever()
