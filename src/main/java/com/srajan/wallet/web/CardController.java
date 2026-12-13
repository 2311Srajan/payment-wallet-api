package com.srajan.wallet.web;

import com.srajan.wallet.service.CardVaultService;
import com.srajan.wallet.service.Dtos.CardResponse;
import com.srajan.wallet.service.Dtos.TokeniseCardRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cards")
public class CardController {

    private final CardVaultService vault;

    public CardController(CardVaultService vault) { this.vault = vault; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CardResponse tokenise(@RequestBody TokeniseCardRequest req) {
        return vault.tokenise(req);
    }
}
