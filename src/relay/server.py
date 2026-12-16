"""Run behind a private HTTPS proxy. Streams changes, never accepts push text."""
import json
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def alerts(lat, lon):
    query = urllib.parse.urlencode(dict(
        service="WFS", version="1.0.0", request="GetFeature",
        typeName="local_postgis:postgis_geojsons", outputFormat="application/json",
        maxFeatures=80, cql_filter=f"INTERSECTS(wkb_geometry,POINT({lon} {lat})) AND row_type NOT IN ('POINT','BOUNDARY')"))
    with urllib.request.urlopen("https://severeweather.wmo.int/f/wfs?" + query, timeout=12) as stream:
        return sorted({f["properties"]["capurl"] for f in json.load(stream)["features"]})


class Stream(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        try:
            lat, lon = map(float, self.path.removeprefix("/watch/").split(","))
            if not (abs(lat) <= 90 and abs(lon) <= 180):
                raise ValueError()
        except ValueError:
            self.send_error(400)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()
        last = None
        while True:
            try:
                result = alerts(lat, lon)
                if result != last:
                    self.wfile.write(b"data: refresh\n\n")
                    last = result
                for _ in range(3):
                    self.wfile.write(b": alive\n\n")
                    self.wfile.flush()
                    time.sleep(10)
            except (OSError, ValueError, KeyError):
                return


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 38765), Stream).serve_forever()
