# Runbook

Every alert links here. Start the stack with the commands at the top of `ops/docker-compose.yml`.

## WalletJourneyFailing
A customer cannot top up a wallet.
1. `docker compose -f ops/docker-compose.yml logs --tail 20 synthetic` shows which step fails.
2. `curl localhost:8082/actuator/health`. If it answers 503, check the database: `docker compose -f ops/docker-compose.yml ps db`.
3. Database stopped: `docker compose -f ops/docker-compose.yml start db`. The API reconnects by itself.
4. Database disk lost: restore the last backup as `dr()` in `ops/drill.py` does. Stop the API first.
5. The alert clears after the next successful journey. Then run `jmeter/check_money.sql`: the last three numbers must be 0.

## WalletApiDown
Prometheus cannot reach the API. Check `docker compose -f ops/docker-compose.yml ps api` and its logs, then start it.

## HighErrorRate
More than 1% of requests fail with a 5xx. Rejected payments (4xx) do not count. Look for `Unhandled error` in the API logs, and at what was released last.

## SlowRequests
p95 is above 200 ms for 5 minutes. On the dashboard, compare requests per second with database connections in use (the pool holds 10). Load tests passed 200 ms between 100 and 200 users.
