#!/usr/bin/env python3
"""Local stand-in for the Studio origin, for manual SDK testing (no dependencies).

    python3 fixtures/server.py [--port 8787] [--disabled] [--no-mobile]

Serves:
  GET /api/public/v2/ai-agents/<id>  agent config in core's envelope
  GET /chat/<id>/embed               fixtures/embed.html (bridge v1, SDK mode)
  GET /probe                         page for the cross-origin iframe probe

Point the SDK at it with the custom environment (iOS `.custom(URL(string: "http://localhost:8787")!)`,
Android `SasanaEnvironment.Custom("http://10.0.2.2:8787")` from the emulator). Open
/chat/<id>/embed?otherOrigin=http://127.0.0.1:8787 to load the probe from a different origin
(localhost vs 127.0.0.1 are different origins).
"""
import argparse
import json
import os
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))

PROBE = b"""<!doctype html><meta charset=utf-8><body style="font:12px sans-serif">
<script>
var r = {
  probe: true,
  sdkVisible: typeof window.__SASANA_SDK__ !== "undefined",
  sasanaHostVisible: typeof window.sasanaHost !== "undefined",
  webkitHandlerVisible: !!(window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.sasana)
};
document.body.textContent = JSON.stringify(r);
try { if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.sasana)
  window.webkit.messageHandlers.sasana.postMessage({v:1,type:"close",payload:{}}); } catch (e) {}
try { if (window.sasanaHost) window.sasanaHost.postMessage(JSON.stringify({v:1,type:"close",payload:{}})); } catch (e) {}
parent.postMessage(r, "*");
</script>"""


def make_handler(args):
    class Handler(BaseHTTPRequestHandler):
        def _send(self, code, body, ctype):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            path = self.path.split("?", 1)[0]
            m = re.fullmatch(r"/api/public/v2/ai-agents/([0-9a-fA-F-]{36})", path)
            if m:
                data = {
                    "id": m.group(1).lower(),
                    "name": "Fixture agent",
                    "greetingMessage": None,
                    "isEnabled": not args.disabled,
                    "imageUrl": None,
                    "widgetAppearance": {"color": "#226ED8"},
                    "mobileSdkEnabled": not args.no_mobile,
                }
                body = json.dumps({"data": data, "message": "Success", "statusCode": 200}).encode()
                return self._send(200, body, "application/json")
            if re.fullmatch(r"/chat/[0-9a-fA-F-]{36}/embed", path):
                with open(os.path.join(HERE, "embed.html"), "rb") as f:
                    return self._send(200, f.read(), "text/html; charset=utf-8")
            if path == "/probe":
                return self._send(200, PROBE, "text/html; charset=utf-8")
            return self._send(404, b"not found", "text/plain")

    return Handler


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=8787)
    p.add_argument("--host", default="0.0.0.0")
    p.add_argument("--disabled", action="store_true", help="agent isEnabled=false")
    p.add_argument("--no-mobile", action="store_true", help="mobileSdkEnabled=false")
    args = p.parse_args()
    print(f"fixture Studio origin on http://localhost:{args.port}")
    ThreadingHTTPServer((args.host, args.port), make_handler(args)).serve_forever()


if __name__ == "__main__":
    main()
