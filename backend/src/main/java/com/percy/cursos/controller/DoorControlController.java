package com.percy.cursos.controller;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.ApproveReservationRequest;
import com.percy.cursos.dto.DoorAuditEventResponse;
import com.percy.cursos.dto.DoorTableAvailabilityResponse;
import com.percy.cursos.dto.IssueTicketsRequest;
import com.percy.cursos.dto.IssuedTicketResponse;
import com.percy.cursos.dto.PublicReservationRequest;
import com.percy.cursos.dto.ReassignTableRequest;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.dto.ScanTicketRequest;
import com.percy.cursos.dto.ScanTicketResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.DoorAuditService;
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
    private final DoorAuditService doorAuditService;

    public DoorControlController(
            ReservationService reservationService,
            EventAndTicketService ticketService,
            UsuarioRepository usuarioRepository,
            DoorAuditService doorAuditService) {
        this.reservationService = reservationService;
        this.ticketService = ticketService;
        this.usuarioRepository = usuarioRepository;
        this.doorAuditService = doorAuditService;
    }

    @GetMapping("/status")
    public ReservationService.DoorStatus status() {
        return reservationService.doorStatus();
    }

    @GetMapping("/audit")
    @PreAuthorize("hasRole('ADMIN')")
    public List<DoorAuditEventResponse> audit() {
        return doorAuditService.listRecent();
    }

    @GetMapping("/payments")
    public List<ReservationResponse> payments() {
        return reservationService.reviews();
    }

    @PostMapping("/payments/{id}")
    public ReservationResponse review(@PathVariable Integer id,
            @Valid @RequestBody com.percy.cursos.service.ReservationPayments.Review review, Authentication authentication) {
        return reservationService.review(id, review, resolveUser(authentication));
    }

    @GetMapping("/reservations")
    public ResponseEntity<List<ReservationResponse>> searchReservations(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return ResponseEntity.ok(reservationService.searchForDoor(query, includeInactive));
    }

    @PostMapping("/reservations")
    public ResponseEntity<ReservationResponse> createReservation(
            @Valid @RequestBody PublicReservationRequest req,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reservationService.createDoorReservation(req, resolveUser(authentication)));
    }

    @GetMapping("/reservations/tables")
    public ResponseEntity<DoorTableAvailabilityResponse> getTableAvailability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateTime,
            @RequestParam(required = false) Integer excludeReservationId) {
        return ResponseEntity.ok(reservationService.getDoorTableAvailability(dateTime, excludeReservationId));
    }

    @GetMapping("/reservations/lookup")
    public ResponseEntity<List<ReservationResponse>> findReservationPass(@RequestParam String tokenOrCode,
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Door-Reason", required = false) String reason,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.findReservationPass(tokenOrCode, resolveUser(authentication), reason));
    }

    @PostMapping("/reservations/{reservationId}/guests/{guestId}/check-in")
    public ResponseEntity<ReservationResponse> checkInGuest(
            @PathVariable Integer reservationId,
            @PathVariable Integer guestId,
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Door-Reason", required = false) String reason,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.checkInGuest(reservationId, guestId, resolveUser(authentication), reason));
    }

    @PostMapping("/reservations/{reservationId}/check-in-all")
    public ResponseEntity<ReservationResponse> checkInAllGuests(
            @PathVariable Integer reservationId,
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Door-Reason", required = false) String reason,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.checkInAllGuests(reservationId, resolveUser(authentication), reason));
    }

    @PostMapping("/reservations/{reservationId}/guests")
    public ResponseEntity<ReservationResponse> addGuest(
            @PathVariable Integer reservationId,
            @Valid @RequestBody PublicReservationRequest.GuestInput req,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reservationService.addGuest(reservationId, req, resolveUser(authentication)));
    }

    @PatchMapping("/reservations/{reservationId}/table")
    public ResponseEntity<ReservationResponse> reassignTable(
            @PathVariable Integer reservationId,
            @Valid @RequestBody ReassignTableRequest req,
            Authentication authentication) {
        List<Integer> ids = (req.mesaIds() != null && !req.mesaIds().isEmpty())
                ? req.mesaIds()
                : (req.mesaId() != null ? List.of(req.mesaId()) : List.of());
        return ResponseEntity.ok(reservationService.reassignTables(reservationId, ids, resolveUser(authentication)));
    }

    @PostMapping("/reservations/{reservationId}/approve")
    public ResponseEntity<ReservationResponse> approveReservation(
            @PathVariable Integer reservationId,
            @RequestBody(required = false) ApproveReservationRequest req,
            Authentication authentication) {
        List<Integer> ids = req != null ? req.mesaIds() : null;
        java.math.BigDecimal minConsumption = req != null ? req.minConsumption() : null;
        return ResponseEntity.ok(reservationService.approveReservation(
                reservationId, ids, minConsumption, resolveUser(authentication)));
    }

    @PostMapping("/reservations/{reservationId}/no-show")
    public ResponseEntity<ReservationResponse> markNoShow(
            @PathVariable Integer reservationId,
            Authentication authentication) {
        return ResponseEntity.ok(reservationService.markNoShow(reservationId, resolveUser(authentication)));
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
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Door-Reason", required = false) String reason,
            Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (req.admitImmediately()) reservationService.requireDoor(resolveUser(authentication), reason, "issueTickets", null);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ticketService.issueTickets(req, resolveUser(authentication), isAdmin));
    }

    @PostMapping("/tickets/scan")
    public ResponseEntity<ScanTicketResponse> scanTicket(
            @Valid @RequestBody ScanTicketRequest req,
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Door-Reason", required = false) String reason,
            Authentication authentication) {
        Usuario operator = resolveUser(authentication);
        ReservationService.DoorStatus status = reservationService.requireDoor(operator, reason, "scanTicket", null);
        return ResponseEntity.ok(ticketService.scanTicket(req, operator, status.serviceDate()));
    }

    private Usuario resolveUser(Authentication authentication) {
        return usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    }
}
