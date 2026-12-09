package com.percy.cursos.controller;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.BarEventResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.service.EventAndTicketService;

/**
 * Cartelera y landing pública de eventos activos (/evento/:id).
 * Base URL: /api/v1/public/events
 */
@RestController
@RequestMapping("/api/v1/public/events")
public class PublicEventController {

    private static final ZoneId BAR_ZONE = ZoneId.of("America/Lima");

    private final EventAndTicketService eventService;

    public PublicEventController(EventAndTicketService eventService) {
        this.eventService = eventService;
    }

    @GetMapping
    public ResponseEntity<List<BarEventResponse>> listActiveEvents() {
        LocalDate today = LocalDate.now(BAR_ZONE);
        List<BarEventResponse> active = eventService.listEvents().stream()
                .filter(ev -> BarEventStatus.ACTIVE.name().equals(ev.status()))
                .filter(ev -> ev.eventDate() != null && !ev.eventDate().isBefore(today))
                .map(this::toPublicView)
                .toList();
        return ResponseEntity.ok(active);
    }

    @GetMapping("/{id}")
    public ResponseEntity<BarEventResponse> getPublicEvent(@PathVariable Integer id) {
        BarEventResponse ev = eventService.listEvents().stream()
                .filter(item -> id.equals(item.id()))
                .filter(item -> BarEventStatus.ACTIVE.name().equals(item.status()))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado o cerrado"));
        return ResponseEntity.ok(toPublicView(ev));
    }

    private BarEventResponse toPublicView(BarEventResponse ev) {
        return new BarEventResponse(
                ev.id(),
                ev.name(),
                ev.description(),
                ev.eventDate(),
                ev.startTime(),
                ev.endTime(),
                ev.maxCapacity(),
                ev.currentAttendance(),
                ev.status(),
                ev.tiers().stream().filter(BarEventResponse.TierView::active).toList(),
                ev.themeBadge(),
                ev.themeSubtitle(),
                ev.themeAccentColor(),
                ev.themeBgColor(),
                ev.themeTextColor(),
                ev.coverImageUrl());
    }
}
