package com.srajan.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.srajan.wallet.domain.AuditEvent;
import com.srajan.wallet.domain.CardToken;
import com.srajan.wallet.domain.LedgerEntry;
import com.srajan.wallet.repo.AuditRepository;
import com.srajan.wallet.repo.CardTokenRepository;
import com.srajan.wallet.repo.LedgerRepository;
import com.srajan.wallet.security.PanCipher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletApiTest {

    private static final String VISA = "4111111111111111";

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired LedgerRepository ledger;
    @Autowired AuditRepository audit;
    @Autowired CardTokenRepository cards;
    @Autowired PanCipher cipher;

    // ---------- helpers ----------

    private ResponseEntity<String> post(String path, Object body, String idempotencyKey) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) h.set("Idempotency-Key", idempotencyKey);
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, h), String.class);
    }

    private JsonNode read(ResponseEntity<String> r) throws Exception {
        return json.readTree(r.getBody());
    }

    private long newWallet(String owner) throws Exception {
        ResponseEntity<String> r = post("/api/wallets", Map.of("ownerName", owner), null);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        return read(r).get("id").asLong();
    }

    private String newCardToken() throws Exception {
        ResponseEntity<String> r = post("/api/cards",
                Map.of("cardNumber", "4111 1111 1111 1111", "expiryMonth", 12, "expiryYear", 2099, "cvv", "123"), null);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        return read(r).get("token").asText();
    }

    private ResponseEntity<String> topUp(long walletId, long amount, String token, String key) {
        return post("/api/wallets/" + walletId + "/topups", Map.of("amount", amount, "cardToken", token), key);
    }

    private ResponseEntity<String> transfer(long from, long to, long amount, String key) {
        return post("/api/transfers", Map.of("fromWalletId", from, "toWalletId", to, "amount", amount), key);
    }

    private long balance(long walletId) throws Exception {
        return json.readTree(http.getForObject("/api/wallets/" + walletId, String.class)).get("balance").asLong();
    }

    private long ledgerRows(long walletId) {
        return ledger.findByWalletIdOrderByIdDesc(walletId).size();
    }

    private static String key() {
        return "test-" + UUID.randomUUID();
    }

    // ---------- card vault (PCI DSS principles) ----------

    @Test
    void tokenisedCardIsStoredEncryptedWithoutCvv() throws Exception {
        ResponseEntity<String> r = post("/api/cards",
                Map.of("cardNumber", VISA, "expiryMonth", 12, "expiryYear", 2099, "cvv", "123"), null);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        JsonNode body = read(r);
        assertTrue(body.get("token").asText().startsWith("tok_"));
        assertEquals("1111", body.get("last4").asText());
        assertEquals("VISA", body.get("brand").asText());
        assertFalse(r.getBody().contains(VISA), "response must not echo the card number");
        assertFalse(body.has("cvv") || body.has("cardNumber"), "response must not echo card number or CVV");

        CardToken stored = cards.findById(body.get("token").asText()).orElseThrow();
        assertFalse(stored.getEncryptedPan().contains(VISA), "card number must not be stored in clear");
        assertEquals(VISA, cipher.decrypt(stored.getEncryptedPan()));
        assertTrue(Arrays.stream(CardToken.class.getDeclaredFields())
                .noneMatch(f -> f.getName().toLowerCase().contains("cvv")), "there must be no CVV column");
    }

    @Test
    void rejectsInvalidCards() throws Exception {
        assertEquals("INVALID_CARD", read(post("/api/cards",
                Map.of("cardNumber", "4111111111111112", "expiryMonth", 12, "expiryYear", 2099, "cvv", "123"), null))
                .get("error").asText());
        assertEquals("CARD_EXPIRED", read(post("/api/cards",
                Map.of("cardNumber", VISA, "expiryMonth", 1, "expiryYear", 2020, "cvv", "123"), null))
                .get("error").asText());
        ResponseEntity<String> badCvv = post("/api/cards",
                Map.of("cardNumber", VISA, "expiryMonth", 12, "expiryYear", 2099, "cvv", "12"), null);
        assertEquals(HttpStatus.BAD_REQUEST, badCvv.getStatusCode());
        assertEquals("INVALID_CVV", read(badCvv).get("error").asText());
    }

    @Test
    void cardNumberNeverAppearsInLedgerOrAuditLog() throws Exception {
        long w = newWallet("Leak check");
        assertEquals(HttpStatus.CREATED, topUp(w, 5_000, newCardToken(), key()).getStatusCode());

        for (LedgerEntry e : ledger.findAll()) {
            String ref = String.valueOf(e.getCardRef());
            assertFalse(ref.contains(VISA) || ref.contains("411111"), "ledger leaked a card number: " + ref);
        }
        for (AuditEvent e : audit.findAll()) {
            String detail = String.valueOf(e.getDetail());
            assertFalse(detail.contains(VISA) || detail.contains("411111"), "audit leaked a card number: " + detail);
        }
    }

    // ---------- idempotency ----------

    @Test
    void retryWithSameKeyMovesMoneyOnce() throws Exception {
        long w = newWallet("Retry");
        String token = newCardToken();
        String k = key();

        ResponseEntity<String> first = topUp(w, 50_000, token, k);
        ResponseEntity<String> retry = topUp(w, 50_000, token, k);

        assertEquals(HttpStatus.CREATED, first.getStatusCode());
        assertEquals(HttpStatus.CREATED, retry.getStatusCode());
        assertEquals("true", retry.getHeaders().getFirst("Idempotent-Replayed"));
        assertEquals(first.getBody(), retry.getBody());
        assertEquals(50_000, balance(w));
        assertEquals(1, ledgerRows(w));
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() throws Exception {
        long w = newWallet("Reuse");
        String token = newCardToken();
        String k = key();
        assertEquals(HttpStatus.CREATED, topUp(w, 1_000, token, k).getStatusCode());

        ResponseEntity<String> reused = topUp(w, 9_000, token, k);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, reused.getStatusCode());
        assertEquals("IDEMPOTENCY_KEY_REUSED", read(reused).get("error").asText());
        assertEquals(1_000, balance(w));
    }

    @Test
    void moneyMovementWithoutKeyIsRejected() throws Exception {
        long w = newWallet("No key");
        ResponseEntity<String> r = topUp(w, 1_000, newCardToken(), null);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", read(r).get("error").asText());
        assertEquals(0, balance(w));
    }

    @Test
    void concurrentRetriesOfOneKeyCreditExactlyOnce() throws Exception {
        long w = newWallet("Same key race");
        String token = newCardToken();
        String k = key();
        List<Integer> statuses = race(20, i -> topUp(w, 1_000, token, k).getStatusCode().value());

        assertTrue(statuses.contains(201));
        assertTrue(statuses.stream().allMatch(s -> s == 201 || s == 409), "unexpected statuses " + statuses);
        assertEquals(1_000, balance(w));
        assertEquals(1, ledgerRows(w));
    }

    // ---------- transfers ----------

    @Test
    void insufficientFundsIsRejectedAndAudited() throws Exception {
        long a = newWallet("Empty");
        long b = newWallet("Payee");
        String k = key();
        ResponseEntity<String> r = transfer(a, b, 500, k);

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, r.getStatusCode());
        assertEquals("INSUFFICIENT_FUNDS", read(r).get("error").asText());
        assertEquals(0, balance(a));
        assertEquals(0, balance(b));
        assertTrue(audit.findTop200ByWalletIdOrderByIdDesc(a).stream().anyMatch(e ->
                e.getOutcome() == AuditEvent.Outcome.REJECTED && "INSUFFICIENT_FUNDS".equals(e.getDetail())
                        && k.equals(e.getIdempotencyKey())));
    }

    @Test
    void concurrentTransfersNeverOverdraw() throws Exception {
        long a = newWallet("Payer");
        long b = newWallet("Receiver");
        assertEquals(HttpStatus.CREATED, topUp(a, 100_000, newCardToken(), key()).getStatusCode());

        // 50 transfers of 10,000 race for a balance that covers exactly 10 of them.
        List<Integer> statuses = race(50, i -> transfer(a, b, 10_000, key()).getStatusCode().value());

        assertEquals(10, statuses.stream().filter(s -> s == 201).count());
        assertTrue(statuses.stream().allMatch(s -> s == 201 || s == 422), "unexpected statuses " + statuses);
        assertEquals(0, balance(a));
        assertEquals(100_000, balance(b));
        assertEquals(11, ledgerRows(a), "1 top-up + 10 debits");
        assertEquals(10, ledgerRows(b));
    }

    @Test
    void ledgerAndAuditRepositoriesCannotUpdateOrDelete() {
        for (Class<?> repo : List.of(LedgerRepository.class, AuditRepository.class)) {
            for (Method m : repo.getMethods()) {
                String n = m.getName().toLowerCase();
                assertFalse(n.startsWith("delete") || n.startsWith("update") || n.startsWith("remove"),
                        repo.getSimpleName() + " exposes " + m.getName());
            }
        }
    }

    // ---------- concurrency helper ----------

    @Test
    void wrongUrlOrMethodIsTheCallersErrorNotOurs() {
        assertEquals(HttpStatus.NOT_FOUND, post("/api/nothing-here", Map.of(), null).getStatusCode());
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, post("/api/audit", Map.of(), null).getStatusCode());
    }

    private interface Call { int run(int i) throws Exception; }

    private static List<Integer> race(int n, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int idx = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.run(idx);
                }));
            }
            start.countDown();
            List<Integer> out = new ArrayList<>();
            for (Future<Integer> f : futures) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
