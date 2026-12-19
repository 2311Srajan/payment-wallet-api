-- After a load or stress run: no money may appear, vanish or go negative.
SELECT
  (SELECT COUNT(*) FROM ledger_entries WHERE type = 'TRANSFER_OUT')                        AS transfers,
  (SELECT COALESCE(SUM(amount), 0) FROM ledger_entries WHERE type LIKE 'TRANSFER%')         AS transfer_net,
  (SELECT SUM(balance) FROM wallets) - (SELECT SUM(amount) FROM ledger_entries)             AS balance_minus_ledger,
  (SELECT COUNT(*) FROM wallets WHERE balance < 0)                                          AS negative_wallets;
