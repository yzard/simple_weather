import unittest
import urllib.error
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import Mock, patch

from src.relay import public, server


class UpstreamTest(unittest.TestCase):
    def test_shared_radar_and_no_unrequested_alerts(self) -> None:
        radar = server.Upstream(2, 60, 60)
        with (
            patch.object(public, 'radar_timeline', radar),
            patch.object(public, 'latest_radar', return_value='123') as fetch,
            patch.object(public, 'alerts') as alerts,
            ThreadPoolExecutor(4) as pool,
        ):
            feeds = [public.Feed() for _ in range(6)]
            tasks = [pool.submit(public.refresh, feed, (0, n), False, True) for n, feed in enumerate(feeds)]
            for task in tasks:
                task.result()
            self.assertEqual(['123'] * len(feeds), [feed.radar for feed in feeds])
            fetch.assert_called_once_with()
            alerts.assert_not_called()

    def test_retry_after_for_all_locations_and_expiry(self) -> None:
        source = server.Upstream(2, 60, 10)
        limited = urllib.error.HTTPError('https://example.org', 429, 'busy', {'Retry-After': '90'}, None)
        request = Mock(side_effect=[limited, 'success', 'next'])
        with patch.object(server.time, 'monotonic', return_value=10) as clock:
            with self.assertRaises(urllib.error.HTTPError):
                source.read((1,), request)
            clock.return_value = 99
            with self.assertRaises(OSError):
                source.read((2,), request)
            clock.return_value = 100
            self.assertEqual('success', source.read((1,), request))
            self.assertEqual('success', source.read((1,), request))
            clock.return_value = 110
            self.assertEqual('next', source.read((1,), request))
            with self.assertRaises(OSError):
                source.read((3,), request)
            self.assertEqual(3, request.call_count)

    def test_retry_date(self) -> None:
        self.assertEqual(90, server.retry_delay('Thu, 01 Jan 1970 00:01:40 GMT', 10))
        self.assertEqual(60, server.retry_delay('invalid', 10))
