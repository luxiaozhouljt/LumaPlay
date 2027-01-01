"""Verify native modules, background downloads and optional RTMP playback on a dedicated AVD."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager, ExitStack
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time

sys.dont_write_bytecode = True
from smoke import Device, PACKAGE, ROOT

TEST_ID = PACKAGE + ".test"
RUNNER = TEST_ID + "/com.github.tvbox.osc.verification.DeviceChecks"
SAMPLE = ROOT / "app/src/androidTest/assets/offline-sample.mp4"
DEVICE_PORT = "tcp:19358"


def verify_suite(device, name, page_size):
    args = ["shell", "am", "instrument", "-w", "-r", "-e", "suite", name, RUNNER]
    # The network case also waits for host UI inspection while the emulator is offline.
    if name == "network":
        # The host follows instrumentation status messages while the HTTP response stays open.
        evidence = device.output / "network.txt"
        with evidence.open("wb") as log:
            subprocess.run([*device.command, *args], stdout=log, check=True, timeout=240)
        output = evidence.read_bytes()
    else:
        output = subprocess.check_output([*device.command, *args], timeout=150 if name == "live" else 90)
    output = output.decode("utf-8").replace("\r", "").strip()
    (device.output / f"{name}.txt").write_text(output + "\n", encoding="utf-8")
    print(output, flush=True)
    expected = {"INSTRUMENTATION_CODE: -1", f"INSTRUMENTATION_RESULT: passed={name}",
                f"INSTRUMENTATION_RESULT: process_page_size={page_size}"}
    if not expected.issubset(output.splitlines()):
        raise SystemExit(f"Failed {name}. Inspect {device.output}")


NETWORK_LABELS = {
    "Waiting for a connection": ("Network recovery", "Episode 1", "Episode 2", "Pause",
                                 "Paused", "Resume", "Remove downloads", "Cancel"),
    "等待网络连接": ("网络恢复测试", "第 1 集", "第 2 集", "暂停", "已暂停", "继续", "删除缓存", "取消"),
}


def network_rows(device, capture):
    """Check each state and action on its own row, including after cancelling deletion."""
    state_id = PACKAGE + ":id/tvEpState"
    wait = device.wait(state_id, lambda n: n.get("text") in NETWORK_LABELS).get("text")
    series, first, second, pause, paused, resume, title, cancel = NETWORK_LABELS[wait]
    device.capture(capture, wait)
    nodes = [n for n in device.tree.iter("node") if n.get("package") == PACKAGE]
    if not any(n.get("text") == series or n.get("text", "").startswith(series + " · ") for n in nodes):
        raise RuntimeError("Expected the synthetic download group")
    names = [n for n in nodes if n.get("resource-id") == PACKAGE + ":id/tvEpName"]
    if [n.get("text") for n in names] != [first, second]:
        raise RuntimeError("Expected both synthetic episodes in order")
    for name, state, action in ((first, wait, pause), (second, paused, resume)):
        for row in nodes:
            fields = [n for n in row.iter("node") if n.get("resource-id") == PACKAGE + ":id/tvEpName"]
            if len(fields) != 1 or fields[0].get("text") != name:
                continue
            labels = {n.get("resource-id"): n.get("text") for n in row.iter("node")}
            if labels.get(state_id) == state and labels.get(PACKAGE + ":id/btnAction") == action:
                break
        else:
            raise RuntimeError(f"{name} must show {state} and {action}")
    return names[1], title, cancel


def network_recovery(device, page_size, avd):
    """An opt-in system network change, confined to the selected disposable emulator."""
    toggle = ("shell", "cmd", "connectivity", "airplane-mode")

    def check_target():
        if not avd or not re.fullmatch(r"emulator-\d+", device.command[-1]):
            raise RuntimeError("Network checks require the explicitly named test emulator")
        # Device already verified the emulator console name. Recheck the running
        # guest before every toggle without waiting for another console handshake.
        identity = device.read("shell", "getprop ro.hardware; getprop ro.boot.qemu.avd_name; "
                               "getprop ro.kernel.qemu.avd_name").splitlines()
        if not identity or identity[0] not in {"goldfish", "ranchu"} or avd not in identity[1:]:
            raise RuntimeError("Network checks require the explicitly named test emulator")

    def airplane(enabled):
        check_target()
        device.run(*toggle, "enable" if enabled else "disable")
        if device.read(*toggle) != ("enabled" if enabled else "disabled"):
            raise RuntimeError("Check the test emulator's airplane mode")

    def wait_phase(phase, seconds):
        log = device.output / "network.txt"
        marker = f"INSTRUMENTATION_STATUS: network={phase}".encode()
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            if result.done():
                result.result()
                break
            if log.exists() and marker in log.read_bytes().splitlines():
                return
            time.sleep(.15)
        raise RuntimeError(f"Missing network phase {phase}. Inspect {log}")

    check_target()
    if device.api < 30 or device.read(*toggle) != "disabled":
        raise SystemExit("Use an API 30+ test emulator with airplane mode initially off")
    with ThreadPoolExecutor(max_workers=1) as worker:
        try:
            airplane(True)
            result = worker.submit(verify_suite, device, "network", page_size)
            wait_phase("offline", 40)
            row, title, cancel = network_rows(device, "network-wait")
            x0, y0, x1, y1 = map(int, re.findall(r"\d+", row.get("bounds")))
            xy = str((x0+x1)//2), str((y0+y1)//2)
            device.run("shell", "input", "swipe", *xy, *xy, "850")
            device.capture("network-delete", title)
            if not any(row.get("text") in n.get("text", "") for n in device.tree.iter("node")
                       if n.get("resource-id") == "android:id/message"):
                raise RuntimeError("Delete dialog did not target the paused episode")
            device.tap("android:id/button2", lambda n: n.get("text", "").casefold() == cancel.casefold()
                       and n.get("package") == PACKAGE)
            network_rows(device, "network-cancelled")
            airplane(False)
            wait_phase("partial", 35)
            airplane(True)
            wait_phase("disconnected", 40)
            wait_phase("interrupted", 15)
            network_rows(device, "network-interrupted")
        finally:
            airplane(False)
        result.result()


@contextmanager
def child(command, log, cwd):
    flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith(("MTX_", "RTSP_"))}
    with log.open("wb") as destination:
        process = subprocess.Popen(command, stdout=destination, stderr=subprocess.STDOUT,
                                   stdin=subprocess.DEVNULL, cwd=cwd, env=env, creationflags=flags)
        try:
            yield process
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def wait_until(process, log, text):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline and process.poll() is None:
        if text in log.read_text(encoding="utf-8", errors="replace"):
            return
        time.sleep(.2)
    raise RuntimeError(f"Local fixture didn't start. See {log}")


@contextmanager
def local_stream(device, mediamtx, ffmpeg):
    # Only serve a generated silent pattern on loopback. Never replace another adb mapping.
    with socket.socket() as reserved:
        reserved.bind(("127.0.0.1", 0))
        address = f"127.0.0.1:{reserved.getsockname()[1]}"
    with tempfile.TemporaryDirectory() as temp, ExitStack() as cleanup:
        config = Path(temp) / "mediamtx.yml"
        config.write_text(f"""logDestinations: [stdout]
