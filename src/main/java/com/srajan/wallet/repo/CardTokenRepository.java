package com.srajan.wallet.repo;

import com.srajan.wallet.domain.CardToken;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

public interface CardTokenRepository extends Repository<CardToken, String> {
    CardToken save(CardToken token);
    Optional<CardToken> findById(String token);
    List<CardToken> findAll();
}
