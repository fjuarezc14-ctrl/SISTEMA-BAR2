package com.percy.cursos.controller;

import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.PublicReservationAvailabilityResponse;
import com.percy.cursos.dto.PublicReservationRequest;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.service.ReservationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * Endpoints públicos (sin WhatsApp ni login) para reservas web con lista de invitados y pase QR.
 * Base URL: /api/v1/public/reservations
 */
@RestController
@RequestMapping("/api/v1/public/reservations")
public class PublicReservationController {

    private final ReservationService reservationService;

    public PublicReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @GetMapping("/availability")
    public ResponseEntity<PublicReservationAvailabilityResponse> availability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateTime) {
        return ResponseEntity.ok(reservationService.getAvailability(dateTime));
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> create(
            @Valid @RequestBody PublicReservationRequest req,
            HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) ip = request.getRemoteAddr();
        return ResponseEntity.status(HttpStatus.CREATED).body(reservationService.createPublicReservation(req, ip));
    }

    @GetMapping("/{codeOrToken}")
    public ResponseEntity<ReservationResponse> getPass(@PathVariable String codeOrToken) {
        return ResponseEntity.ok(reservationService.getPublicByCodeOrToken(codeOrToken));
    }
}
