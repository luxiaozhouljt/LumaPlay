"""Check loopback VOD or live-only subscriptions on a dedicated English release AVD."""

import argparse
from contextlib import ExitStack
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import sys
from threading import Event, Thread

sys.dont_write_bytecode = True
from release_home import RELEASE, verify_install
from smoke import Device, MAIN, PACKAGE, ROOT
from verify import require

ID = RELEASE + ":id/"
EMPTY = "No subscriptions yet"
WELCOME = "Play your videos"
LIVE_ONLY = "This subscription only offers live TV"
LIVE_ORIGIN = "http://127.0.0.1:19872"


class Fixture(BaseHTTPRequestHandler):
    def do_GET(self):
        path = self.path.partition("?")[0]
        if path not in ("/config/a", "/config/b", "/api/a", "/api/b", "/trial", "/demo"):
            self.send_error(404)
            return
        self.server.events.append(path)
        key = path[-1]
        if path == "/demo":
            self.server.media_requested.set()
            media = (ROOT / "app/src/main/res/raw/moonrise.mp4").read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "video/mp4")
            self.send_header("Content-Length", str(len(media)))
            self.end_headers()
            try:
                self.wfile.write(media)
            except (ConnectionResetError, BrokenPipeError, ConnectionAbortedError):
                pass  # The player may close the stream when leaving Live.
            return
        if path == "/trial":
            data = {"lives": [{"group": "Local", "channels": [
                {"name": "Trial", "urls": [self.server.origin + "/demo"]}]}]}
        elif path.startswith("/config/"):
            data = {"sites": [{"key": "shared", "type": 1, "name": "Site-" + key.upper(),
                               "api": self.server.origin + "/api/" + key}]}
        else:
            data = {"class": [{"type_id": "1", "type_name": "Cat-" + key.upper()}], "list": []}
        body = json.dumps(data).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass  # Record only known synthetic paths.


def labels(d):
    return [value for node in d.tree.iter("node") if node.get("package") == RELEASE
            for value in (node.get("text"), node.get("content-desc")) if value]


def start(d):
    result = d.read("shell", "am", "start", "-W", "-S", "-f", "0x10008000", "-n",
                    MAIN.replace(PACKAGE, RELEASE))
    require("Status: ok" in result, "Release launch failed")


def add(d, url, active):
    d.tap("Add")
    checkbox = d.wait(ID + "cb_check")
    require(checkbox.get("checked") == "true", "Expected the use checkbox to default to checked")
    if not active:
        d.tap_node(checkbox, "Save without enabling")
        d.wait(ID + "cb_check", lambda n: n.get("checked") == "false")
    d.tap(ID + "et_url")
    d.run("shell", "input", "text", url)
    d.tap(ID + "btn_confirm")


def trust(d, server, key, accept=True):
    stage = ("approve-" if accept else "cancel-") + key
    d.capture(stage, "Use this subscription?")
    text = "\n".join(labels(d))
    require("Configuration from " + server.origin in text and "/config" not in text,
            "Trust prompt must show only the expected origin")
    require("/config/" + key in server.events and "/api/" + key not in server.events,
            "Submitting a URL should fetch its configuration but not run the site before approval")
    server.events.append(stage)
    d.tap("Trust and use" if accept else "android:id/button2")


def home(d, server, key, stage, since):
    d.capture(stage, "Cat-" + key.upper())
    shown = set(labels(d))
    other = "B" if key == "a" else "A"
    require("Site-" + key.upper() in shown and not {"Site-" + other, "Cat-" + other} & shown,
            "Home mixed the two subscriptions")
    require("/api/" + key in server.events[since:], "Home did not request the expected VOD API")
    d.tap("Me")
    d.tap("Subscriptions")


def delete_first(d, number, warning):
    # Reopening Subscriptions puts the selected row first. Verify its name before confirming.
    d.tap("Delete")
    d.capture("delete-" + str(number), "Delete subscription")
    message = f"Delete “Subscription {number}”?"
    if warning:
        message += "\n\nThis will leave no active subscription. You can choose another one later."
    require(any(label.split() == message.split() for label in labels(d)),
            "Unexpected deletion target or fallback warning")
    d.tap("Confirm")


