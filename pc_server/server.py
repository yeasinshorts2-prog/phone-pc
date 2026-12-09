import asyncio
import json
import socket
import threading
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import websockets

HTML_PAGE = """<!DOCTYPE html>
<html lang="bn">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>PC to Phone Remote Control</title>
  <style>
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      background: #090b10;
      color: #f3f5f8;
      font-family: "Segoe UI", Arial, sans-serif;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: 16px;
      gap: 12px;
    }
    .panel {
      background: rgba(20, 25, 36, 0.85);
      border: 1px solid rgba(255, 255, 255, 0.12);
      border-radius: 14px;
      padding: 12px 18px;
      text-align: center;
      max-width: 520px;
      width: 100%;
    }
    #status {
      color: #38e88c;
      font-weight: 600;
      font-size: 14px;
    }
    .hint {
      color: #9aa4b8;
      font-size: 12px;
      margin-top: 4px;
    }
    canvas {
      background: #000000;
      border: 2px solid #2b3344;
      border-radius: 16px;
      max-height: 76vh;
      max-width: 92vw;
      cursor: crosshair;
      box-shadow: 0 12px 32px rgba(0, 0, 0, 0.65);
    }
    .nav-bar {
      display: flex;
      gap: 10px;
      flex-wrap: wrap;
      justify-content: center;
    }
    button {
      background: #1d6ef2;
      color: #ffffff;
      border: none;
      border-radius: 8px;
      padding: 9px 18px;
      font-size: 14px;
      font-weight: 600;
      cursor: pointer;
    }
    button:hover {
      background: #1558c4;
    }
  </style>
</head>
<body>
  <div class="panel">
    <div id="status">ফোনের কানেকশনের জন্য অপেক্ষা করা হচ্ছে...</div>
    <div class="hint">ক্লিক করলে Tap হবে, চেপে ধরে টানলে Swipe হবে।</div>
  </div>

  <canvas id="screenCanvas" width="360" height="740"></canvas>

  <div class="nav-bar">
    <button type="button" onclick="sendAction('BACK')">Back</button>
    <button type="button" onclick="sendAction('HOME')">Home</button>
    <button type="button" onclick="sendAction('RECENTS')">Recents</button>
  </div>

  <script>
    const canvas = document.getElementById("screenCanvas");
    const ctx = canvas.getContext("2d");
    const statusEl = document.getElementById("status");
    const wsUrl = "ws://" + window.location.hostname + ":8765";
    const socket = new WebSocket(wsUrl);
    socket.binaryType = "arraybuffer";

    let dragging = false;
    let startX = 0;
    let startY = 0;

    socket.onopen = () => {
      statusEl.textContent = "পিসি সার্ভার চালু আছে — ফোন অ্যাপ থেকে কানেক্ট করুন";
    };

    socket.onclose = () => {
      statusEl.textContent = "WebSocket সংযোগ বিচ্ছিন্ন হয়েছে";
    };

    socket.onmessage = (event) => {
      if (typeof event.data === "string") {
        if (event.data === "PHONE_CONNECTED") {
          statusEl.textContent = "ফোন কানেক্ট হয়েছে — লাইভ স্ক্রিন আসছে...";
        }
        return;
      }
      const blob = new Blob([event.data], { type: "image/jpeg" });
      const url = URL.createObjectURL(blob);
      const img = new Image();
      img.onload = () => {
        if (canvas.width !== img.width || canvas.height !== img.height) {
          canvas.width = img.width;
          canvas.height = img.height;
        }
        ctx.drawImage(img, 0, 0);
        URL.revokeObjectURL(url);
      };
      img.src = url;
    };

    function getNormPoint(e) {
      const rect = canvas.getBoundingClientRect();
      const nx = (e.clientX - rect.left) / rect.width;
      const ny = (e.clientY - rect.top) / rect.height;
      return {
        x: Math.max(0, Math.min(1, nx)),
        y: Math.max(0, Math.min(1, ny))
      };
    }

    canvas.addEventListener("mousedown", (e) => {
      dragging = true;
      const pt = getNormPoint(e);
      startX = pt.x;
      startY = pt.y;
    });

    window.addEventListener("mouseup", (e) => {
      if (!dragging) return;
      dragging = false;
      if (socket.readyState !== WebSocket.OPEN) return;

      const endPt = getNormPoint(e);
      const distance = Math.hypot(endPt.x - startX, endPt.y - startY);

      if (distance < 0.02) {
        socket.send(JSON.stringify({
          type: "TAP",
          x: endPt.x,
          y: endPt.y
        }));
      } else {
        socket.send(JSON.stringify({
          type: "SWIPE",
          x1: startX,
          y1: startY,
          x2: endPt.x,
          y2: endPt.y
        }));
      }
    });

    function sendAction(actionName) {
      if (socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({
          type: "GLOBAL",
          action: actionName
        }));
      }
    }
  </script>
</body>
</html>
"""


class ControlPageHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        body = HTML_PAGE.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format, *args):
        pass


peers = set()


async def relay_handler(websocket, path=None):
    peers.add(websocket)
    try:
        async for message in websocket:
            for client in list(peers):
                if client is not websocket:
                    try:
                        await client.send(message)
                    except Exception:
                        peers.discard(client)
    except websockets.exceptions.ConnectionClosed:
        pass
    finally:
        peers.discard(websocket)


def detect_local_ip():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("8.8.8.8", 80))
        return sock.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        sock.close()


def run_web_server():
    server = ThreadingHTTPServer(("0.0.0.0", 8080), ControlPageHandler)
    server.serve_forever()


async def main():
    local_ip = detect_local_ip()
    print("==============================================")
    print("PC Remote Control Server Running")
    print(f"Phone App IP Address: {local_ip}")
    print("Browser URL: http://localhost:8080")
    print("==============================================")

    threading.Thread(target=run_web_server, daemon=True).start()
    try:
        webbrowser.open("http://localhost:8080")
    except Exception:
        pass

    async with websockets.serve(relay_handler, "0.0.0.0", 8765, max_size=10 * 1024 * 1024):
        await asyncio.Future()


if __name__ == "__main__":
    asyncio.run(main())
