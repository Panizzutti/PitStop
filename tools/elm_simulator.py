"""Small local ELM327 simulator for PitStop's Android emulator tests.

No adapter or real car is involved. Keep this on loopback. Exit with Ctrl+C.
"""

import argparse
import math
import socketserver
from time import monotonic, sleep


def sensor_data(seconds):
    wave = (math.sin(seconds / 7) + 1) / 2
    rpm = round(850 + 1500 * wave)
    return {
        0x01: bytes([0x81, 0, 0, 0]),
        0x04: bytes([round(35 + 120 * wave)]),
        0x05: bytes([round(125 + 4 * wave)]),
        0x0C: (rpm * 4).to_bytes(2, "big"),
        0x0D: bytes([round(54 * wave)]),
        0x0F: bytes([64]),
        0x11: bytes([round(25 + 55 * wave)]),
        0x2F: bytes([183]),
        0x42: (13900).to_bytes(2, "big"),
        0x5C: bytes([132]),
        0x5E: round((1.1 + 4.1 * wave) * 20).to_bytes(2, "big"),
        0xA6: (840000 + int(seconds / 15)).to_bytes(4, "big"),
    }


# Synthetic stimuli for the optional 11-bit CAN profile. Only valid on loopback.
def grandland_frame(did, seconds):
    values = {
        "D526": (1600 + int(seconds / 15) % 40, 2),
        "D54A": (3328, 2),
        "D54B": (2304, 2),
        "D519": (3336, 2),
        "D520": (45, 2),
        "D525": (6400, 2),
        "D52F": (64, 2),
        "D52E": (8500 + int(seconds) % 80, 2),
        "D555": (8260 + int(seconds) % 70, 2),
        "D543": (6384, 2),
        "D521": (1, 1),
        "D528": (1, 1),
        "D49C": (84000 + int(seconds / 150), 4),
    }
    if did not in values:
        return "NO DATA"
    value, size = values[did]
    data = bytes.fromhex("62" + did) + value.to_bytes(size, "big")
    return f"688 {len(data):02X} " + data.hex(" ").upper()


def segmented(data):
    lines = [f"{len(data):03X}", "0: " + data[:6].hex(" ").upper()]
    for i in range(6, len(data), 7):
        lines.append(f"{1 + (i - 6) // 7}: " + data[i : i + 7].hex(" ").upper())
    return "\r".join(lines)


def departure(seconds):
    """Match the odometer sample, drive 9 km at 60 km/h, then park again."""
    tenths = min(90, max(0, int(seconds / 6)))
    hundredths = round(tenths * 0.6)  # 6 L/100 km
    return 853940 + tenths, 512500 + hundredths, 0 <= seconds < 540


