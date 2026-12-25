#!/usr/bin/env python3
"""The check app's server: the published bundles, and the requests its Http screen makes (README.md).

  serve.py <build-dir> [--lan] [--bad-cert]   HTTPS on 127.0.0.1:8497 (Android, through `adb reverse`);
                                             --lan also plain HTTP on the address the iOS app was built for
  serve.py <build-dir> v1|v2                  which bundle the server offers (a running server picks it up)

--bad-cert presents a certificate the app does not trust. Stop the server to see the app offline.
"""
import argparse
import functools
import http.server
import os
import shutil
import ssl
import sys
import threading
import time
import urllib.parse
import zlib

PORT = 8497
MIB = 1024 * 1024
LETTERS = b"abcdefghijklmnopqrstuvwxyz0123456789"
# How long /api/slow waits unless the caller asks otherwise (?seconds=): longer than any limit of the hosts, which are at
# most 30 s without progress and 60 s for a whole call.
SLOW_SECONDS = 90


class Handler(http.server.SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def answer(self, body, headers=()):
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urllib.parse.urlsplit(self.path)
        if url.path == "/api/get":
            mib = urllib.parse.parse_qs(url.query).get("mib", ["1"])[0]
            if mib not in ("1", "5", "8", "10"):
                return self.send_error(400, "mib is 1, 5, 8 or 10")
            size = int(mib) * MIB
            body = (LETTERS * (size // len(LETTERS) + 1))[:size]
            return self.answer(body, [("x-crc32", "%08x" % zlib.crc32(body))])
        if url.path == "/api/hello":
            return self.answer(b"hello")
        if url.path == "/api/slow":
            seconds = urllib.parse.parse_qs(url.query).get("seconds", [str(SLOW_SECONDS)])[0]
            if not seconds.isdigit() or int(seconds) > 600:
                return self.send_error(400, "seconds is a whole number, at most 600")
            time.sleep(int(seconds))
            try:
                return self.answer(b"slow")
            except OSError:  # the caller gave up, as it should
                return None
        if url.path.startswith("/api/"):
            return self.send_error(404)
        return super().do_GET()

    def do_POST(self):
        if urllib.parse.urlsplit(self.path).path != "/api/post":
            return self.send_error(404)
        data = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        return self.answer(b"size=%d crc32=%08x" % (len(data), zlib.crc32(data)))


def server(address, handler):
    try:
        httpd = http.server.ThreadingHTTPServer((address, PORT), handler)
    except OSError as e:
        sys.exit("cannot listen on %s:%d (%s): is another server still running?" % (address, PORT, e.strerror))
    httpd.daemon_threads = True
    return httpd


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("build")
    parser.add_argument("bundle", nargs="?", choices=["v1", "v2"])
    parser.add_argument("--lan", action="store_true")
    parser.add_argument("--bad-cert", action="store_true")
    args = parser.parse_args()
    site = os.path.join(args.build, "site")
    index = os.path.join(site, "bundles", "index.json")
    if not os.path.isfile(index):
        sys.exit("no %s: run reference/checks/build.sh first" % index)
    if args.bundle:
        shutil.copyfile(os.path.join(args.build, "index.%s.json" % args.bundle), index + ".new")
        os.replace(index + ".new", index)
        print("the server now offers " + args.bundle)
        return
    handler = functools.partial(Handler, directory=site)
    tls = os.path.join(args.build, "tls-bad" if args.bad_cert else "tls")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(os.path.join(tls, "server.pem"), os.path.join(tls, "server.key"))
    secure = server("127.0.0.1", handler)
    secure.socket = context.wrap_socket(secure.socket, server_side=True)
    print("https://127.0.0.1:%d%s" % (PORT, "  (certificate the app does not trust)" if args.bad_cert else ""))
    if args.lan:
        address_file = os.path.join(args.build, "ios-server-host")
        if not os.path.isfile(address_file):
            sys.exit("no %s: run reference/checks/build.sh ios first" % address_file)
        with open(address_file) as f:
            address = f.read().strip()
        plain = server(address, handler)
        threading.Thread(target=plain.serve_forever, daemon=True).start()
        print("http://%s:%d  (for the iOS app; anyone on this network can read it)" % (address, PORT))
    sys.stdout.flush()
    try:
        secure.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
