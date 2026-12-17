"""Run behind a private HTTPS proxy. Streams changes, never accepts push text."""
import json
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import deque
from collections.abc import Callable
from email.utils import parsedate_to_datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def retry_delay(header: str | None, now: float) -> float:
    if not header:
        return 60
    try:
        if header.isdecimal():
            return max(1, int(header))
        return max(1, parsedate_to_datetime(header).timestamp() - now)
    except (ValueError, TypeError, OverflowError):
        return 60


class Upstream:
    """Share only successful results, with one rolling limit and cooldown per service."""

    def __init__(self, maximum: int, window: int, lifetime: int):
        self.maximum = maximum
        self.window = window
        self.lifetime = lifetime
        self.attempts: deque[float] = deque()
        self.blocked_until = 0.0
        self.lock = threading.Lock()
        self.requests = [threading.Lock() for _ in range(16)]
        self.cache: dict[tuple, tuple[float, object]] = {}

    def read(self, key: tuple, fetch: Callable):
        with self.requests[hash(key) % len(self.requests)]:
            with self.lock:
                now = time.monotonic()
                saved = self.cache.get(key)
                if saved and now < saved[0]:
                    return saved[1]
                while self.attempts and self.attempts[0] <= now - self.window:
                    self.attempts.popleft()
                if now < self.blocked_until or len(self.attempts) >= self.maximum:
                    raise OSError("Upstream request deferred")
                self.attempts.append(now)
            try:
                result = fetch()
            except urllib.error.HTTPError as error:
                if error.code in (429, 503):
                    delay = retry_delay(error.headers.get("Retry-After") if error.headers else None, time.time())
                    with self.lock:
                        self.blocked_until = max(self.blocked_until, time.monotonic() + delay)
                error.close()
                raise
            with self.lock:
                if len(self.cache) >= 64 and key not in self.cache:
                    del self.cache[next(iter(self.cache))]
                self.cache[key] = (time.monotonic() + self.lifetime, result)
            return result


bulletins = Upstream(8, 1, 25)


def alerts(lat: float, lon: float) -> list[str]:
    return bulletins.read((lat, lon), lambda: fetch_alerts(lat, lon))


def fetch_alerts(lat: float, lon: float) -> list[str]:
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
