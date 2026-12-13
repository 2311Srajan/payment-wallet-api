package com.srajan.wallet.domain;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;
import java.time.Instant;

/**
 * Remembers the response to each Idempotency-Key. The key is the primary key, so the database
 * rejects a second insert of the same key even when two requests arrive at the same moment.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecord implements Persistable<String> {

    @Id
    @Column(name = "idem_key", length = 100)
    private String key;

    /** SHA-256 of the operation and request body, to detect a key reused for a different request. */
    @Column(nullable = false, length = 64)
    private String requestHash;

    private Integer responseStatus;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String responseBody;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Transient
    private boolean isNew = true;

    protected IdempotencyRecord() { }

    public IdempotencyRecord(String key, String requestHash) {
        this.key = key;
        this.requestHash = requestHash;
    }

    public void complete(int status, String body) {
        this.responseStatus = status;
        this.responseBody = body;
    }

    @PostLoad
    @PostPersist
    void markNotNew() { this.isNew = false; }

    @Override public String getId() { return key; }
    @Override public boolean isNew() { return isNew; }

    public String getRequestHash() { return requestHash; }
    public Integer getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
}
