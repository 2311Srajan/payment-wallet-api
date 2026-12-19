## Load
| Run | Users | Requests | Req/s | p50 ms | p95 ms | p99 ms | Max ms | Errors |
|---|---|---|---|---|---|---|---|---|
| **load** | 50 | 11,226 | 75 | 3 | 5 | 8 | 39 | 0.00% |
| GET balance | 50 | 5,609 | 38 | 1 | 2 | 3 | 9 | 0.00% |
| POST top-up | 50 | 2,248 | 15 | 3 | 5 | 8 | 27 | 0.00% |
| POST transfer | 50 | 3,369 | 23 | 4 | 7 | 11 | 39 | 0.00% |
Thresholds passed.
118006 transfers, net 0, balance minus ledger 0, negative wallets 0

## Stress
| Run | Users | Requests | Req/s | p50 ms | p95 ms | p99 ms | Max ms | Errors |
|---|---|---|---|---|---|---|---|---|
| **stress-050** | 50 | 74,525 | 1492 | 26 | 72 | 104 | 268 | 0.00% |
| **stress-100** | 100 | 78,030 | 1560 | 45 | 149 | 214 | 509 | 0.00% |
| **stress-200** | 200 | 76,565 | 1529 | 87 | 314 | 461 | 1058 | 0.00% |
| **stress-400** | 400 | 75,769 | 1504 | 210 | 513 | 727 | 1900 | 0.00% |
| **stress-800** | 800 | 77,418 | 1494 | 477 | 808 | 1050 | 2384 | 0.00% |