rtmp: true
rtmpAddress: {address}
rtsp: false
webrtc: false
srt: false
hls: false
moq: false
api: false
metrics: false
pprof: false
playback: false
ui: false
paths:
  luma/test:
""", encoding="utf-8")
        log = device.output / "server.log"
        server = cleanup.enter_context(child([mediamtx, config], log, temp))
        wait_until(server, log, address)
        command = [ffmpeg, "-nostdin", "-loglevel", "error", "-re", "-stream_loop", "-1",
                   "-i", SAMPLE, "-an", "-vf", "scale=320:180", "-c:v", "libx264",
                   "-threads", "1", "-preset", "ultrafast", "-tune", "zerolatency", "-g", "12",
                   "-f", "flv", f"rtmp://{address}/luma/test"]
        publisher = cleanup.enter_context(child(command, device.output / "publisher.log", temp))
        wait_until(publisher, log, "publishing")
        device.run("reverse", "--no-rebind", DEVICE_PORT, f"tcp:{address.split(':')[1]}")
        cleanup.callback(device.run, "reverse", "--remove", DEVICE_PORT)
        yield


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--require-16k", action="store_true")
    parser.add_argument("--backup", action="store_true", help="Exercise backup and recovery on an empty disposable AVD")
    parser.add_argument("--network-recovery", action="store_true",
                        help="Temporarily toggle airplane mode on a dedicated empty API 30+ emulator")
    parser.add_argument("--playback", action="store_true",
                        help="Test history and pause on an empty emulator with no prior viewing records")
    parser.add_argument("--live", action="store_true",
                        help="Also check channel failover and tab switching with a local RTMP stream")
    parser.add_argument("--mediamtx", help="MediaMTX 1.23.0 executable for the optional RTMP check")
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    if args.live and not args.mediamtx:
        parser.error("--live requires --mediamtx and --ffmpeg")
    if args.mediamtx and not (shutil.which(args.mediamtx) and shutil.which(args.ffmpeg)):
        parser.error("Pass paths to MediaMTX and FFmpeg")
    device = Device(args)
    device.doctor()
    page_size = int(device.read("shell", "getconf", "PAGE_SIZE"))
    if args.require_16k and page_size != 16384:
        raise SystemExit("This emulator does not use 16 KiB pages")
    directory = ROOT / "app/build/outputs/apk/androidTest/debug"
    meta = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    if meta["applicationId"] != TEST_ID or meta["variantName"] != "debugAndroidTest":
        raise SystemExit("Unexpected test application")
    apk = directory / meta["elements"][0]["outputFile"]
    device.output.mkdir(parents=True, exist_ok=False)
    (device.output / "device.txt").write_text(
        f"{args.avd} API {device.api} PAGE_SIZE={page_size}\n{PACKAGE} SHA-256 {device.digest}\n",
        encoding="utf-8",
    )
    print(f"Evidence {device.output}, page size {page_size}", flush=True)
    print(device.read("install", "-r", "--no-streaming", str(apk)))
    verify_suite(device, "native", page_size)
    if args.backup:
        verify_suite(device, "backup", page_size)
    verify_suite(device, "offline", page_size)
    if args.playback:
        verify_suite(device, "playback", page_size)
    if args.network_recovery:
        network_recovery(device, page_size, args.avd)
    if args.mediamtx:
        with local_stream(device, str(Path(shutil.which(args.mediamtx)).resolve()),
                          str(Path(shutil.which(args.ffmpeg)).resolve())):
            verify_suite(device, "stream", page_size)
            if args.live:
                verify_suite(device, "live", page_size)
    else:
        print("RTMP not tested. Pass --mediamtx and --ffmpeg for live playback.")


if __name__ == "__main__":
    main()
