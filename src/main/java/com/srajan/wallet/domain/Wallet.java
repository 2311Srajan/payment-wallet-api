package com.srajan.wallet.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** A wallet holds a balance in minor units (paise) so money is never a floating-point number. */
@Entity
@Table(name = "wallets")
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String ownerName;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    @Column(nullable = false)
    private long balance;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Wallet() { }

    public Wallet(String ownerName) {
        this.ownerName = ownerName;
    }

    public void credit(long amount) {
        balance = Math.addExact(balance, amount);
    }

    public void debit(long amount) {
        if (amount > balance) {
            throw new IllegalStateException("insufficient funds");
        }
        balance -= amount;
    }

    public Long getId() { return id; }
    public String getOwnerName() { return ownerName; }
    public String getCurrency() { return currency; }
    public long getBalance() { return balance; }
    public Instant getCreatedAt() { return createdAt; }
}
