package com.srajan.wallet.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.srajan.wallet.domain.IdempotencyRecord;
import com.srajan.wallet.repo.IdempotencyRepository;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Runs a money operation at most once per Idempotency-Key.
 *
 * The key is inserted first, in the same transaction as the operation. A retry with the same key
 * and body gets the stored response back (header Idempotent-Replayed: true) and moves no money.
 * The same key with a different body is rejected with 422. If two requests with one key arrive at
 * the same time, the database primary key lets only one through; the other gets the stored result
 * or 409 while the first is still running.
 */
@Service
public class IdempotencyService {

    public static final String REPLAY_HEADER = "Idempotent-Replayed";

    private final IdempotencyRepository repo;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final AuditService audit;

    public IdempotencyService(IdempotencyRepository repo, PlatformTransactionManager txManager,
                              ObjectMapper json, AuditService audit) {
        this.repo = repo;
        this.tx = new TransactionTemplate(txManager);
        this.json = json;
        this.audit = audit;
    }

    public ResponseEntity<String> run(String key, String operation, Object request,
                                      Long walletId, Long amount, Supplier<Object> op) {
        if (key == null || !key.matches("[A-Za-z0-9_.:-]{8,100}")) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED",
                    "Idempotency-Key header is required (8-100 characters: letters, digits, _ . : -)");
        }
        String hash = sha256(operation + "|" + write(request));

        var existing = repo.findById(key);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        try {
            return tx.execute(status -> {
                IdempotencyRecord rec = repo.saveAndFlush(new IdempotencyRecord(key, hash));
                String body = write(op.get());
                rec.complete(HttpStatus.CREATED.value(), body);
                repo.save(rec);
                return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(body);
            });
        } catch (ApiException e) {
            audit.rejected(operation, walletId, amount, e.getCode(), key);
            throw e;
        } catch (DataAccessException e) {
            // Usually another request with the same key got there first: wait briefly for its result.
            for (int i = 0; i < 20; i++) {
                var winner = repo.findById(key);
                if (winner.isPresent()) {
                    return replay(winner.get(), hash);
                }
                sleep(100);
            }
            if (e instanceof DataIntegrityViolationException || e instanceof ConcurrencyFailureException) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
                        "a request with this key is still being processed");
            }
            throw e;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private ResponseEntity<String> replay(IdempotencyRecord rec, String hash) {
        if (!rec.getRequestHash().equals(hash)) {
            throw ApiException.unprocessable("IDEMPOTENCY_KEY_REUSED",
                    "this Idempotency-Key was already used for a different request");
        }
        if (rec.getResponseStatus() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", "a request with this key is still being processed");
        }
        return ResponseEntity.status(rec.getResponseStatus()).contentType(MediaType.APPLICATION_JSON)
                .header(REPLAY_HEADER, "true").body(rec.getResponseBody());
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
