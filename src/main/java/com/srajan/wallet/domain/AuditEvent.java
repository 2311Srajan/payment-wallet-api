package com.srajan.wallet.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.time.Instant;

/** Append-only audit trail of every money movement attempt, accepted or rejected. Holds no card numbers. */
@Entity
@Immutable
@Table(name = "audit_events", indexes = @Index(name = "idx_audit_wallet", columnList = "wallet_id, id"))
public class AuditEvent {

    public enum Outcome { SUCCESS, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(name = "wallet_id")
    private Long walletId;

    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Outcome outcome;

    @Column(length = 200)
    private String detail;

    @Column(length = 100)
    private String idempotencyKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AuditEvent() { }

    public AuditEvent(String action, Long walletId, Long amount, Outcome outcome, String detail, String idempotencyKey) {
        this.action = action;
        this.walletId = walletId;
        this.amount = amount;
        this.outcome = outcome;
        this.detail = detail;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getId() { return id; }
    public String getAction() { return action; }
    public Long getWalletId() { return walletId; }
    public Long getAmount() { return amount; }
    public Outcome getOutcome() { return outcome; }
    public String getDetail() { return detail; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
}
