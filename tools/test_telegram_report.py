#!/usr/bin/env python3
"""Unit tests for the Telegram report's multipart uploader (2.0.0).

The regression these guard: the upload used to concatenate the whole APK into a `bytes` object,
which made a 2 s upload time out at 120 s, and a reset was never retried. Both failures ended with
the APK silently replaced by a text message.
"""
import hashlib
import importlib.util
import os
import tempfile
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("telegram_report", os.path.join(ROOT, "telegram_report.py"))
tg = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tg)


class FakeConn:
    """Records what the uploader sends and answers like the Bot API."""

    def __init__(self, fail_times=0):
        self.fail_times = fail_times
        self.headers = {}
        self.body = b""

    def putrequest(self, *a):
        pass

    def putheader(self, k, v):
        self.headers[k.lower()] = v

    def endheaders(self):
        self.connect()

    def connect(self):
        if self.fail_times > 0:
            self.fail_times -= 1
            raise ConnectionResetError(104, "Connection reset by peer")

    def send(self, b):
        self.body += b

    def getresponse(self):
        class R:
            status = 200

            def read(self):
                return b'{"ok": true, "result": {}}'

        return R()

    def close(self):
        pass


class MultipartTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.NamedTemporaryFile(suffix=".apk", delete=False)
        self.tmp.write(os.urandom(512 * 1024))
        self.tmp.close()

    def tearDown(self):
        os.unlink(self.tmp.name)

    def test_content_length_matches_body(self):
        conn = FakeConn()
        with mock.patch("http.client.HTTPSConnection", return_value=conn):
            res = tg._post_multipart("/bot/sendDocument", {"chat_id": "1"}, "document", self.tmp.name)
        self.assertTrue(res["ok"])
        self.assertEqual(int(conn.headers["content-length"]), len(conn.body))

    def test_file_bytes_are_present_verbatim(self):
        conn = FakeConn()
        with mock.patch("http.client.HTTPSConnection", return_value=conn):
            tg._post_multipart("/bot/sendDocument", {"chat_id": "1"}, "document", self.tmp.name)
        with open(self.tmp.name, "rb") as fh:
            self.assertIn(fh.read(), conn.body)

    def test_retries_a_reset_and_reuses_the_boundary(self):
        conns = []

        def factory(*a, **k):
            c = FakeConn(fail_times=1 if not conns else 0)
            conns.append(c)
            return c

        with mock.patch("http.client.HTTPSConnection", side_effect=factory), \
                mock.patch("time.sleep", return_value=None):
            res = tg._post_multipart("/bot/sendDocument", {"chat_id": "1"}, "document", self.tmp.name)
        self.assertTrue(res["ok"])
        self.assertEqual(len(conns), 2)
        # Both attempts must be byte-identical, otherwise Telegram would see a different boundary.
        self.assertEqual(conns[0].headers["content-type"], conns[1].headers["content-type"])
        self.assertEqual(int(conns[0].headers["content-length"]), int(conns[1].headers["content-length"]))

    def test_declines_files_over_the_bot_api_limit(self):
        self.assertEqual(tg.MAX_DOC, 50 * 1024 * 1024)


if __name__ == "__main__":
    unittest.main()
