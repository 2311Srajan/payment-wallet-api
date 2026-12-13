package com.srajan.wallet.web;

import com.srajan.wallet.domain.AuditEvent;
import com.srajan.wallet.service.AuditService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) { this.audit = audit; }

    @GetMapping
    public List<AuditEvent> recent(@RequestParam(required = false) Long walletId) {
        return audit.recent(walletId);
    }
}
