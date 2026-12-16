import hashlib
import json
import tempfile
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
