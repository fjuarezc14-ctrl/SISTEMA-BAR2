package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.BarEventCreateRequest;
import com.percy.cursos.dto.BarEventResponse;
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

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BarEventResponse> updateStatus(
            @PathVariable Integer id,
            @RequestParam BarEventStatus status) {
        return ResponseEntity.ok(service.updateEventStatus(id, status));
    }
}
