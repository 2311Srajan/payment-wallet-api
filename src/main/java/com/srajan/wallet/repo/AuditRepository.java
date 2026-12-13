package com.srajan.wallet.repo;

import com.srajan.wallet.domain.AuditEvent;
import org.springframework.data.repository.Repository;

import java.util.List;

/** Append-only: save and read, no update or delete. */
public interface AuditRepository extends Repository<AuditEvent, Long> {
    AuditEvent save(AuditEvent event);
    List<AuditEvent> findTop200ByOrderByIdDesc();
    List<AuditEvent> findTop200ByWalletIdOrderByIdDesc(Long walletId);
    List<AuditEvent> findAll();
}
