package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.IssueTicketsRequest;
import com.percy.cursos.dto.IssuedTicketResponse;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.dto.ScanTicketRequest;
import com.percy.cursos.dto.ScanTicketResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.EventAndTicketService;
import com.percy.cursos.service.ReservationService;
import jakarta.validation.Valid;

/**
 * Controlador de Puerta y Recepción:
 * check-in nominal de reservas, emisión de entradas en puerta y escáner QR antifraude.
 * Base URL: /api/v1/door
 */
@RestController
@RequestMapping("/api/v1/door")
@PreAuthorize("hasAnyRole('ADMIN', 'HOST', 'CAJERO')")
public class DoorControlController {

    private final ReservationService reservationService;
    private final EventAndTicketService ticketService;
    private final UsuarioRepository usuarioRepository;

    public DoorControlController(
            ReservationService reservationService,
            EventAndTicketService ticketService,
            UsuarioRepository usuarioRepository) {
        this.reservationService = reservationService;
        this.ticketService = ticketService;
        this.usuarioRepository = usuarioRepository;
    }

    @GetMapping("/reservations")
    public ResponseEntity<List<ReservationResponse>> searchReservations(@RequestParam(required = false) String query) {
        return ResponseEntity.ok(reservationService.searchForDoor(query));
    }

    @GetMapping("/reservations/lookup")
    public ResponseEntity<List<ReservationResponse>> findReservationPass(@RequestParam String tokenOrCode) {
        return ResponseEntity.ok(reservationService.findReservationPass(tokenOrCode));
    }

    @PostMapping("/reservations/{reservationId}/guests/{guestId}/check-in")
    public ResponseEntity<ReservationResponse> checkInGuest(
            @PathVariable Integer reservationId,
            @PathVariable Integer guestId,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.checkInGuest(reservationId, guestId, resolveUser(authentication)));
    }

    @PostMapping("/reservations/{reservationId}/cancel")
    public ResponseEntity<ReservationResponse> cancelReservation(
            @PathVariable Integer reservationId,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.cancelReservation(reservationId, resolveUser(authentication)));
    }

    @GetMapping("/tickets")
    public ResponseEntity<List<IssuedTicketResponse>> listRecentTickets() {
        return ResponseEntity.ok(ticketService.listRecentTickets());
    }

    @PostMapping("/tickets/issue")
    public ResponseEntity<List<IssuedTicketResponse>> issueTickets(
            @Valid @RequestBody IssueTicketsRequest req,
            Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ticketService.issueTickets(req, resolveUser(authentication), isAdmin));
    }

    @PostMapping("/tickets/scan")
    public ResponseEntity<ScanTicketResponse> scanTicket(
            @Valid @RequestBody ScanTicketRequest req,
            Authentication authentication) {
        return ResponseEntity.ok(ticketService.scanTicket(req, resolveUser(authentication)));
    }

    private Usuario resolveUser(Authentication authentication) {
        return usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    }
}
