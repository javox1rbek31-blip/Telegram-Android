#!/usr/bin/env python3
"""Check that the Mini App servers pass bytes through Railway's edge.
Reads the password from the APP_TOKEN env var and never prints it."""
import os, socket, ssl, sys, base64

TOKEN = os.environ.get("APP_TOKEN", "")
HOSTS = ["miniapp-server-1-production.up.railway.app", "miniapp-server-2-production.up.railway.app"]


def tunnel(host, target, token):
    raw = socket.create_connection((host, 443), timeout=20)
    s = ssl.create_default_context().wrap_socket(raw, server_hostname=host)
    key = base64.b64encode(os.urandom(16)).decode()
    s.sendall((f"GET /t HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
               f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n"
               f"Authorization: Bearer {token}\r\nX-Target: {target}\r\n\r\n").encode())
    head = b""
    while b"\r\n\r\n" not in head:
        b = s.recv(1)
        if not b:
            break
        head += b
    return s, head.split(b"\r\n")[0].decode(errors="replace")


def read_all(s, limit=200000):
    out = b""
    try:
        while len(out) < limit:
            b = s.recv(65536)
            if not b:
                break
            out += b
    except socket.timeout:
        pass
    return out


def inner_https(s, name):
    # TLS inside the tunnel's TLS: wrap_socket would bypass the outer layer, so use memory buffers.
    inc, out = ssl.MemoryBIO(), ssl.MemoryBIO()
    t = ssl.create_default_context().wrap_bio(inc, out, server_hostname=name)

    def flush():
        d = out.read()
        if d:
            s.sendall(d)

    def pump():
        d = s.recv(65536)
        if not d:
            inc.write_eof()
            return False
        inc.write(d)
        return True

    while True:
        try:
            t.do_handshake()
            break
        except ssl.SSLWantReadError:
            flush()
            if not pump():
                raise
    flush()
    t.write(b"GET / HTTP/1.1\r\nHost: " + name.encode() + b"\r\nConnection: close\r\n\r\n")
    flush()
    body = b""
    while len(body) < 200000:
        try:
            d = t.read(65536)
            if not d:
                break
            body += d
        except ssl.SSLWantReadError:
            if not pump():
                break
        except (ssl.SSLZeroReturnError, ssl.SSLEOFError):
            break
    return body


ok = True
for h in HOSTS:
    try:
        s, status = tunnel(h, "api.ipify.org:80", "wrong-password")
        print(h, "wrong password ->", status)
        if " 101 " in status:
            ok = False
        s.close()
        s, status = tunnel(h, "api.ipify.org:80", TOKEN)
        print(h, "http ->", status)
        if " 101 " not in status:
            ok = False
            continue
        s.sendall(b"GET / HTTP/1.1\r\nHost: api.ipify.org\r\nConnection: close\r\n\r\n")
        body = read_all(s).decode(errors="replace")
        print(h, "outbound IP:", body.split("\r\n\r\n", 1)[-1].strip()[:40])
        s.close()
        s, status = tunnel(h, "example.com:443", TOKEN)
        print(h, "https ->", status)
        if " 101 " not in status:
            ok = False
            continue
        body = inner_https(s, "example.com").decode(errors="replace")
        good = "Example Domain" in body
        print(h, "https page ok:", good)
        ok = ok and good
        s2, status = tunnel(h, "127.0.0.1:443", TOKEN)
        print(h, "private address ->", status)
        if " 101 " in status:
            ok = False
    except Exception as e:
        ok = False
        print(h, "error:", type(e).__name__, e)
print("RESULT", "OK" if ok else "FAIL")
sys.exit(0 if ok else 1)
