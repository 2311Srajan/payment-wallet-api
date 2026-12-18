package com.srajan.wallet.service;

import com.srajan.wallet.domain.CardToken;
import com.srajan.wallet.domain.EntryType;
import com.srajan.wallet.domain.LedgerEntry;
import com.srajan.wallet.domain.Wallet;
import com.srajan.wallet.repo.CardTokenRepository;
import com.srajan.wallet.repo.LedgerRepository;
import com.srajan.wallet.repo.WalletRepository;
import com.srajan.wallet.service.Dtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

@Service
public class WalletService {

    /** Per-operation limit: Rs 1,00,000 in paise. */
    public static final long MAX_AMOUNT = 10_000_000L;

    private final WalletRepository wallets;
    private final LedgerRepository ledger;
    private final CardTokenRepository cards;
    private final AuditService audit;
    private final WalletCache cache;

    public WalletService(WalletRepository wallets, LedgerRepository ledger, CardTokenRepository cards, AuditService audit,
                         WalletCache cache) {
        this.wallets = wallets;
        this.ledger = ledger;
        this.cards = cards;
        this.audit = audit;
        this.cache = cache;
    }

    @Transactional
    public WalletResponse create(CreateWalletRequest req) {
        String name = req == null || req.ownerName() == null ? "" : req.ownerName().trim();
        if (name.isEmpty() || name.length() > 100) {
            throw ApiException.badRequest("INVALID_OWNER", "ownerName is required (max 100 characters)");
        }
        Wallet w = wallets.save(new Wallet(name));
        audit.success("WALLET_CREATED", w.getId(), null, null, null);
        cache.invalidateAfterCommit(w.getId());
        return toResponse(w);
    }

    /** Not transactional on purpose: a cache hit should not take a database connection. */
    public WalletResponse get(Long id) {
        return cache.get(id).orElseGet(() -> {
            WalletResponse loaded = toResponse(wallets.findById(id).orElseThrow(() -> walletNotFound(id)));
            cache.put(loaded);
            return loaded;
        });
    }

    @Transactional(readOnly = true)
    public List<LedgerEntry> history(Long id) {
        wallets.findById(id).orElseThrow(() -> walletNotFound(id));
        return ledger.findByWalletIdOrderByIdDesc(id);
    }

    /** Add money from a tokenised card. Runs inside the idempotency transaction. */
    @Transactional
    public TopUpResult topUp(Long walletId, TopUpRequest req, String idempotencyKey) {
        long amount = checkAmount(req == null ? null : req.amount());
        if (req.cardToken() == null || req.cardToken().isBlank()) {
            throw ApiException.badRequest("CARD_TOKEN_REQUIRED", "cardToken is required");
        }
        CardToken card = cards.findById(req.cardToken())
                .orElseThrow(() -> ApiException.unprocessable("UNKNOWN_CARD_TOKEN", "card token not found"));
        if (YearMonth.of(card.getExpiryYear(), card.getExpiryMonth()).isBefore(YearMonth.now())) {
            throw ApiException.unprocessable("CARD_EXPIRED", "card has expired");
        }
        Wallet w = wallets.findForUpdate(walletId).orElseThrow(() -> walletNotFound(walletId));
        w.credit(amount);
        LedgerEntry e = ledger.save(new LedgerEntry(w.getId(), EntryType.TOPUP, amount, w.getBalance(), null,
                card.masked(), idempotencyKey));
        audit.success("TOPUP", w.getId(), amount, card.masked(), idempotencyKey);
        cache.invalidateAfterCommit(w.getId());
        return new TopUpResult(e.getId(), w.getId(), amount, w.getBalance(), card.masked(), Instant.now());
    }

    /**
     * Move money between wallets. Both rows are locked in id order, so two opposite transfers
     * cannot deadlock, and the balance check happens while holding the lock.
     */
    @Transactional
    public TransferResult transfer(TransferRequest req, String idempotencyKey) {
        if (req == null || req.fromWalletId() == null || req.toWalletId() == null) {
            throw ApiException.badRequest("INVALID_TRANSFER", "fromWalletId and toWalletId are required");
        }
        long amount = checkAmount(req.amount());
        if (req.fromWalletId().equals(req.toWalletId())) {
            throw ApiException.badRequest("SAME_WALLET", "cannot transfer to the same wallet");
        }
        Long firstId = Math.min(req.fromWalletId(), req.toWalletId());
        Long secondId = Math.max(req.fromWalletId(), req.toWalletId());
        Wallet first = wallets.findForUpdate(firstId).orElseThrow(() -> walletNotFound(firstId));
        Wallet second = wallets.findForUpdate(secondId).orElseThrow(() -> walletNotFound(secondId));
        Wallet from = first.getId().equals(req.fromWalletId()) ? first : second;
        Wallet to = from == first ? second : first;

        if (from.getBalance() < amount) {
            throw ApiException.unprocessable("INSUFFICIENT_FUNDS", "insufficient funds");
        }
        from.debit(amount);
        to.credit(amount);
        LedgerEntry out = ledger.save(new LedgerEntry(from.getId(), EntryType.TRANSFER_OUT, -amount, from.getBalance(),
                to.getId(), null, idempotencyKey));
        LedgerEntry in = ledger.save(new LedgerEntry(to.getId(), EntryType.TRANSFER_IN, amount, to.getBalance(),
                from.getId(), null, idempotencyKey));
        audit.success("TRANSFER", from.getId(), amount, "to wallet " + to.getId(), idempotencyKey);
        cache.invalidateAfterCommit(from.getId(), to.getId());
        return new TransferResult(out.getId(), in.getId(), from.getId(), to.getId(), amount, from.getBalance(), Instant.now());
    }

    private static long checkAmount(Long amount) {
        if (amount == null || amount <= 0 || amount > MAX_AMOUNT) {
            throw ApiException.badRequest("INVALID_AMOUNT", "amount must be between 1 and " + MAX_AMOUNT + " paise");
        }
        return amount;
    }

    private static ApiException walletNotFound(Long id) {
        return ApiException.notFound("WALLET_NOT_FOUND", "wallet " + id + " not found");
    }

    private static WalletResponse toResponse(Wallet w) {
        return new WalletResponse(w.getId(), w.getOwnerName(), w.getCurrency(), w.getBalance(), w.getCreatedAt());
    }
}