def answer(command, elapsed, grandland=False, addressed=False, refuel=None, *,
           needs_session=False, opened=False, no_rate=False):
    if refuel is not None:
        grandland = True
        odo, liters, moving = departure(elapsed - refuel)
    if command == "ATZ":
        return "ELM327 v1.5 (PitStop simulator)"
    if command in {"ATE0", "ATL0", "ATS1", "ATH0", "ATSP0"}:
        return "OK"
    if command == "ATDPN":
        return "A6"
    if command in {"ATH1", "ATSH6A8", "ATCRA688", "ATAR", "ATSH7DF",
                   "ATFCSH6A8", "ATFCSD300000", "ATFCSM1", "ATFCSM0", "ATD0", "ATAT1", "ATAL", "ATST64"}:
        return "OK"
    if addressed:
        if grandland and command == "1003":
            return "688 06 50 03 00 32 01 F4"
        if grandland and needs_session and not opened and command.startswith("22"):
            return "688 03 7F 22 31"
        if command == "22D49C" and refuel is not None:
            return "688 07 62 D4 9C " + (odo // 10).to_bytes(4, "big").hex(" ").upper()
        if grandland and command.startswith("22"):
            return grandland_frame(command[2:], elapsed)
        return "NO DATA"
    if command == "0900":
        return "49 00 00 00 02 00" if grandland else "NO DATA"
    if command == "0917" and grandland:
        if refuel is None:
            odo = 840000 + int(elapsed / 15)
            liters = 512500 + int(elapsed / 12)
        distance = odo.to_bytes(4, "big")
        fuel = liters.to_bytes(4, "big")
        return segmented(bytes.fromhex("49 17 01 00 00 00 00") + distance + bytes(4) + fuel)
    if command == "03":
        return "43 01 04 20"  # One synthetic P0420.
    if not (command.startswith("01") and len(command) == 4):
        return "?"
    try:
        pid = int(command[2:], 16)
    except ValueError:
        return "?"
    data = sensor_data(elapsed)
    if refuel is not None:
        data[0x0C] = (7200 if moving else 0).to_bytes(2, "big")
        data[0x0D] = bytes([60 if moving else 0])
        data[0x5E] = (72 if moving else 0).to_bytes(2, "big")
        data[0x2F] = bytes([255 - round((liters - 512500) * 255 / 5300)])
    if no_rate:
        del data[0x5E]
    if grandland:
        # Omit 01 A6 so the app has to request the fallback odometer.
        del data[0xA6]
        data[0x78] = bytes.fromhex("07 13 88 12 C0 11 F8 00 00")
        data[0x7A] = bytes.fromhex("01 01 C2 00 00 00 00")
        data[0x7C] = bytes.fromhex("03 19 00 17 70 00 00 00 00")
        data[0x8B] = bytes.fromhex("73 00 99 00 F0 01 90")
    if pid in range(0, 0xA1, 0x20):
        # The last bit in each group indicates support for the next group.
        available = set(data) | set(range(0x20, 0xA1, 0x20))
        mask = sum(1 << (pid + 32 - n) for n in available if pid < n <= pid + 32)
        payload = mask.to_bytes(4, "big")
    elif pid in data:
        payload = data[pid]
    else:
        return "NO DATA"
    frame = bytes([0x41, pid]) + payload
    return segmented(frame) if len(frame) > 7 else frame.hex(" ").upper()


class Adapter(socketserver.BaseRequestHandler):
    def handle(self):
        started = monotonic()
        print("Client connected", flush=True)
        line = bytearray()
        addressed = False
        opened = False
        self.request.settimeout(360)
        try:
            while chunk := self.request.recv(128):
                for byte in chunk:
                    if byte in (10, 13):
                        if not line:
                            continue
                        command = line.decode("ascii").strip().upper()
                        line.clear()
                        if command == "ATSH6A8":
                            addressed = True
                        elif command in {"ATSH7DF", "ATZ"}:
                            addressed = False
                        reply = answer(
                            command, monotonic() - started, self.server.grandland,
                            addressed, self.server.refuel,
                            needs_session=self.server.needs_session, opened=opened,
                            no_rate=self.server.no_rate,
                        )
                        if command == "ATZ":
                            opened = False
                        if command == "1003" and reply.startswith("688 06 50 03"):
                            opened = True
                            print("Simulated diagnostic session opened", flush=True)
                        if self.server.latency_ms:
                            sleep(self.server.latency_ms / 1000)
                        if command == "22D526" and reply.startswith("688 "):
                            print("Simulated MD1CS003 soot response", flush=True)
                        self.request.sendall((reply + "\r>").encode("ascii"))
                        if command == "010C":
                            print("Simulated sensor sample", flush=True)
                    elif len(line) < 32:
                        line.append(byte)
                    else:
                        return
        except (OSError, UnicodeError):
            return
        finally:
            print("Disconnected", flush=True)


class LoopbackServer(socketserver.ThreadingTCPServer):
    daemon_threads = True
    allow_reuse_address = True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=35000)
    parser.add_argument(
        "--grandland", action="store_true", help="Enable synthetic DPF, DV5RC and OBFCM data"
    )
    parser.add_argument(
        "--refuel", type=int, nargs="?", const=240, metavar="SECONDS",
        help="Simulate a Grandland fill at 85,394 km, wait 240 seconds by default, then drive 9 km",
    )
    parser.add_argument("--needs-session", action="store_true",
                        help="Require a stationary extended session for simulated MD1 data")
    parser.add_argument("--no-rate", action="store_true",
                        help="Omit the fuel flow PID to exercise consumption estimates")
    parser.add_argument("--latency-ms", type=int, default=0,
                        help="Delay each ELM reply to simulate a slower adapter")
    args = parser.parse_args()
    if not 0 <= args.latency_ms <= 5000:
        parser.error("--latency-ms must be between 0 and 5000")
    if args.needs_session and args.refuel is None:
        args.refuel = 30
    if args.refuel is not None and args.refuel < 0:
        parser.error("--refuel requires a non-negative number of seconds")
    with LoopbackServer(("127.0.0.1", args.port), Adapter) as server:
        server.grandland = args.grandland
        server.refuel = args.refuel
        server.needs_session = args.needs_session
        server.no_rate = args.no_rate
        server.latency_ms = args.latency_ms
        if args.refuel is not None:
            print(f"Stationary for {args.refuel}s after connection, then a 9 km trip", flush=True)
        print(f"Android emulator address 10.0.2.2, port {args.port}", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
