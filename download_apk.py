#!/usr/bin/env python3
"""Serve the locally built CLIProxy Monitor debug APK for installation."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

APK = Path(__file__).parent / "app/build/outputs/apk/debug/app-debug.apk"


class DownloadHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/download":
            self.send_error(404, "Use /download to get the APK")
            return
        if not APK.is_file():
            self.send_error(404, "Build the APK first with ./gradlew assembleDebug")
            return

        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.android.package-archive")
        self.send_header("Content-Disposition", 'attachment; filename="cliproxy-monitor-debug.apk"')
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(APK.stat().st_size))
        try:
            self.end_headers()
            with APK.open("rb") as apk:
                while chunk := apk.read(1024 * 1024):
                    self.wfile.write(chunk)
        except (BrokenPipeError, ConnectionResetError):
            # The client cancelled the download; there is nothing to report.
            return


if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", 8000), DownloadHandler)
    print("APK download server: http://<this-computer-ip>:8000/download")
    print("Stop with Ctrl+C")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("APK download server stopped")
    finally:
        server.server_close()
