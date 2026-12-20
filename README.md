# Payment Wallet API

A small payments back end in **Java 17 + Spring Boot 3**: wallets, card top-ups and wallet-to-wallet transfers, built around the three things a payment API must get right:

1. **Idempotency** – a retried request never moves money twice.
2. **Audit trail** – every attempt, accepted or rejected, is recorded and can't be edited.
3. **Card data security** – card numbers are tokenised and encrypted, CVVs are never stored (following PCI DSS principles).

**Live demo:** https://2311srajan.github.io/payment-wallet-api/ (runs in your browser with the same rules as the API; point it at a running API in ⚙️ Settings to use the real back end)

## API

All amounts are in **paise** (`10000` = ₹100), stored as integers, never floating point.

| Method | Endpoint | Notes |
| :--- | :--- | :--- |
| `POST` | `/api/wallets` `{"ownerName":"Srajan"}` | `201` wallet |
| `GET` | `/api/wallets/{id}` | balance |
| `GET` | `/api/wallets/{id}/transactions` | ledger, latest first |
| `POST` | `/api/cards` `{"cardNumber":"4111111111111111","expiryMonth":12,"expiryYear":2030,"cvv":"123"}` | `201` `{"token":"tok_…","brand":"VISA","last4":"1111"}` |
| `POST` | `/api/wallets/{id}/topups` `{"amount":50000,"cardToken":"tok_…"}` + header `Idempotency-Key` | `201` · `422` unknown/expired card |
| `POST` | `/api/transfers` `{"fromWalletId":1,"toWalletId":2,"amount":10000}` + header `Idempotency-Key` | `201` · `422 INSUFFICIENT_FUNDS` |
| `GET` | `/api/audit?walletId=1` | audit events, latest first |

Errors come back as `{"error":"CODE","message":"…"}`.

## How it works

### Idempotency
Money-moving endpoints require an `Idempotency-Key` header. The key is the **primary key** of `idempotency_records` and is inserted in the **same transaction** as the money movement, together with a SHA-256 hash of the request.

| Situation | Result |
| :--- | :--- |
| Same key, same body (a retry) | the stored response, header `Idempotent-Replayed: true`, no money moves |
| Same key, different body | `422 IDEMPOTENCY_KEY_REUSED` |
| Two requests with one key at the same moment | the database lets one insert through; the other gets the stored result (or `409` if the first is still running) |
| The operation fails (e.g. insufficient funds) | everything rolls back, including the key, so the client can retry |

### Consistent balances
A transfer locks both wallet rows with `SELECT … FOR UPDATE`, **always in id order**, so two opposite transfers can't deadlock, and the balance check happens while the lock is held. Every movement writes to an append-only **ledger** (`ledger_entries`) with the balance after it.

### Audit trail
`audit_events` records every wallet creation, card tokenisation, top-up and transfer. Successful events are written in the same transaction as the money movement; rejected attempts are written in their own transaction after the rollback, with the reason (e.g. `INSUFFICIENT_FUNDS`). The ledger and audit entities are Hibernate `@Immutable` and their repositories expose no update or delete methods.

### Card data (PCI DSS principles)
- The card number is checked (Luhn, expiry), then replaced by a random token (`tok_` + 144 random bits).
- The number is stored only as **AES-256-GCM** ciphertext with a fresh IV per card. The key comes from `WALLET_PAN_KEY` and is never in the repository.
- The **CVV is validated and discarded**: there is no CVV column.
- Responses, the ledger and the audit log only ever show brand + last four digits; the request object masks itself in `toString()` and error logs record only the exception type.

This is a learning project that applies these principles; it is not a PCI-certified system.

## Tests
`./gradlew test` runs the API over HTTP against an in-memory H2 database:
- a retried top-up with the same key credits once and returns the identical response
- reusing a key for a different amount is rejected; missing keys are rejected
- **20 simultaneous requests with one key credit the wallet exactly once**
- **50 simultaneous ₹100 transfers from a ₹1,000 wallet: exactly 10 succeed, the balance never goes negative, total money is conserved**
- insufficient funds is rejected and shows up in the audit log
- stored card numbers are encrypted, there is no CVV field, and no card number appears in the ledger or audit log

The tests run in GitHub Actions on every push.

## Performance tests (JMeter)
`jmeter/wallet-api.jmx` creates and funds 200 wallets, then sends a mix of 50% balance checks, 30% transfers and 20% top-ups. Every response code is asserted and every write uses a fresh `Idempotency-Key`.

```bash
./jmeter/run.sh load      # 50 users, 30 s ramp-up, 2 min hold; fails over p95 200 ms or 1% errors
./jmeter/run.sh stress    # 50 to 800 users with no think time, to find the limit
```
The [Performance workflow](.github/workflows/performance.yml) runs both on PostgreSQL and uploads JMeter's HTML reports.

