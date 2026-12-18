package com.srajan.wallet;

import com.srajan.wallet.domain.CardToken;
import com.srajan.wallet.repo.CardTokenRepository;
import com.srajan.wallet.service.ApiException;
import com.srajan.wallet.service.Dtos.*;
import com.srajan.wallet.service.WalletCache;
import com.srajan.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Needs a running Redis: SPRING_PROFILES_ACTIVE=redis ./gradlew test (or mysql,redis). */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "SPRING_PROFILES_ACTIVE", matches = ".*redis.*")
class WalletCacheTest {

    @Autowired WalletService wallets;
    @Autowired WalletCache cache;
    @Autowired CardTokenRepository cards;
    @Autowired StringRedisTemplate redis;

    /** A new wallet with no marker left in Redis, so the next read is cached. */
    private long newWallet() {
        long id = wallets.create(new CreateWalletRequest("Cache test")).id();
        redis.delete(WalletCache.key(id));
        return id;
    }

    private void topUp(long walletId, long amount) {
        String token = "tok_" + UUID.randomUUID().toString().substring(0, 30);
        cards.save(new CardToken(token, "not-a-real-card", "1111", "VISA", 12, 2099));
        wallets.topUp(walletId, new TopUpRequest(amount, token), "test-" + UUID.randomUUID());
    }

    @Test
    void secondReadComesFromRedis() {
        long w = newWallet();
        assertEquals(0, wallets.get(w).balance());

        // Change only the cached copy: if the next read shows it, the read came from Redis.
        String cached = redis.opsForValue().get(WalletCache.key(w));
        assertNotNull(cached, "first read should fill the cache");
        redis.opsForValue().set(WalletCache.key(w), cached.replace("\"balance\":0", "\"balance\":777"));
        assertEquals(777, wallets.get(w).balance());

        Long ttl = redis.getExpire(WalletCache.key(newCachedWallet()));
        assertTrue(ttl != null && ttl > 0 && ttl <= 30, "entry must expire, ttl=" + ttl);
    }

    private long newCachedWallet() {
        long w = newWallet();
        wallets.get(w);
        return w;
    }

    @Test
    void topUpAndTransferInvalidateBothWallets() {
        long a = newCachedWallet();
        long b = newCachedWallet();

        topUp(a, 50_000);
        assertEquals(50_000, wallets.get(a).balance());

        redis.delete(WalletCache.key(a));
        wallets.get(a);
        wallets.transfer(new TransferRequest(a, b, 20_000L), "test-" + UUID.randomUUID());
        assertEquals(30_000, wallets.get(a).balance());
        assertEquals(20_000, wallets.get(b).balance());
    }

    @Test
    void rejectedTransferLeavesTheCacheAlone() {
        long a = newCachedWallet();
        long b = newCachedWallet();
        String before = redis.opsForValue().get(WalletCache.key(a));

        assertThrows(ApiException.class,
                () -> wallets.transfer(new TransferRequest(a, b, 1L), "test-" + UUID.randomUUID()));
        assertEquals(before, redis.opsForValue().get(WalletCache.key(a)));
    }

    @Test
    void transferIgnoresAWrongCachedBalance() {
        long a = newCachedWallet();
        long b = newWallet();
        String cached = redis.opsForValue().get(WalletCache.key(a));
        redis.opsForValue().set(WalletCache.key(a), cached.replace("\"balance\":0", "\"balance\":999999"));

        ApiException e = assertThrows(ApiException.class,
                () -> wallets.transfer(new TransferRequest(a, b, 100L), "test-" + UUID.randomUUID()));
        assertEquals("INSUFFICIENT_FUNDS", e.getCode());
    }

    @Test
    void slowReaderCannotPutAnOldBalanceBack() {
        long w = newWallet();
        WalletResponse old = wallets.get(w);   // a reader loads balance 0 ...
        topUp(w, 10_000);                      // ... a top-up commits ...
        cache.put(old);                        // ... and the reader writes its old value late
        assertEquals(10_000, wallets.get(w).balance());
    }
}
