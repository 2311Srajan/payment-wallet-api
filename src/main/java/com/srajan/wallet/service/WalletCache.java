package com.srajan.wallet.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.srajan.wallet.service.Dtos.WalletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Optional;

/**
 * Redis cache-aside for wallet lookups (GET /api/wallets/{id}). It only serves reads: a transfer
 * always checks the balance in the database, under a row lock, never here.
 *
 * Invalidation runs after the database commit and writes a short-lived marker instead of deleting
 * the key. Entries are stored only if the key is absent, so a slow reader that loaded the old
 * balance just before the commit cannot put it back while the marker is there.
 *
 * If Redis is down, errors are logged and the API keeps working from the database.
 */
@Component
public class WalletCache {

    private static final Logger log = LoggerFactory.getLogger(WalletCache.class);
    private static final String INVALIDATED = "-";
    private static final Duration MARKER_TTL = Duration.ofSeconds(2);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean enabled;
    private final Duration ttl;

    public WalletCache(StringRedisTemplate redis, ObjectMapper json,
                       @Value("${wallet.cache.enabled:false}") boolean enabled,
                       @Value("${wallet.cache.ttl:30s}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.enabled = enabled;
        this.ttl = ttl;
    }

    public static String key(Long walletId) {
        return "wallet:" + walletId;
    }

    public Optional<WalletResponse> get(Long walletId) {
        if (!enabled) return Optional.empty();
        try {
            String value = redis.opsForValue().get(key(walletId));
            if (value == null || INVALIDATED.equals(value)) return Optional.empty();
            return Optional.of(json.readValue(value, WalletResponse.class));
        } catch (RuntimeException | JsonProcessingException e) {
            warn("read", e);
            return Optional.empty();
        }
    }

    public void put(WalletResponse wallet) {
        if (!enabled) return;
        try {
            redis.opsForValue().setIfAbsent(key(wallet.id()), json.writeValueAsString(wallet), ttl);
        } catch (RuntimeException | JsonProcessingException e) {
            warn("write", e);
        }
    }

    /** Invalidate once the current transaction commits. If it rolls back, nothing changed, so nothing is done. */
    public void invalidateAfterCommit(Long... walletIds) {
        if (!enabled) return;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            invalidate(walletIds);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                invalidate(walletIds);
            }
        });
    }

    private void invalidate(Long... walletIds) {
        for (Long id : walletIds) {
            try {
                redis.opsForValue().set(key(id), INVALIDATED, MARKER_TTL);
            } catch (RuntimeException e) {
                // The money has already moved, so never fail the request. A stale entry lives at most one TTL.
                warn("invalidate", e);
            }
        }
    }

    private static void warn(String action, Exception e) {
        log.warn("Wallet cache {} failed, using the database: {}", action, e.getClass().getSimpleName());
    }
}
