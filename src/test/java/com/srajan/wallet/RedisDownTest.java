package com.srajan.wallet;

import com.srajan.wallet.domain.CardToken;
import com.srajan.wallet.repo.CardTokenRepository;
import com.srajan.wallet.service.Dtos.*;
import com.srajan.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The cache is on but nothing listens on the Redis port: money movement and reads must still work. */
@SpringBootTest(properties = {
        "wallet.cache.enabled=true",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=1"
})
class RedisDownTest {

    @Autowired WalletService wallets;
    @Autowired CardTokenRepository cards;

    @Test
    void apiWorksFromTheDatabase() {
        long w = wallets.create(new CreateWalletRequest("Redis down")).id();
        assertEquals(0, wallets.get(w).balance());

        String token = "tok_" + UUID.randomUUID().toString().substring(0, 30);
        cards.save(new CardToken(token, "not-a-real-card", "1111", "VISA", 12, 2099));
        TopUpResult r = wallets.topUp(w, new TopUpRequest(5_000L, token), "test-" + UUID.randomUUID());

        assertEquals(5_000, r.balance());
        assertEquals(5_000, wallets.get(w).balance());
    }
}
