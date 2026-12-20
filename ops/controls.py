"""Operational control checks against the running stack. Exit code 1 if any control fails.

These follow the ideas behind common card-data rules. They are not an audit and prove no certification.
"""
import json
import subprocess
import sys
import urllib.error
import urllib.request

import wallet
from drill import COMPOSE, RESULTS, money, sql


def status(url):
    try:
        with urllib.request.urlopen(url, timeout=5) as response:
            return response.status
    except urllib.error.HTTPError as error:
        return error.code


def rows_containing(text):
    """Looks for a value in every column of every table."""
    tables = sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'").split()
    return sum(int(sql(f'SELECT count(*) FROM "{t}" x WHERE x::text LIKE \'%{text}%\'')) for t in tables)


def api_user():
    return subprocess.run([*COMPOSE, "exec", "-T", "api", "id", "-u"], check=True, text=True, capture_output=True).stdout.strip()


def rejected_attempts_are_logged():
    poor, other = wallet.new_wallet("control"), wallet.new_wallet("control")
    try:
        wallet.transfer(poor, other, 100)
        return False  # An empty wallet must not be able to pay.
    except wallet.ApiError:
        events = wallet.call("GET", f"/api/audit?walletId={poor}")
        return any(e["outcome"] == "REJECTED" for e in events)


CONTROLS = [
    ("C1", "No full card number in any table", lambda: wallet.new_card() and rows_containing(wallet.TEST_CARD) == 0),
    ("C2", "No column that could hold a CVV", lambda: sql(
        "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' AND column_name ~* 'cvv|cvc'") == "0"),
    ("C3", "Rejected payments are in the audit log", rejected_attempts_are_logged),
    ("C4", "Balances match the ledger, none negative", lambda: money()[1:] == [0, 0, 0]),
    ("C5", "Metrics are not served on the public port", lambda: status("http://localhost:8081/actuator/prometheus") != 200),
    ("C6", "Environment and heap dump endpoints are off", lambda: all(
        status(f"http://localhost:8082/actuator/{name}") == 404 for name in ("env", "heapdump"))),
    ("C7", "The API does not run as root", lambda: api_user() != "0"),
]

if __name__ == "__main__":
    RESULTS.mkdir(exist_ok=True)
    report = []
    for code, name, check in CONTROLS:
        try:
            passed = bool(check())
        except Exception as error:
            passed, name = False, f"{name} ({type(error).__name__}: {error})"
        report.append({"control": code, "name": name, "passed": passed})
        print(f"{'PASS' if passed else 'FAIL'}  {code}  {name}")
    (RESULTS / "controls.json").write_text(json.dumps(report, indent=2) + "\n")
    sys.exit(0 if all(c["passed"] for c in report) else 1)
