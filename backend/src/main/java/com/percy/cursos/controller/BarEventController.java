package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.BarEventCreateRequest;
import com.percy.cursos.dto.BarEventResponse;
import com.percy.cursos.dto.BarEventUpdateRequest;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.service.EventAndTicketService;
import jakarta.validation.Valid;

/**
 * Gestión de eventos y tarifas de entrada.
 * Base URL: /api/v1/events
 */
@RestController
@RequestMapping("/api/v1/events")
public class BarEventController {

    private final EventAndTicketService service;

    public BarEventController(EventAndTicketService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST', 'CAJERO')")
    public ResponseEntity<List<BarEventResponse>> list() {
        return ResponseEntity.ok(service.listEvents());
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> create(@Valid @RequestBody BarEventCreateRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createEvent(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> update(@PathVariable Integer id, @Valid @RequestBody BarEventUpdateRequest req) {
        return ResponseEntity.ok(service.updateEvent(id, req));
    }

    @PostMapping("/{id}/tiers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> createTier(
            @PathVariable Integer id, @Valid @RequestBody BarEventCreateRequest.TierInput req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createTier(id, req));
    }

    @PutMapping("/{id}/tiers/{tierId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> updateTier(@PathVariable Integer id, @PathVariable Integer tierId,
            @Valid @RequestBody BarEventCreateRequest.TierInput req) {
        return ResponseEntity.ok(service.updateTier(id, tierId, req));
    }

    @PatchMapping("/{id}/tiers/{tierId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> updateTierStatus(@PathVariable Integer id, @PathVariable Integer tierId,
            @RequestParam boolean active) {
        return ResponseEntity.ok(service.updateTierStatus(id, tierId, active));
    }

    @DeleteMapping("/{id}/tiers/{tierId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> deleteTier(@PathVariable Integer id, @PathVariable Integer tierId) {
        return ResponseEntity.ok(service.deleteTier(id, tierId));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> updateStatus(
            @PathVariable Integer id,
            @RequestParam BarEventStatus status) {
        return ResponseEntity.ok(service.updateEventStatus(id, status));
    }
}
