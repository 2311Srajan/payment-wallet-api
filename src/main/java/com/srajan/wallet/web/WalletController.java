package com.srajan.wallet.web;

import com.srajan.wallet.domain.LedgerEntry;
import com.srajan.wallet.service.Dtos.*;
import com.srajan.wallet.service.IdempotencyService;
import com.srajan.wallet.service.WalletService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class WalletController {

    private final WalletService wallets;
    private final IdempotencyService idempotency;

    public WalletController(WalletService wallets, IdempotencyService idempotency) {
        this.wallets = wallets;
        this.idempotency = idempotency;
    }

    @PostMapping("/wallets")
    @ResponseStatus(HttpStatus.CREATED)
    public WalletResponse create(@RequestBody CreateWalletRequest req) {
        return wallets.create(req);
    }

    @GetMapping("/wallets/{id}")
    public WalletResponse get(@PathVariable Long id) {
        return wallets.get(id);
    }

    @GetMapping("/wallets/{id}/transactions")
    public List<LedgerEntry> transactions(@PathVariable Long id) {
        return wallets.history(id);
    }

    @PostMapping("/wallets/{id}/topups")
    public ResponseEntity<String> topUp(@PathVariable Long id,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                        @RequestBody TopUpRequest req) {
        return idempotency.run(key, "TOPUP:" + id, req, id, req.amount(), () -> wallets.topUp(id, req, key));
    }

    @PostMapping("/transfers")
    public ResponseEntity<String> transfer(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                           @RequestBody TransferRequest req) {
        return idempotency.run(key, "TRANSFER", req, req.fromWalletId(), req.amount(), () -> wallets.transfer(req, key));
    }
}
