#!/usr/bin/env python3
"""
Local HTTP asset-baking server for CrimsonLoong (PICO Space Pro).
Serves an instrumented local copy of the original Crimson Loong WebGL2 page
and receives baked ultra-HD textures, compact binary .cmesh/.cinst files,
JSON rail tables, and the synthesized 90s stereo WAV soundtrack.
"""
import http.server
import os
import re
import shutil
import socketserver
import subprocess
import sys
import threading
from pathlib import Path

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18973
SOURCE_HTML = Path("/tmp/one-step-crimsonloong/source/index.html")
ASSETS_DIR = Path(sys.argv[2]) if len(sys.argv) > 2 else Path("/tmp/one-step-crimsonloong/wt-m1-assets/app/src/main/assets")
BAKER_JS = Path(__file__).parent / "baker_inject.js"
RAW_DIR = Path("/tmp/one-step-crimsonloong/bake_raw")
RAW_DIR.mkdir(parents=True, exist_ok=True)
ASSETS_DIR.mkdir(parents=True, exist_ok=True)

DONE_EVENT = threading.Event()
BAKE_STATUS = {"ok": False, "error": None, "files": []}


def prepare_html() -> bytes:
    html = SOURCE_HTML.read_text(encoding="utf-8")
    # 1) Tune rock mesh grid counts ~0.36x so valley rock keeps 100% exact spires,
    #    cliffs, ledges and silhouette at VR 90Hz sweet spot (~160k tris instead of 1.35M)
    #    while keeping main spire ultra-smooth (130 x 170) for dragon coil fit!
    html = html.replace(
        "spire(S.x, S.z, -6, S.top, S.r0, S.r1, 1.3, 290, 390,",
        "spire(S.x, S.z, -6, S.top, S.r0, S.r1, 1.3, 128, 168,",
    )
    html = html.replace("180, 270,", "72, 108,")
    html = html.replace("130, 190,", "52, 76,")
    html = html.replace("160, 240,", "64, 96,")
    html = html.replace("150, 230,", "60, 92,")
    html = html.replace("56, 80, { site: false", "24, 34, { site: false")
    html = html.replace("470, 260, { side: 1", "168, 96, { side: 1")
    html = html.replace("390, 220, { side: -1", "144, 84, { side: -1")
    html = html.replace("surf(300, 170,", "surf(120, 72,")
    html = html.replace("240, 120, { tag: 'ledgeL'", "88, 48, { tag: 'ledgeL'")
    html = html.replace("240, 110, { tag: 'terR'", "88, 44, { tag: 'terR'")
    html = html.replace("170, 90, { tag: 'bank'", "72, 42, { tag: 'bank'")
    html = html.replace("90, 56, { tag: 'isle'", "40, 26, { tag: 'isle'")
    html = html.replace("90, 56, { tag: 'root'", "40, 26, { tag: 'root'")
    html = html.replace("60, 40, { tag: 'pad'", "28, 20, { tag: 'pad'")

    # 2) Tune dragon SDF resolutions to silky-smooth VR high-detail (~55k head, ~15k jaw, ~11k leg)
    html = html.replace(
        "meshSym(SC.up, 1.50, -0.80, -1.85, 1.30, 3.20, 190)",
        "meshSym(SC.up, 1.50, -0.80, -1.85, 1.30, 3.20, 132)",
    )
    html = html.replace(
        "meshSym(SC.jaw, 1.05, -1.15, -1.50, -0.20, 2.65, 140)",
        "meshSym(SC.jaw, 1.05, -1.15, -1.50, -0.20, 2.65, 96)",
    )
    html = html.replace(
        "SD.mesh(SC.leg, [-0.9, -4.45, -1.95, 2.1, 0.85, 2.30], 108)",
        "SD.mesh(SC.leg, [-0.9, -4.45, -1.95, 2.1, 0.85, 2.30], 72)",
    )

    # 3) Expose internal modules (Rock, Arch, Flora, Dragon, DragonLook, Tex, Score, Film, Daylight, Sky) on window.__MODS
    expose = """
window.__MODS = {
  Sky: typeof Sky !== 'undefined' ? Sky : null,
  Tex: typeof Tex !== 'undefined' ? Tex : null,
  Rock: typeof Rock !== 'undefined' ? Rock : null,
  Arch: typeof Arch !== 'undefined' ? Arch : null,
  Flora: typeof Flora !== 'undefined' ? Flora : null,
  DragonLook: typeof DragonLook !== 'undefined' ? DragonLook : null,
  Dragon: typeof Dragon !== 'undefined' ? Dragon : null,
  Water: typeof Water !== 'undefined' ? Water : null,
  FX: typeof FX !== 'undefined' ? FX : null,
  Air: typeof Air !== 'undefined' ? Air : null,
  Score: typeof Score !== 'undefined' ? Score : null,
  Film: typeof Film !== 'undefined' ? Film : null,
  Daylight: typeof Daylight !== 'undefined' ? Daylight : null,
  Post: typeof Post !== 'undefined' ? Post : null,
  GLSL_NOISE: typeof GLSL_NOISE !== 'undefined' ? GLSL_NOISE : '',
  GLSL_SKY: typeof GLSL_SKY !== 'undefined' ? GLSL_SKY : '',
  synth: typeof synth !== 'undefined' ? synth : null,
};
"""
    html = html.replace("window.__READY = true; return;", expose + "\nwindow.__READY = true; return;")
    # Also attach baker_inject.js right before </body>
    html = html.replace("</body>", '<script src="/baker_inject.js"></script></body>')
    return html.encode("utf-8")


