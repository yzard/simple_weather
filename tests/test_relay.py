"""Verify the real HTTP handler with controlled bulletin changes."""
import http.client
import threading
import unittest
from unittest.mock import patch

from src.relay import server


class StreamTest(unittest.TestCase):
    def setUp(self):
        httpd = server.ThreadingHTTPServer(("127.0.0.1", 0), server.Stream)
        worker = threading.Thread(target=httpd.serve_forever, daemon=True)
        worker.start()
        self.addCleanup(httpd.server_close)
        self.addCleanup(httpd.shutdown)
        self.client = http.client.HTTPConnection(*httpd.server_address, timeout=3)
        self.addCleanup(self.client.close)

    def test_reject_invalid_location(self):
        self.client.request("GET", "/watch/nan,116")
        self.assertEqual(400, self.client.getresponse().status)

    def test_first_changed_cancelled(self):
        results = [[], [], ["one"], ["one"], ["one", "two"], [], OSError()]
        with patch.object(server, "alerts", side_effect=results) as data, patch.object(
            server.time, "sleep", return_value=None
        ):
            self.client.request("GET", "/watch/39.9,116.4")
            response = self.client.getresponse()
            self.assertEqual(200, response.status)
            body = response.read()
            self.assertEqual(4, body.count(b"data: refresh"))
            self.assertEqual(18, body.count(b": alive"))
            data.assert_called_with(39.9, 116.4)


if __name__ == "__main__":
    unittest.main()
