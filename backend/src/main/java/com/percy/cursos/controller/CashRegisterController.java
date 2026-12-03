package com.percy.cursos.controller;

import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.CashRegisterCreateRequest;
import com.percy.cursos.dto.CashRegisterResponse;
import com.percy.cursos.dto.CashRegisterUpdateRequest;
import com.percy.cursos.dto.ConsolidatedSummaryResponse;
import com.percy.cursos.service.CashRegisterService;
import com.percy.cursos.service.ConsolidatedSummaryService;
import jakarta.validation.Valid;

/**
 * Cajas del local (Multicaja) y Consolidado General.
 * Base URL: /api/v1/cash-registers
 */
@RestController
@RequestMapping("/api/v1/cash-registers")
public class CashRegisterController {

    private final CashRegisterService cashRegisterService;
    private final ConsolidatedSummaryService consolidatedSummaryService;

    public CashRegisterController(CashRegisterService cashRegisterService, ConsolidatedSummaryService consolidatedSummaryService) {
        this.cashRegisterService = cashRegisterService;
        this.consolidatedSummaryService = consolidatedSummaryService;
    }

    // Cajas con su ocupación (el cajero la usa para elegir una caja libre al abrir turno).
    // includeInactive solo tiene efecto para el Administrador.
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public ResponseEntity<List<CashRegisterResponse>> list(
            @RequestParam(defaultValue = "false") boolean includeInactive,
            Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return ResponseEntity.ok(cashRegisterService.list(includeInactive && isAdmin));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CashRegisterResponse> create(@Valid @RequestBody CashRegisterCreateRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cashRegisterService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CashRegisterResponse> update(@PathVariable Integer id, @Valid @RequestBody CashRegisterUpdateRequest req) {
        return ResponseEntity.ok(cashRegisterService.update(id, req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable Integer id) {
        cashRegisterService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // Consolidado General Multicaja: por defecto el día de hoy (from/to en formato ISO yyyy-MM-dd)
    @GetMapping("/consolidated-summary")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ConsolidatedSummaryResponse> consolidatedSummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(consolidatedSummaryService.build(from, to));
    }
}
