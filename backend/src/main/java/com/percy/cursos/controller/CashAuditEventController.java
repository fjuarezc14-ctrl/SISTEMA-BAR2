package com.percy.cursos.controller;

import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.CashAuditEntry;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.repository.CashAuditEventRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

@RestController
@RequestMapping("/api/v1/cash-audit-events")
public class CashAuditEventController {
    private final CashAuditEventRepository events;

    public CashAuditEventController(CashAuditEventRepository events) {
        this.events = events;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public AuditPage list(@RequestParam(required = false) CashAuditEvent.Type eventType,
            @RequestParam(required = false) @Positive Integer cashRegisterId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        var result = events.search(eventType, cashRegisterId, PageRequest.of(page, size));
        return new AuditPage(result.getContent(), result.hasNext());
    }

    public record AuditPage(List<CashAuditEntry> items, boolean hasNext) {}
}
