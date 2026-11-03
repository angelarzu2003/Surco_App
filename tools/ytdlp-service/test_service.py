"""Pruebas del servicio sin red ni yt-dlp real: python -m unittest test_service (desde esta carpeta)."""

import http.client
import json
import os
import socket
import subprocess
import threading
import time
import unittest
from http.server import ThreadingHTTPServer
from unittest import mock

import service

TOKEN = "token-de-prueba"
GOOD_ID = "dQw4w9WgXcQ"


class ServiceTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        os.environ["SONORA_TOKEN"] = TOKEN
        service.Handler.timeout = 1
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), service.Handler)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        service.FAILED_AUTH.calls.clear()
        service.LIMITER.calls.clear()

    def get(self, path, token=TOKEN):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_address[1], timeout=5)
        connection.request("GET", path, headers={"Authorization": f"Bearer {token}"})
        response = connection.getresponse()
        body = json.loads(response.read())
        header = response.getheader("Server")
        connection.close()
        return response.status, body, header

    def test_id_with_trailing_newline_is_rejected(self):
        with mock.patch.object(service, "resolve") as resolve:
            status, _, _ = self.get(f"/v1/resolve?id={GOOD_ID}%0A")
        self.assertEqual(status, 400)
        resolve.assert_not_called()

    def test_valid_id_still_resolves(self):
        with mock.patch.object(service, "resolve", return_value={"id": GOOD_ID, "formats": []}):
            status, body, _ = self.get(f"/v1/resolve?id={GOOD_ID}")
        self.assertEqual((status, body["id"]), (200, GOOD_ID))

    def test_non_numeric_limit_is_a_bad_request(self):
        with mock.patch.object(service, "search") as search:
            status, body, _ = self.get("/v1/search?q=hola&limit=abc")
        self.assertEqual((status, body["error"]), (400, "limit inválido"))
        search.assert_not_called()

    def test_limit_is_still_clamped(self):
        with mock.patch.object(service, "search", return_value={"items": []}) as search:
            self.get("/v1/search?q=hola&limit=9999")
            self.get("/v1/search?q=hola&limit=-3")
        self.assertEqual([call.args[1] for call in search.call_args_list], [service.MAX_LIMIT, 1])

    def test_ytdlp_errors_do_not_reach_the_client(self):
        failure = subprocess.CompletedProcess([], 1, "", "C:\\Users\\angel\\python.exe: ERROR https://x.test/a?sig=secreto")
        with mock.patch.object(service.subprocess, "run", return_value=failure), self.assertLogs(service.log, "WARNING") as logs:
            status, body, _ = self.get(f"/v1/resolve?id={GOOD_ID}")
        self.assertEqual((status, body), (502, {"error": "yt-dlp falló"}))
        self.assertNotIn("sig=secreto", "".join(logs.output))

    def test_repeated_bad_tokens_get_blocked_even_with_the_right_one(self):
        for _ in range(service.FAILED_AUTH_PER_MINUTE):
            self.assertEqual(self.get("/v1/health", token="malo")[0], 401)
        self.assertEqual(self.get("/v1/health", token="malo")[0], 429)
        self.assertEqual(self.get("/v1/health")[0], 429)

    def test_a_correct_token_does_not_use_up_attempts(self):
        with mock.patch.object(service, "ytdlp_version", return_value="1"):
            for _ in range(service.FAILED_AUTH_PER_MINUTE + 5):
                self.assertEqual(self.get("/v1/health")[0], 200)

    def test_the_python_version_is_not_announced(self):
        self.assertNotIn("Python", self.get("/v1/health", token="malo")[2])

    def test_idle_connections_are_closed(self):
        idle = socket.create_connection(self.server.server_address, timeout=5)
        started = time.monotonic()
        self.assertEqual(idle.recv(1), b"")
        self.assertLess(time.monotonic() - started, 4)
        idle.close()


if __name__ == "__main__":
    unittest.main()