**Load test** (50 users with 200-400 ms think time, 19 Dec 2026): passed.

| Request | Requests | p50 ms | p95 ms | p99 ms | Errors |
|---|---|---|---|---|---|
| **All** (75 req/s) | 11,226 | 3 | 5 | 8 | 0% |
| GET balance | 5,609 | 1 | 2 | 3 | 0% |
| POST top-up | 2,248 | 3 | 5 | 8 | 0% |
| POST transfer | 3,369 | 4 | 7 | 11 | 0% |

**Stress test** (no think time, 50 s per step):

| Users | Req/s | p50 ms | p95 ms | p99 ms | Errors |
|---|---|---|---|---|---|
| 50 | 1,492 | 26 | 72 | 104 | 0% |
| 100 | 1,560 | 45 | 149 | 214 | 0% |
| 200 | 1,529 | 87 | 314 | 461 | 0% |
| 400 | 1,504 | 210 | 513 | 727 | 0% |
| 800 | 1,494 | 477 | 808 | 1,050 | 0% |

**What it shows:** throughput stops growing at about 1,500 req/s. Beyond 50 users, extra users only wait longer, and p95 passes 200 ms somewhere between 100 and 200 users. Nothing failed, even at 800 users.

**Money check:** after both runs, `jmeter/check_money.sql` found 118,006 transfers with a net change of 0, every balance total matching the ledger, and no negative wallet.

**Limits:** JMeter, the API and PostgreSQL shared one 4-CPU GitHub runner, so these numbers are for comparing changes, not a production capacity figure. The cause of the 1,500 req/s ceiling has not been profiled yet.

## Operations: monitoring, recovery drills and patching

[`ops/`](ops/) runs the API with Prometheus, Grafana and a synthetic customer. The [Operations workflow](.github/workflows/ops.yml) starts all of it, breaks it on purpose and checks the recovery. It runs on every change and every Monday.

| Check | Result on 20 Dec 2026 |
|---|---|
| **Incident drill:** stop the database | Alert after 23 s; all clear 15 s after the database restart |
| **Disaster recovery drill:** delete the database and its disk, restore the backup | Working again in 8.5 s (RTO); data matches the backup |
| Payments lost in that drill | The 20 transfers made after the backup (RPO = time since the last backup) |
| **Patching:** high or critical vulnerabilities with a fix (Grype) | **68 before, 0 after** |
| **Control checks** | 7 of 7 pass |

- **Synthetic monitoring** ([synthetic.py](ops/synthetic.py)): every 5 seconds it tops up a wallet, repeats the same request and checks that the money arrived once.
- **Alerts** ([alerts.yml](ops/prometheus/alerts.yml)): four rules, each with a [runbook](ops/RUNBOOK.md) entry. `promtool` tests two of them.
- **Control checks** ([controls.py](ops/controls.py)): no card number or CVV in any table, rejected payments are audited, balances match the ledger, metrics stay off the public port, sensitive endpoints are off, no root user.
- **Patching:** the build fails on a high or critical vulnerability that has a fix. Dependabot suggests updates every week.

**Bug this found:** unknown URLs returned 500 instead of 404, so a mistyped link could have set off the error-rate alert. Fixed, with a test.

**Limits:** this is a demo on one machine with a tiny database, so a real restore would take much longer. Backups are taken by the drill, not on a schedule. Losing less data would need WAL archiving. The control checks are not a PCI DSS audit.

## Run locally
Prerequisite: JDK 17.
```bash
./gradlew bootRun                     # in-memory H2, API on http://localhost:8081
```
With PostgreSQL:
```bash
docker compose up -d
WALLET_PAN_KEY=$(openssl rand -base64 32) SPRING_PROFILES_ACTIVE=postgres ./gradlew bootRun
```
Try it:
```bash
curl -s -X POST localhost:8081/api/wallets -H 'Content-Type: application/json' -d '{"ownerName":"Srajan"}'
curl -s -X POST localhost:8081/api/cards -H 'Content-Type: application/json' \
  -d '{"cardNumber":"4111111111111111","expiryMonth":12,"expiryYear":2030,"cvv":"123"}'
curl -s -X POST localhost:8081/api/wallets/1/topups -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: topup-0001' -d '{"amount":50000,"cardToken":"tok_PASTE_TOKEN"}'
```
Run the last command twice: the second response is replayed and the balance stays ₹500.

## Stack
Java 17 · Spring Boot 3.5 (Web, Data JPA, Actuator) · Hibernate · H2 / PostgreSQL · JUnit 5 · JMeter · Prometheus · Grafana · Gradle · Docker Compose · GitHub Actions
