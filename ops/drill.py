"""Failure drills against the running stack in ops/docker-compose.yml.

  python ops/drill.py incident   stop the database, time the alert and the recovery
  python ops/drill.py dr         lose the database and its disk, restore from backup, measure RTO and RPO

Both destroy or stop the demo database. Never point them at real data.
"""
import json
import pathlib
import subprocess
import sys
import time
import urllib.request

import wallet

HERE = pathlib.Path(__file__).parent
COMPOSE = ["docker", "compose", "-f", str(HERE / "docker-compose.yml")]
RESULTS = HERE / "results"
BACKUP = RESULTS / "wallet.dump"


def compose(*args, **options):
    return subprocess.run([*COMPOSE, *args], check=True, **options)


def sql(query):
    done = compose("exec", "-T", "db", "psql", "-h", "127.0.0.1", "-U", "wallet", "wallet", "-AtF", " ",
                   "-v", "ON_ERROR_STOP=1", input=query, text=True, capture_output=True)
    return done.stdout.strip()


def wait(what, check, limit=180):
    start = time.monotonic()
    while time.monotonic() - start < limit:
        try:
            if check():
                return time.monotonic()
        except Exception:
            pass
        time.sleep(0.5)
    sys.exit(f"FAILED: waited {limit} s for {what}")


def firing():
    with urllib.request.urlopen("http://localhost:9090/api/v1/alerts", timeout=5) as response:
        alerts = json.load(response)["data"]["alerts"]
    return {a["labels"]["alertname"] for a in alerts if a["state"] == "firing"}


def journey_ok():
    with urllib.request.urlopen("http://localhost:9090/api/v1/query?query=synthetic_journey_success", timeout=5) as response:
        result = json.load(response)["data"]["result"]
    return bool(result) and result[0]["value"][1] == "1"


def money():
    """(transfers, net of transfers, balances minus ledger, negative wallets); the last three must be 0."""
    return [int(n) for n in sql((HERE.parent / "jmeter/check_money.sql").read_text()).split()]


def incident():
    wait("a healthy start", lambda: journey_ok() and not firing())
    print("Stopping the database...")
    start = time.monotonic()
    compose("stop", "-t", "0", "db", capture_output=True)
    alerted = wait("the alert", lambda: "WalletJourneyFailing" in firing())
    print(f"Alert fired after {alerted - start:.1f} s. Starting the database...")
    restart = time.monotonic()
    compose("start", "db", capture_output=True)
    recovered = wait("recovery", lambda: journey_ok() and "WalletJourneyFailing" not in firing())
    _, net, difference, negative = money()
    save("incident", {
        "seconds_to_alert": round(alerted - start, 1),
        "seconds_from_fix_to_all_clear": round(recovered - restart, 1),
        "money_is_consistent": (net, difference, negative) == (0, 0, 0),
    })


def dr():
    # The monitor also writes, which would blur the count of lost payments.
    compose("stop", "synthetic", capture_output=True)
    a, b, card = wallet.new_wallet("DR A"), wallet.new_wallet("DR B"), wallet.new_card()
    wallet.top_up(a, card, 1_000_000)
    for _ in range(200):
        wallet.transfer(a, b, 100)
    before = money()

    start = time.monotonic()
    with BACKUP.open("wb") as file:
        compose("exec", "-T", "db", "pg_dump", "-U", "wallet", "-Fc", "wallet", stdout=file)
    backup_seconds = time.monotonic() - start

    for _ in range(20):
        wallet.transfer(a, b, 100)  # Made after the backup, so a restore must lose these.
    at_disaster = money()

    print("Deleting the database and its disk...")
    disaster = time.monotonic()
    compose("rm", "-sfv", "db", capture_output=True)
    subprocess.run(["docker", "volume", "rm", "wallet-ops_dbdata"], check=True, capture_output=True)
    compose("stop", "api", capture_output=True)  # No writes while the data is coming back.
    compose("up", "-d", "--wait", "db", capture_output=True)
    with BACKUP.open("rb") as file:
        compose("exec", "-T", "db", "pg_restore", "-h", "127.0.0.1", "-U", "wallet", "-d", "wallet", "--exit-on-error", stdin=file)
    compose("start", "api", capture_output=True)
    wait("the API", lambda: wallet.balance(a) is not None)
    # The old card token must still work, which proves that the key was kept apart from the database.
    after = money()
    wallet.top_up(a, card, 100)
    recovered = time.monotonic()
    compose("start", "synthetic", capture_output=True)

    save("dr", {
        "backup_seconds": round(backup_seconds, 2),
        "rto_seconds": round(recovered - disaster, 1),
        "transfers_at_backup": before[0],
        "transfers_at_disaster": at_disaster[0],
        "transfers_after_restore": after[0],
        "transfers_lost": at_disaster[0] - after[0],
        "restore_matches_backup": after == before,
        "money_is_consistent": after[1:] == [0, 0, 0],
    })


def save(name, result):
    (RESULTS / f"{name}.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, indent=2))
    if not all(value for value in result.values() if isinstance(value, bool)):
        sys.exit("FAILED: a check above is false")


if __name__ == "__main__":
    drills = {"incident": incident, "dr": dr}
    if len(sys.argv) != 2 or sys.argv[1] not in drills:
        sys.exit(__doc__)
    RESULTS.mkdir(exist_ok=True)
    drills[sys.argv[1]]()