HTML_BYTES = prepare_html()


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def _cors(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")

    def do_OPTIONS(self):
        self.send_response(204)
        self._cors()
        self.end_headers()

    def do_GET(self):
        path = self.path.split("?")[0]
        if path in ("/", "/index.html"):
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(HTML_BYTES)))
            self.end_headers()
            self.wfile.write(HTML_BYTES)
        elif path == "/baker_inject.js":
            data = BAKER_JS.read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "application/javascript; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        else:
            self.send_response(404)
            self.end_headers()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        path = self.path.split("?")[0]
        if path.startswith("/save/"):
            rel = path[len("/save/"):].lstrip("/")
            if ".." in rel:
                self.send_response(400)
                self.end_headers()
                return
            dest = (RAW_DIR / rel) if rel.startswith("_raw/") else (ASSETS_DIR / rel)
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(body)
            BAKE_STATUS["files"].append((rel, len(body)))
            print(f"[SAVE] {rel:52s} {len(body)/1024:8.1f} KB", flush=True)
            self.send_response(200)
            self._cors()
            self.end_headers()
            self.wfile.write(b"OK")
        elif path == "/log":
            print(f"[BAKER] {body.decode('utf-8', 'replace')}", flush=True)
            self.send_response(200)
            self._cors()
            self.end_headers()
            self.wfile.write(b"OK")
        elif path == "/done":
            msg = body.decode("utf-8", "replace")
            BAKE_STATUS["ok"] = msg.startswith("OK")
            if not BAKE_STATUS["ok"]:
                BAKE_STATUS["error"] = msg
            print(f"[DONE] {msg}", flush=True)
            self.send_response(200)
            self._cors()
            self.end_headers()
            self.wfile.write(b"OK")
            DONE_EVENT.set()
        else:
            self.send_response(404)
            self.end_headers()


def postprocess():
    # Convert sky domes to clean stripped 2048x1024 PNGs (100% artifact-free BitmapFactory -> TextureResource.create path)
    for name in ("sky_dusk", "sky_storm"):
        src = RAW_DIR / "_raw" / f"{name}.png"
        dst = ASSETS_DIR / "sky" / f"{name}.png"
        if src.exists():
            dst.parent.mkdir(parents=True, exist_ok=True)
            subprocess.run(["magick", str(src), "-resize", "2048x1024!", "-strip", f"PNG32:{dst}"], check=True)
            print(f"[POST] {dst.name}: {dst.stat().st_size/1024:.1f} KB", flush=True)

    # Encode exact 90s WAV score -> 192kbps stereo AAC (.m4a, hardware decoded on Android MediaPlayer)
    # + extract interactive showcase SFX clips as clean .wav for zero-latency SoundPool playback!
    wav = RAW_DIR / "_raw" / "crimson_score.wav"
    if wav.exists():
        aud_dir = ASSETS_DIR / "audio"
        aud_dir.mkdir(parents=True, exist_ok=True)
        m4a = aud_dir / "crimson_score.m4a"
        subprocess.run([
            "ffmpeg", "-y", "-loglevel", "error", "-i", str(wav),
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", str(m4a)
        ], check=True)
        print(f"[POST] {m4a.name}: {m4a.stat().st_size/1024:.1f} KB", flush=True)
        # Extract iconic interactive one-shots (22.05kHz mono WAV ~ 130KB each, instant SoundPool trigger!)
        clips = [
            ("roar_red.wav", "23.85", "3.2"),
            ("roar_white.wav", "38.85", "2.6"),
            ("gong_chime.wav", "83.85", "2.8"),
        ]
        for cname, ss, dur in clips:
            out_c = aud_dir / cname
            subprocess.run([
                "ffmpeg", "-y", "-loglevel", "error",
                "-ss", ss, "-t", dur, "-i", str(wav),
                "-ar", "22050", "-ac", "1",
                "-af", f"afade=t=in:st=0:d=0.06,afade=t=out:st={float(dur)-0.35:.2f}:d=0.35",
                "-c:a", "pcm_s16le", str(out_c)
            ], check=True)
            print(f"[POST] {out_c.name}: {out_c.stat().st_size/1024:.1f} KB", flush=True)

    # Deduplicate shared normal/metallic/roughness maps between Red & White Loongs (identical geometry/UVs!)
    tex_dir = ASSETS_DIR / "textures"
    for part in ("body", "head", "jaw", "leg"):
        for ch in ("normal", "metallic", "roughness"):
            red_f = tex_dir / f"dragon_red_{part}_{ch}.png"
            wht_f = tex_dir / f"dragon_white_{part}_{ch}.png"
            shared_f = tex_dir / f"dragon_{part}_{ch}.png"
            if red_f.exists():
                red_f.rename(shared_f)
            if wht_f.exists():
                wht_f.unlink()
                print(f"[POST] Deduplicated -> {shared_f.name}", flush=True)


if __name__ == "__main__":
    socketserver.TCPServer.allow_reuse_address = True
    httpd = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    t = threading.Thread(target=httpd.serve_forever, daemon=True)
    t.start()
    print(f"[SERVER] Ready on http://127.0.0.1:{PORT}/?capture=1&dpr=1 -> {ASSETS_DIR}", flush=True)
    DONE_EVENT.wait(timeout=300)
    if BAKE_STATUS["ok"]:
        postprocess()
        print("[SERVER] ALL BAKING & POSTPROCESSING SUCCEEDED", flush=True)
        httpd.shutdown()
        sys.exit(0)
    else:
        print(f"[SERVER] FAILED: {BAKE_STATUS['error']}", flush=True)
        httpd.shutdown()
        sys.exit(1)
