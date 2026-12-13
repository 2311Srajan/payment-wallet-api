package com.srajan.wallet.service;

import com.srajan.wallet.domain.CardToken;
import com.srajan.wallet.repo.CardTokenRepository;
import com.srajan.wallet.security.CardRules;
import com.srajan.wallet.security.PanCipher;
import com.srajan.wallet.service.Dtos.CardResponse;
import com.srajan.wallet.service.Dtos.TokeniseCardRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.YearMonth;
import java.util.Base64;

/**
 * Swaps a card number for a random token. Following PCI DSS principles: the PAN is stored only
 * encrypted, only the last four digits are ever shown, and the CVV is validated but never stored.
 */
@Service
public class CardVaultService {

    private final CardTokenRepository repo;
    private final PanCipher cipher;
    private final AuditService audit;
    private final SecureRandom random = new SecureRandom();

    public CardVaultService(CardTokenRepository repo, PanCipher cipher, AuditService audit) {
        this.repo = repo;
        this.cipher = cipher;
        this.audit = audit;
    }

    @Transactional
    public CardResponse tokenise(TokeniseCardRequest req) {
        if (req == null || req.cardNumber() == null) throw ApiException.badRequest("INVALID_CARD", "cardNumber is required");
        String pan = req.cardNumber().replaceAll("[\\s-]", "");
        if (!pan.matches("\\d{13,19}") || !CardRules.luhnValid(pan)) {
            throw ApiException.badRequest("INVALID_CARD", "card number failed validation");
        }
        if (req.expiryMonth() == null || req.expiryYear() == null || req.expiryMonth() < 1 || req.expiryMonth() > 12
                || req.expiryYear() < 2000 || req.expiryYear() > 2099) {
            throw ApiException.badRequest("INVALID_EXPIRY", "expiry month/year are invalid");
        }
        if (YearMonth.of(req.expiryYear(), req.expiryMonth()).isBefore(YearMonth.now())) {
            throw ApiException.badRequest("CARD_EXPIRED", "card has expired");
        }
        if (req.cvv() == null || !req.cvv().matches("\\d{3,4}")) {
            throw ApiException.badRequest("INVALID_CVV", "cvv must be 3 or 4 digits");
        }
        // The CVV is not used beyond this point and is never persisted or logged.

        String token = "tok_" + randomId();
        CardToken saved = repo.save(new CardToken(token, cipher.encrypt(pan), pan.substring(pan.length() - 4),
                CardRules.brand(pan), req.expiryMonth(), req.expiryYear()));
        audit.success("CARD_TOKENISED", null, null, saved.masked(), null);
        return new CardResponse(saved.getToken(), saved.getBrand(), saved.getLast4(), saved.getExpiryMonth(), saved.getExpiryYear());
    }

    private String randomId() {
        byte[] b = new byte[18];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
