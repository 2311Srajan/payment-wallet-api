package com.srajan.wallet.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.time.Instant;

/** One row per balance movement. Rows are never updated, so the ledger is the wallet's full history. */
@Entity
@Immutable
@Table(name = "ledger_entries", indexes = @Index(name = "idx_ledger_wallet", columnList = "wallet_id, id"))
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EntryType type;

    /** Signed amount in paise: positive for credits, negative for debits. */
    @Column(nullable = false)
    private long amount;

    @Column(nullable = false)
    private long balanceAfter;

    private Long counterpartyWalletId;

    /** Masked card reference for top-ups, e.g. "VISA ****1111". Never the card number. */
    @Column(length = 40)
    private String cardRef;

    @Column(nullable = false, length = 100)
    private String idempotencyKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected LedgerEntry() { }

    public LedgerEntry(Long walletId, EntryType type, long amount, long balanceAfter,
                       Long counterpartyWalletId, String cardRef, String idempotencyKey) {
        this.walletId = walletId;
        this.type = type;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.counterpartyWalletId = counterpartyWalletId;
        this.cardRef = cardRef;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getId() { return id; }
    public Long getWalletId() { return walletId; }
    public EntryType getType() { return type; }
    public long getAmount() { return amount; }
    public long getBalanceAfter() { return balanceAfter; }
    public Long getCounterpartyWalletId() { return counterpartyWalletId; }
    public String getCardRef() { return cardRef; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
}
