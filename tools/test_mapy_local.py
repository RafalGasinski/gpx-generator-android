"""Sprawdza, czy import WWW Mapy.com próbuje pobrać GPX z tego komputera."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlencode
from uuid import uuid4


ORIGIN = "https://mapy.com"
TRACK_PATH = f"/{uuid4()}/test.gpx"
GPX = b'''<gpx version="1.1" creator="GPX Generator" xmlns="http://www.topografix.com/GPX/1/1">
  <trk><name>Test lokalny Mapy.com</name><trkseg>
    <trkpt lat="50.0600" lon="19.9300"/><trkpt lat="50.0610" lon="19.9320"/>
  </trkseg></trk></gpx>'''


class TrackHandler(BaseHTTPRequestHandler):
    def serve_track(self):
        origins = self.headers.get_all("Origin", [])
        print(f"{self.command}, Origin: {origins or '(brak)'}", flush=True)
        local_read = not origins and self.command in ("HEAD", "GET")
        if self.path != TRACK_PATH or (origins != [ORIGIN] and not local_read):
            self.send_error(404)
            return
        preflight = self.command == "OPTIONS"
        self.send_response(204 if preflight else 200)
        self.send_header("Access-Control-Allow-Origin", ORIGIN)
        self.send_header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        self.send_header("Access-Control-Allow-Private-Network", "true")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Type", "application/gpx+xml")
        self.send_header("Content-Length", str(0 if preflight else len(GPX)))
        self.end_headers()
        if self.command == "GET":
            self.wfile.write(GPX)

    do_GET = do_HEAD = do_OPTIONS = serve_track


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 0), TrackHandler) as server:
        file_url = f"http://127.0.0.1:{server.server_port}{TRACK_PATH}"
        print("Otwórz ten link w przeglądarce zalogowanej do Mapy.com:", flush=True)
        print(f"{ORIGIN}/fnc/v1/gpx?{urlencode({'url': file_url})}", flush=True)
        print("Poniżej pojawią się żądania. Zakończ test przez Ctrl+C.", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
