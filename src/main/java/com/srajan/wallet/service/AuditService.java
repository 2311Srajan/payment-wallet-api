package com.srajan.wallet.service;

import com.srajan.wallet.domain.AuditEvent;
import com.srajan.wallet.domain.AuditEvent.Outcome;
import com.srajan.wallet.repo.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AuditService {

    private final AuditRepository repo;

    public AuditService(AuditRepository repo) { this.repo = repo; }

    /** Written in the same transaction as the money movement, so it commits or rolls back with it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void success(String action, Long walletId, Long amount, String detail, String key) {
        repo.save(new AuditEvent(action, walletId, amount, Outcome.SUCCESS, detail, key));
    }

    /** Rejections are recorded in their own transaction, after the failed one has rolled back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void rejected(String action, Long walletId, Long amount, String reason, String key) {
        repo.save(new AuditEvent(action, walletId, amount, Outcome.REJECTED, reason, key));
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> recent(Long walletId) {
        return walletId == null ? repo.findTop200ByOrderByIdDesc() : repo.findTop200ByWalletIdOrderByIdDesc(walletId);
    }
}
