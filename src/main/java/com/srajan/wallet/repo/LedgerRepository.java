package com.srajan.wallet.repo;

import com.srajan.wallet.domain.LedgerEntry;
import org.springframework.data.repository.Repository;

import java.util.List;

/** Insert and read only: there is no update or delete method on purpose. */
public interface LedgerRepository extends Repository<LedgerEntry, Long> {
    LedgerEntry save(LedgerEntry entry);
    List<LedgerEntry> findByWalletIdOrderByIdDesc(Long walletId);
    List<LedgerEntry> findAll();
    long count();
}
