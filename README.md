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

### Redis cache
With the `redis` profile, `GET /api/wallets/{id}` uses cache-aside with a 30 s TTL.
- **Transfers never trust the cache.** They read the balance from the database under a row lock.
- **Invalidation happens after commit**, so a rolled-back transfer leaves the cache alone.
- **No stale write-back:** invalidation leaves a 2 s marker and entries are written with `SET NX`, so a slow reader cannot put the old balance back during that time.
- **Redis is optional:** if it is down, requests are served from the database. If it fails exactly during an invalidation, a read can be stale for up to 30 s.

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

- cached reads, invalidation after top-ups and transfers, and no stale write-back (these need the `redis` profile)
- the API keeps working when Redis is unreachable

GitHub Actions runs the suite on every push, once on H2 and once on real MySQL 8.4 and Redis 7.

## Run locally
Prerequisite: JDK 17.
```bash
./gradlew bootRun                     # in-memory H2, API on http://localhost:8081
```
With PostgreSQL:
```bash
docker compose up -d wallet-db
WALLET_PAN_KEY=$(openssl rand -base64 32) SPRING_PROFILES_ACTIVE=postgres ./gradlew bootRun
```
With MySQL and the Redis cache:
```bash
docker compose up -d wallet-mysql wallet-redis
WALLET_PAN_KEY=$(openssl rand -base64 32) SPRING_PROFILES_ACTIVE=mysql,redis ./gradlew bootRun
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
Java 17 · Spring Boot 3.2 (Web, Data JPA) · Hibernate · H2 / MySQL / PostgreSQL · Redis · JUnit 5 · Gradle · Docker Compose · GitHub Actions
