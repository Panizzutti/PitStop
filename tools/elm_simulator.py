"""Small local ELM327 simulator for PitStop's Android emulator tests.

No adapter or real car is involved. Keep this on loopback. Exit with Ctrl+C.
"""

import argparse
import math
import socketserver
from time import monotonic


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


def answer(command, elapsed):
    if command == "ATZ":
        return "ELM327 v1.5 (PitStop simulator)"
    if command in {"ATE0", "ATL0", "ATS1", "ATH0", "ATSP0"}:
        return "OK"
    if command == "03":
        return "43 01 04 20"  # One synthetic P0420.
    if not (command.startswith("01") and len(command) == 4):
        return "?"
    try:
        pid = int(command[2:], 16)
    except ValueError:
        return "?"
    data = sensor_data(elapsed)
    if pid in range(0, 0xA1, 0x20):
        # The last bit in each group indicates support for the next group.
        available = set(data) | set(range(0x20, 0xA1, 0x20))
        mask = sum(1 << (pid + 32 - n) for n in available if pid < n <= pid + 32)
        payload = mask.to_bytes(4, "big")
    elif pid in data:
        payload = data[pid]
    else:
        return "NO DATA"
    return (bytes([0x41, pid]) + payload).hex(" ").upper()


class Adapter(socketserver.BaseRequestHandler):
    def handle(self):
        started = monotonic()
        self.request.settimeout(90)
        print("Client connected", flush=True)
        line = bytearray()
        try:
            while chunk := self.request.recv(128):
                for byte in chunk:
                    if byte in (10, 13):
                        if not line:
                            continue
                        command = line.decode("ascii").strip().upper()
                        line.clear()
                        reply = answer(command, monotonic() - started)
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


class LoopbackServer(socketserver.TCPServer):
    allow_reuse_address = True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=35000)
    args = parser.parse_args()
    with LoopbackServer(("127.0.0.1", args.port), Adapter) as server:
        print(f"Android emulator address 10.0.2.2, port {args.port}", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
