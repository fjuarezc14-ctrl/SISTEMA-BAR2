package com.percy.cursos.controller;

import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.PublicReservationAvailabilityResponse;
import com.percy.cursos.dto.PublicReservationRequest;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.dto.UpdateReservationGuestsRequest;
import com.percy.cursos.service.KioskRateLimitService;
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
    private final KioskRateLimitService rateLimitService;

    public PublicReservationController(ReservationService reservationService, KioskRateLimitService rateLimitService) {
        this.reservationService = reservationService;
        this.rateLimitService = rateLimitService;
    }

    @GetMapping("/availability")
    public ResponseEntity<PublicReservationAvailabilityResponse> availability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateTime,
            @RequestParam(required = false) Integer partySize,
            HttpServletRequest request) {
        rateLimitService.checkReadAllowed(request.getRemoteAddr());
        return ResponseEntity.ok(reservationService.getAvailability(dateTime, partySize));
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> create(
            @Valid @RequestBody PublicReservationRequest req,
            HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        return ResponseEntity.status(HttpStatus.CREATED).body(reservationService.createPublicReservation(req, ip));
    }

    @GetMapping("/lookup")
    public ResponseEntity<ReservationResponse> lookup(
            @RequestParam String code,
            @RequestParam String phone,
            HttpServletRequest request) {
        return ResponseEntity.ok(reservationService.lookupPublicPass(code, phone, request.getRemoteAddr()));
    }

    @GetMapping("/payment-methods")
    public java.util.List<com.percy.cursos.service.PaymentGateway.Destination> paymentMethods() {
        return reservationService.paymentMethods();
    }

    @GetMapping("/checkout/{reference}")
    public ReservationResponse payment(@PathVariable String reference) {
        return reservationService.checkout(reference);
    }

    @PostMapping(value = "/checkout/{reference}/receipt", consumes = "multipart/form-data")
    public ReservationResponse receipt(@PathVariable String reference, @RequestParam String channel,
            @RequestParam org.springframework.web.multipart.MultipartFile file, HttpServletRequest request) {
        return reservationService.uploadReceipt(reference, channel, file, request.getRemoteAddr());
    }

    @GetMapping("/{token}")
    public ResponseEntity<ReservationResponse> getPass(@PathVariable String token) {
        return ResponseEntity.ok(reservationService.getPublicByToken(token));
    }

    @PostMapping("/{token}/cancel")
    public ResponseEntity<ReservationResponse> cancel(@PathVariable String token) {
        return ResponseEntity.ok(reservationService.cancelPublicReservation(token));
    }

    @PutMapping("/{token}/guests")
    public ResponseEntity<ReservationResponse> updateGuests(
            @PathVariable String token,
            @Valid @RequestBody UpdateReservationGuestsRequest req) {
        return ResponseEntity.ok(reservationService.updatePublicGuests(token, req.guests()));
    }
}
