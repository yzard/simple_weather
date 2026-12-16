import hashlib
import http.client
import json
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest.mock import patch

from src.relay import public


class PublicRelayTest(unittest.TestCase):
    def test_registration(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            config = Path(folder) / "config.toml"
            token = "b" * 64
            digest = hashlib.sha256(token.encode()).hexdigest()
            config.write_text(f'device_hash = "{digest}"')
            self.assertFalse(public.permitted("", config))
            self.assertFalse(public.permitted("Bearer " + "a" * 64, config))
            self.assertTrue(public.permitted("Bearer " + token, config))

    def test_invalid_locations(self) -> None:
        for lat in ("nan", "inf", 91):
            with self.assertRaises(ValueError):
                public.coordinates({"lat": lat, "lon": 1})

    def test_expired(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            event = Path(folder) / "test.json"
            for age in (0, 300):
                event.write_text(json.dumps(dict(lat=1, lon=1, type="warning", time=time.time() - age)))
                self.assertEqual(age == 0, bool(public.test_signal((1, 1), event)))
                self.assertFalse(public.test_signal((2, 1), event))

    @patch.object(public, "alerts", return_value=["a"])
    def test_public_event(self, fetch) -> None:
        event = public.wait_event(dict(lat=2, lon=3, weather=True))
        self.assertEqual(["cap"], list(event))
        fetch.assert_called_once_with(2, 3)

    def test_invalid_base(self) -> None:
        for base in (
            "",
            "relative",
            "//host",
            "https://host",
            "/a/../b",
            "/health",
            "/a?b",
            "/#b",
            "/%2e",
            "/v1/events",
        ):
            with self.subTest(base=base), self.assertRaises(ValueError):
                public.base_path(base)

    def test_routes_follow_base(self) -> None:
        with public.ThreadingHTTPServer(("127.0.0.1", 0), public.Handler) as server:
            worker = threading.Thread(target=server.serve_forever)
            worker.start()
            try:
                for path in ("", "/weather", "/other/nested"):
                    with patch.object(public, "PREFIX", public.base_path(path + "/")):
                        expected = [
                            ("GET", path or "/", 200),
                            ("GET", path + "/", 200),
                            ("GET", path + "/health", 200),
                            ("POST", path + "/v1/events", 403),
                            ("GET", path + "more/health", 404),
                        ]
                        if path != "/weather":
                            expected.append(("POST", "/weather/v1/events", 404))
                        for method, route, status in expected:
                            conn = http.client.HTTPConnection(*server.server_address, timeout=3)
                            try:
                                conn.request(method, route)
                                self.assertEqual(status, conn.getresponse().status, route)
                            finally:
                                conn.close()
            finally:
                server.shutdown()
                worker.join()