def exercise(d, server):
    a, b = (server.origin + "/config/" + key for key in "ab")
    add(d, a, True)
    trust(d, server, "a")
    d.wait("In use")
    before = len(server.events)
    d.back()
    home(d, server, "a", "home-a", before)

    d.wait(a)
    add(d, b, False)
    d.wait("Delete")
    d.tap("Subscription 2")
    trust(d, server, "b", accept=False)
    d.capture("cancelled", b)
    require(labels(d).count("In use") == 1, "Expected one active subscription after cancellation")
    before = len(server.events)
    start(d)
    home(d, server, "a", "restart-a", before)

    d.tap("Subscription 2")
    trust(d, server, "b")
    d.capture("switched", b)
    before = len(server.events)
    d.back()
    home(d, server, "b", "home-b", before)
    d.wait(b)
    require(a in labels(d) and labels(d).count("In use") == 1, "Expected both fixtures and one selection")
    before = len(server.events)
    delete_first(d, 2, True)
    d.capture("inactive-a", a)
    require("In use" not in labels(d) and b not in labels(d), "Deletion activated a fallback")
    d.back()
    d.capture("no-fallback", WELCOME)
    start(d)
    d.wait(WELCOME)
    d.tap("Add subscription")
    d.capture("restart-inactive", a)
    require("In use" not in labels(d) and not server.events[before:], "Unexpected automatic activation")
    delete_first(d, 1, False)
    d.capture("empty", EMPTY)


def live_only(d, server, upgrading):
    # The RC1 regression left this exact synthetic subscription active on the test AVD.
    url = LIVE_ORIGIN + "/trial"
    if not upgrading:
        add(d, url, True)
        d.capture("live-confirm", "Use this subscription?")
        prompt = "\n".join(labels(d))
        require("Configuration from " + LIVE_ORIGIN in prompt and "/trial" not in prompt,
                "Live confirmation must only show the origin")
        d.tap("Trust and use")
        d.wait("In use")
        d.back()
    d.capture("live-home", LIVE_ONLY)
    require("Search" not in labels(d) and "Open Live TV" in labels(d), "Unexpected VOD controls")
    d.tap("Open Live TV")
    d.capture("live-list", "Trial")
    require(not server.media_requested.is_set(), "Live tab started playback before a channel was chosen")
    d.tap("Trial")
    require(server.media_requested.wait(25), "Live tab did not request the configured channel")
    d.capture("live-tab", "Home")
    d.tap("Home")
    d.wait(LIVE_ONLY)
    start(d)
    d.capture("live-restart", LIVE_ONLY)
    d.tap("Subscriptions")
    d.wait(url)
    require(labels(d).count("Delete") == 1 and "In use" in labels(d), "Expected only the live fixture")
    delete_first(d, 1, False)
    d.wait(EMPTY)
    d.back()
    d.capture("live-removed", WELCOME)


def check(d, case):
    d.ui_package = RELEASE
    version, digest = verify_install(d)
    d.output.mkdir(parents=True, exist_ok=False)
    print("Evidence", d.output, flush=True)
    with ExitStack() as cleanup:
        server = cleanup.enter_context(ThreadingHTTPServer(("127.0.0.1", 0), Fixture))
        server.origin = f"http://127.0.0.1:{server.server_port}" if case == "vod" else LIVE_ORIGIN
        server.events = []
        server.media_requested = Event()
        cleanup.callback(d.run, "shell", "am", "force-stop", RELEASE)
        port = "tcp:" + server.origin.rsplit(":", 1)[1]
        d.run("reverse", "--no-rebind", port, f"tcp:{server.server_port}")
        cleanup.callback(d.run, "reverse", "--remove", port)
        Thread(target=server.serve_forever, daemon=True).start()
        cleanup.callback(server.shutdown)
        try:
            start(d)
            if case != "live-upgrade":
                d.wait(WELCOME)
                d.tap("Add subscription")
                d.wait(EMPTY)
            if case == "vod":
                exercise(d, server)
            else:
                live_only(d, server, case == "live-upgrade")
            server.events.append("PASS")
        finally:
            (d.output / "subscriptions.txt").write_text(
                f"{version} SHA-256 {digest}\n{case}\n" + "\n".join(server.events) + "\n", encoding="utf-8")
    print("PASS release subscriptions", version)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--case", choices=("vod", "live", "live-upgrade"), default="vod",
                        help="live-upgrade requires the dedicated RC1 /trial fixture. Other cases start empty.")
    args = parser.parse_args()
    check(Device(args), args.case)
