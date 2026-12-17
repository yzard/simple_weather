"""Single-device weather relay. Only the local operator can change the allowlist."""
from __future__ import annotations

import hashlib
import hmac
import json
import math
import os
import re
import threading
import time
import tomllib
import urllib.request
from dataclasses import dataclass, field
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from src.relay.server import Upstream, alerts

ROOT = Path('/srv/private')
LIMIT = threading.BoundedSemaphore(16)
LOCK = threading.Lock()


@dataclass
class Feed:
    next_poll: float = 0
    lock: threading.Lock = field(default_factory=threading.Lock)
    bulletin: str = ''
    radar: str = ''
    radar_due: float = 0


FEEDS: dict[tuple[float, float], Feed] = {}


def coordinates(request: dict) -> tuple[float, float]:
    coords = (float(request['lat']), float(request['lon']))
    if not all(math.isfinite(value) and abs(value) <= maximum for value, maximum in zip(coords, (90, 180))):
        raise ValueError('Invalid location')
    return coords


def permitted(header: str, path: Path) -> bool:
    if not re.fullmatch(r'Bearer [0-9a-f]{64}', header):
        return False
    digest = hashlib.sha256(header[7:].encode()).hexdigest()
    try:
        expected = tomllib.loads(path.read_text())['device_hash']
    except (OSError, ValueError, KeyError):
        return False
    return isinstance(expected, str) and hmac.compare_digest(digest, expected)


# Every location uses the same radar timeline. Do not poll it once per subscriber.
radar_timeline = Upstream(2, 60, 60)


def latest_radar() -> str:
    with urllib.request.urlopen('https://api.rainviewer.com/public/weather-maps.json', timeout=6) as response:
        return str(json.load(response)['radar']['past'][-1]['time'])


def refresh(feed: Feed, point: tuple[float, float], weather: bool, rain: bool) -> None:
    with feed.lock:
        now = time.monotonic()
        if weather and now >= feed.next_poll:
            feed.next_poll = now + 30
            try:
                result = alerts(*point)
                feed.bulletin = hashlib.sha256(json.dumps(result).encode()).hexdigest()
            except (OSError, ValueError, KeyError, TypeError):
                feed.next_poll = now + 15
        if rain and now >= feed.radar_due:
            feed.radar_due = now + 60
            try:
                feed.radar = radar_timeline.read((), latest_radar)
            except (OSError, ValueError, KeyError, TypeError, IndexError):
                feed.radar_due = now + 30


def test_signal(point: tuple[float, float], path: Path) -> str:
    try:
        event = json.loads(path.read_text())
        if coordinates(event) == point and 0 <= time.time() - event['time'] < 180:
            if event['type'] in ('rain_start', 'rain_end', 'warning'):
                return str(event['time']) + '/' + event['type']
    except (OSError, ValueError, KeyError, TypeError):
        pass
    return ''


def wait_event(request: dict) -> dict:
    point = coordinates(request)
    if request.get('rain') is False and request.get('weather') is False:
        return {'paired': True}
    with LOCK:
        if len(FEEDS) >= 64 and point not in FEEDS:
            del FEEDS[next(iter(FEEDS))]
        feed = FEEDS.setdefault(point, Feed())
    deadline = time.monotonic() + 24
    while True:
        sample = test_signal(point, ROOT / 'test.json')
        if sample and sample != request.get('sample'):
            return {'sample': sample}
        refresh(feed, point, request.get('weather') is True, request.get('rain') is True)
        changes = {}
        if request.get('weather') and feed.bulletin and request.get('cap') != feed.bulletin:
            changes['cap'] = feed.bulletin
        if request.get('rain') and feed.radar and request.get('scan') != feed.radar:
            changes['scan'] = feed.radar
        if changes or time.monotonic() >= deadline:
            return changes
        time.sleep(1)


def base_path(base_url: str) -> str:
    path = base_url.rstrip('/')
    if not base_url.startswith('/') or '//' in base_url:
        raise ValueError('BASE_URL must be an absolute path such as /weather')
    if path and (
        path.endswith(('/v1/events', '/health'))
        or any(part in ('.', '..') or not re.fullmatch(r'[A-Za-z0-9._~-]+', part) for part in path[1:].split('/'))
    ):
        raise ValueError('Invalid BASE_URL path')
    return path


PREFIX = base_path(os.environ.get('BASE_URL', '/weather'))


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_: object) -> None:
        pass

    def reply(self, status: int, body: dict) -> None:
        content = json.dumps(body).encode()
        self.send_response(status)
        if status == 429:
            self.send_header('Retry-After', '15')
        self.send_header('Content-Type', 'application/json')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(content)))
        self.end_headers()
        self.wfile.write(content)

    def do_GET(self) -> None:
        if self.path in (PREFIX, PREFIX + '/', PREFIX + '/health'):
            self.reply(200, {'service': 'weather', 'version': 1})
        else:
            self.reply(404, {})

    def do_POST(self) -> None:
        if self.path != PREFIX + '/v1/events':
            self.reply(404, {})
            return
        if not permitted(self.headers.get('Authorization', ''), ROOT / 'config.toml'):
            self.reply(403, {})
            return
        if not LIMIT.acquire(blocking=False):
            self.reply(429, {})
            return
        try:
            self.connection.settimeout(6)
            length = int(self.headers.get('Content-Length', '0'))
            if not 0 < length <= 2048:
                raise ValueError('Size')
            request = json.loads(self.rfile.read(length))
            if not isinstance(request, dict):
                raise ValueError('Format')
            self.reply(200, wait_event(request))
        except (ValueError, KeyError, TypeError, OverflowError):
            self.reply(400, {})
        except OSError:
            return
        finally:
            LIMIT.release()


if __name__ == '__main__':
    ThreadingHTTPServer(('0.0.0.0', 8787), Handler).serve_forever()
