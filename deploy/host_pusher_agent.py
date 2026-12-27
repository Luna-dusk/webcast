#!/usr/bin/env python3
"""电脑摄像头推流助手（给模拟器里的主播 App 调用）。

只监听 127.0.0.1:18999（模拟器经 adb reverse tcp:18999 tcp:18999 或 10.0.2.2 访问）。

为什么需要它：Android 模拟器通过 QEMU 透传 USB 摄像头时，QEMU 固定以 1280x720 未压缩
YUYV 从摄像头取帧（USB 带宽限制实际只有 ~8fps），进 App 编码后只剩 ~3fps，画面卡顿且延迟越来越大。
直接用宿主机 ffmpeg 按 MJPEG 采集摄像头，可稳定 30fps 采集、15fps 编码推流。

接口：
  GET  /status                  -> {"running": bool, "pid": int|null, "pushUrl": str|null}
  POST /start  {"pushUrl": "..."} -> 启动 ffmpeg 推流（若已在推其他流会先停）
  POST /stop                    -> 停止 ffmpeg 推流
"""
import json
import os
import signal
import subprocess
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

FFMPEG = os.environ.get("FFMPEG_BIN", "/home/violet/.local/webcast-tools/ffmpeg/bin/ffmpeg")
CAMERA = os.environ.get("CAMERA_DEV", "/dev/video0")
# 音频默认采集宿主机麦克风（PulseAudio/PipeWire 默认输入源），可用环境变量覆盖
AUDIO_INPUT = os.environ.get("MIC_INPUT", "default")
LOG_FILE = "/tmp/host_pusher_agent_ffmpeg.log"
HOST = os.environ.get("AGENT_HOST", "127.0.0.1")
PORT = int(os.environ.get("AGENT_PORT", "18999"))

state = {"proc": None, "push_url": None, "started_at": 0}


def current_running():
    p = state["proc"]
    if p is None:
        return False
    if p.poll() is None:
        return True
    state["proc"] = None
    return False


def start_push(push_url):
    stop_push()
    # 允许从摄像头真尺寸采集再缩放，MJPEG 保证 USB 带宽充足（30fps）
    cmd = [
        FFMPEG, "-hide_banner", "-loglevel", "warning",
        "-f", "v4l2", "-input_format", "mjpeg", "-video_size", "640x480", "-framerate", "15",
        "-re", "-i", CAMERA,
        "-f", "pulse", "-i", AUDIO_INPUT,
        # 干净的直播画面：仅做尺寸缩放，不叠加任何文字/时钟水印
        "-vf", "scale=480:360,setsar=1",
        "-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency",
        "-pix_fmt", "yuv420p", "-b:v", "600k", "-maxrate", "800k", "-bufsize", "800k",
        "-g", "15", "-r", "15",
        "-c:a", "aac", "-b:a", "64k", "-ar", "44100", "-ac", "2",
        "-f", "flv", push_url,
    ]
    logf = open(LOG_FILE, "ab", buffering=0)
    logf.write(("\n=== start %s ===\n" % time.strftime("%H:%M:%S")).encode())
    proc = subprocess.Popen(cmd, stdout=logf, stderr=logf, start_new_session=True)
    state["proc"] = proc
    state["push_url"] = push_url
    state["started_at"] = time.time()


def stop_push():
    p = state["proc"]
    state["proc"] = None
    state["push_url"] = None
    if p is not None and p.poll() is None:
        try:
            os.killpg(os.getpgid(p.pid), signal.SIGTERM)
        except Exception:
            p.terminate()
        for _ in range(20):
            if p.poll() is not None:
                break
            time.sleep(0.1)
        if p.poll() is None:
            try:
                os.killpg(os.getpgid(p.pid), signal.SIGKILL)
            except Exception:
                p.kill()


class Handler(BaseHTTPRequestHandler):
    def _send(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
        if self.path.startswith("/status"):
            running = current_running()
            self._send(200, {
                "code": 0,
                "data": {
                    "running": running,
                    "pushUrl": state["push_url"] if running else None,
                    "uptimeSec": round(time.time() - state["started_at"], 1) if running else 0,
                },
            })
        else:
            self._send(404, {"code": 404, "msg": "not found"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or "0")
        raw = self.rfile.read(length) if length > 0 else b"{}"
        try:
            data = json.loads(raw.decode("utf-8") or "{}")
        except Exception:
            data = {}

        if self.path == "/start":
            url = data.get("pushUrl", "")
            if not url.startswith("rtmp://"):
                self._send(400, {"code": 400, "msg": "pushUrl 无效"})
                return
            try:
                start_push(url)
            except Exception as e:
                self._send(500, {"code": 500, "msg": str(e)})
                return
            time.sleep(1.0)
            if not current_running():
                tail = ""
                try:
                    tail = open(LOG_FILE, errors="ignore").read()[-500:]
                except Exception:
                    pass
                self._send(500, {"code": 500, "msg": "ffmpeg 启动后立即退出", "detail": tail})
                return
            self._send(200, {"code": 0, "data": {"running": True, "pid": state["proc"].pid}})
        elif self.path == "/stop":
            stop_push()
            self._send(200, {"code": 0, "data": {"running": False}})
        else:
            self._send(404, {"code": 404, "msg": "not found"})


import atexit
atexit.register(stop_push)


def _on_signal(signum, frame):
    stop_push()
    raise SystemExit(0)


signal.signal(signal.SIGTERM, _on_signal)
signal.signal(signal.SIGINT, _on_signal)


if __name__ == "__main__":
    server = HTTPServer((HOST, PORT), Handler)
    print(f"host_pusher_agent listening on {HOST}:{PORT}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        stop_push()
