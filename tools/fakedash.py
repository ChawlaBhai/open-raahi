#!/usr/bin/env python3
"""A stand-in Tripper Dash for the bench: fakedash.py [folder] [--on ADDRESS] [--usb]
An emulator reaches it at bench@10.0.2.2. For a phone on the same Wi-Fi, give this computer's own
address with --on and type bench@<that address> in Raahi's Dash tab. It answers the handshake, saves the video to out.h264 and sends joystick presses written to the
file 'press' (one hex code per line, e.g. 0x13)."""
import argparse, os, socket, struct, subprocess, time, select

args = argparse.ArgumentParser(description=__doc__)
args.add_argument("folder", nargs="?", default=".")
args.add_argument("--on", default="127.0.0.1", metavar="ADDRESS", help="this computer's address on the Wi-Fi; only this computer and its emulators can reach it otherwise")
args.add_argument("--usb", action="store_true", help="packets come over USB, through UsbRelay")
args = args.parse_args()
out = args.folder
os.makedirs(out, exist_ok=True)
pem = os.path.join(out, "bench.pem")
subprocess.run(["openssl", "genrsa", "-out", pem, "2048"], check=True, capture_output=True)
mod = bytes.fromhex(subprocess.run(["openssl", "rsa", "-in", pem, "-noout", "-modulus"], check=True, capture_output=True, text=True).stdout.split("=")[1].strip())

def packet(key, value):
    return bytes(8) + struct.pack(">HH", key, len(value)) + value

def entries(d):
    p = 8
    while p + 4 <= len(d):
        key, n = struct.unpack(">HH", d[p:p + 4])
        if p + 4 + n > len(d): break
        yield key, d[p + 4:p + 4 + n]
        p += 4 + n

ctl = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
vid = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
if not args.usb:
    ctl.bind((args.on, 2000)); vid.bind((args.on, 5000)); vid.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4 << 20)
h264 = open(os.path.join(out, "out.h264"), "wb")
phone = None; accepted = False; beat = 0; fu = None; nals = 0; last = 0
press = os.path.join(out, "press")
# Over USB (--usb): UsbRelay on the phone carries the packets here through "adb reverse tcp:12099 tcp:12099".
usb = args.usb
link = None; buf = b""
if usb:
    srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(("127.0.0.1", 12099)); srv.listen(1)

def send(key, value):
    if usb:
        d = packet(key, value)
        if link: link.sendall(struct.pack(">BH", 0, len(d)) + d)
    elif phone: ctl.sendto(packet(key, value), (phone, 2002))
def say(s): print(time.strftime("%H:%M:%S"), s, flush=True)

pressed_at = 0.0   # for timing: when the last press went out

def video_packet(d):
    global fu, nals, pressed_at
    body = d[12:]
    if len(body) < 2: return
    # still pictures encode to a few hundred bytes; the first big one after a press is the answer to it
    if pressed_at and (len(body) > 900 and body[0] & 0x1F != 0x07): say("answered in %d ms" % ((time.time() - pressed_at) * 1000)); pressed_at = 0.0
    if body[0] & 0x1F == 28:
        start, end = body[1] & 0x80, body[1] & 0x40
        if start: fu = bytearray([(body[0] & 0xE0) | (body[1] & 0x1F)])
        if fu is not None:
            fu += body[2:]
            if end: h264.write(b"\x00\x00\x00\x01" + fu); nals += 1; fu = None
    else: h264.write(b"\x00\x00\x00\x01" + body); nals += 1
    h264.flush()

def control_packet(d):
    global accepted
    for key, v in entries(d):
        if key == 0x0804: send(0x0700, mod); send(0x0703, b"\x01\x00\x01")
        elif key == 0x0800: accepted = True; send(0x0701, b"\x01"); say("key received, accepted")

while True:
    watch = ([link or srv] if usb else [ctl, vid])
    for s in select.select(watch, [], [], 0.2)[0]:
        if usb:
            if s is srv: link, _ = srv.accept(); buf = b""; phone = "usb"; accepted = False; say("phone joined over USB"); continue
            got = link.recv(65536)
            if not got: link.close(); link = None; continue
            buf += got
            while len(buf) >= 3:
                kind, n = struct.unpack(">BH", buf[:3])
                if len(buf) < 3 + n: break
                (control_packet if kind == 0 else video_packet)(buf[3:3 + n]); buf = buf[3 + n:]
            continue
        d, a = s.recvfrom(65535)
        if s is ctl:
            if phone != a[0]: phone = a[0]; accepted = False; say("phone joined")
            control_packet(d)
        else: video_packet(d)
    now = time.time()
    if now - last > 1:
        last = now; beat = (beat + 1) & 0xFF; send(0x0101, bytes([0, 0, 0, 0, beat]))
        open(os.path.join(out, "count"), "w").write(str(nals))
    if os.path.exists(press):
        for code in open(press).read().split(): send(0x0900, bytes([int(code, 16)])); say("pressed " + code); pressed_at = time.time()
        os.remove(press)
