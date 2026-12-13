package com.srajan.wallet.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.time.Instant;

/**
 * Token vault entry. The card number is stored only as AES-256-GCM ciphertext; the API and logs
 * only ever see the token, the brand and the last four digits. There is deliberately no CVV field:
 * the CVV is checked when the card is tokenised and then discarded.
 */
@Entity
@Immutable
@Table(name = "card_tokens")
public class CardToken {

    @Id
    @Column(length = 40)
    private String token;

    @Column(nullable = false, length = 300)
    private String encryptedPan;

    @Column(nullable = false, length = 4)
    private String last4;

    @Column(nullable = false, length = 12)
    private String brand;

    @Column(nullable = false)
    private int expiryMonth;

    @Column(nullable = false)
    private int expiryYear;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected CardToken() { }

    public CardToken(String token, String encryptedPan, String last4, String brand, int expiryMonth, int expiryYear) {
        this.token = token;
        this.encryptedPan = encryptedPan;
        this.last4 = last4;
        this.brand = brand;
        this.expiryMonth = expiryMonth;
        this.expiryYear = expiryYear;
    }

    public String masked() { return brand + " ****" + last4; }

    public String getToken() { return token; }
    public String getEncryptedPan() { return encryptedPan; }
    public String getLast4() { return last4; }
    public String getBrand() { return brand; }
    public int getExpiryMonth() { return expiryMonth; }
    public int getExpiryYear() { return expiryYear; }
    public Instant getCreatedAt() { return createdAt; }
}
