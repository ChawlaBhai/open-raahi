#!/usr/bin/env python3
"""Ride a made-up route inside an Android emulator, so rides can be tested at a desk.

    python3 tools/ride_sim.py emulator-5554                 # city ride, about 6 minutes
    python3 tools/ride_sim.py emulator-5554 -s highway
    python3 tools/ride_sim.py emulator-5554 -s all --speed 4   # 4x faster in real time
    python3 tools/ride_sim.py x --dry-run                   # print the commands only

Open Raahi on the emulator, press KICK START, then run this. At the end it prints what
really happened, to compare with the numbers on the screen.

Only for emulators: `adb emu` talks to the emulator console and does nothing on a phone.
The emulator decides the reported accuracy itself. During a "tunnel" nothing is sent; some
emulator images keep repeating the last position meanwhile, which looks like standing still.
With --speed above 1 the app sees the bike going that many times faster (top and average
speed scale with it; distance does not).
"""
import argparse
import math
import random
import subprocess
import sys
import time

LAT, LON, ALT = 12.9716, 77.5946, 900.0      # a city centre; the route is invented
M_PER_DEG = 111_195.0
KNOTS = 1.943844                             # geo fix takes speed in knots


def ramp(a, b, secs):
    return [a + (b - a) * (i + 1) / secs for i in range(secs)]


def cruise(secs, v):
    return [v + 0.4 * math.sin(i / 7) for i in range(secs)]


# each leg: (kind, speeds in m/s, one a second). kind "tunnel" sends nothing.
def city():
    legs = [("ride", [0.0] * 10)]
    for _ in range(5):
        legs += [("ride", ramp(0, 11, 7) + cruise(30, 11) + ramp(11, 0, 5)), ("stop", [0.0] * 25)]
    return legs


def highway():
    return [("ride", [0.0] * 10 + ramp(0, 25, 20) + cruise(300, 25) + ramp(25, 0, 12)), ("stop", [0.0] * 15)]


def tunnel():
    return [("ride", ramp(0, 18, 12) + cruise(60, 18)), ("tunnel", cruise(60, 18)),
            ("ride", cruise(60, 18) + ramp(18, 0, 10)), ("stop", [0.0] * 15)]


def parked():
    return [("stop", [0.0] * 180)]


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("serial", help="emulator serial, e.g. emulator-5554")
    p.add_argument("-s", "--scenario", default="city", choices=["city", "highway", "tunnel", "parked", "all"])
    p.add_argument("--speed", type=float, default=1.0, help="play faster than real time")
    p.add_argument("--noise", type=float, default=2.0, help="position wander in metres")
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--dry-run", action="store_true")
    a = p.parse_args()
    if not a.dry_run and not a.serial.startswith("emulator-"):
        sys.exit("This only works with an emulator (serial like emulator-5554).")

    names = ["city", "tunnel", "highway", "parked"] if a.scenario == "all" else [a.scenario]
    legs = [leg for n in names for leg in globals()[n]()]
    r = random.Random(a.seed)
    x = y = ex = ey = dist = 0.0
    moving = top = 0.0
    heading = 0.6
    step = 0
    keep = math.exp(-1 / 30)
    due = time.monotonic()
    for kind, speeds in legs:
        for v in speeds:
            step += 1
            if step % 90 == 0 and v > 0:
                heading += 0.5
            x += v * math.sin(heading)
            y += v * math.cos(heading)
            dist += v
            top = max(top, v)
            if v > 0.9:
                moving += 1
            ex = ex * keep + r.gauss(0, a.noise) * math.sqrt(1 - keep * keep)
            ey = ey * keep + r.gauss(0, a.noise) * math.sqrt(1 - keep * keep)
            if kind != "tunnel":
                lat = LAT + (y + ey) / M_PER_DEG
                lon = LON + (x + ex) / (M_PER_DEG * math.cos(math.radians(LAT)))
                cmd = ["adb", "-s", a.serial, "emu", "geo", "fix", f"{lon:.7f}", f"{lat:.7f}",
                       f"{ALT + r.gauss(0, 2):.1f}", "10", f"{v * a.speed * KNOTS:.2f}"]
                if a.dry_run:
                    print(" ".join(cmd))
                else:
                    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL)
            if step % 10 == 0:
                print(f"t={step:4d}s {kind:6s} {v * a.speed * 3.6:5.1f} km/h  {dist / 1000:6.2f} km", file=sys.stderr)
            if not a.dry_run:
                due += 1 / a.speed
                time.sleep(max(0.0, due - time.monotonic()))

    avg = dist / moving * 3.6 * a.speed if moving else 0.0
    print(f"\nWhat really happened: {dist / 1000:.2f} km, moving {int(moving / a.speed) // 60}m {int(moving / a.speed) % 60:02d}s, "
          f"top {top * a.speed * 3.6:.0f} km/h, average {avg:.0f} km/h, climb 0 m", file=sys.stderr)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
