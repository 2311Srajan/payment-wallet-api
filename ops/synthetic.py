"""Synthetic monitoring: acts like a customer every 5 seconds and exposes the result to Prometheus.

A health check only says that the process is up. This tops up a wallet, repeats the same request as a
phone with a bad connection would, and checks that the money arrived exactly once.
"""
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer

import wallet

EVERY_SECONDS = 5
state = {"success": 0, "seconds": 0.0, "runs": 0, "failures": 0}
account = {}


def journey():
    if not account:
        new = {"wallet": wallet.new_wallet("synthetic-monitor"), "card": wallet.new_card()}
        account.update(new)
    before = wallet.balance(account["wallet"])
    key = str(uuid.uuid4())
    wallet.top_up(account["wallet"], account["card"], 100, key)
    wallet.top_up(account["wallet"], account["card"], 100, key)
    gained = wallet.balance(account["wallet"]) - before
    if gained != 100:
        raise AssertionError(f"expected +100 paise, got {gained}")


def loop():
    while True:
        start = time.monotonic()
        try:
            journey()
            state["success"] = 1
        except Exception as error:  # Any failure counts as "the customer is stuck".
            print("journey failed:", error)
            state["success"] = 0
            state["failures"] += 1
            if isinstance(error, wallet.ApiError) and error.status in (404, 422):
                account.clear()  # The test wallet is gone, for example after a restore.
        state["seconds"] = time.monotonic() - start
        state["runs"] += 1
        time.sleep(EVERY_SECONDS)


class Metrics(BaseHTTPRequestHandler):
    def do_GET(self):
        body = (
            "# TYPE synthetic_journey_success gauge\n"
            f"synthetic_journey_success {state['success']}\n"
            "# TYPE synthetic_journey_seconds gauge\n"
            f"synthetic_journey_seconds {state['seconds']:.4f}\n"
            "# TYPE synthetic_journey_runs_total counter\n"
            f"synthetic_journey_runs_total {state['runs']}\n"
            "# TYPE synthetic_journey_failures_total counter\n"
            f"synthetic_journey_failures_total {state['failures']}\n"
        ).encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; version=0.0.4")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    threading.Thread(target=loop, daemon=True).start()
    HTTPServer(("", 9100), Metrics).serve_forever()
