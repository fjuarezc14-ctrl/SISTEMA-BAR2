package com.percy.cursos.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.PublicReservationAvailabilityResponse;
import com.percy.cursos.dto.PublicReservationRequest;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationStatus;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.util.InputSanitizer;

/**
 * Gestión de reservas web sin WhatsApp, con lista nominal de invitados,
 * validación anti-solapamiento de mesas y check-in individual en puerta.
 */
@Service
@Transactional
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);
    private static final long OVERLAP_MINUTES = 120L;
    private static final long EARLY_CHECKIN_HOURS = 4L;

    private final ReservationRepository reservationRepository;
    private final MesaRepository mesaRepository;
    private final TableSessionRepository tableSessionRepository;
    private final BarEventRepository barEventRepository;
    private final KioskRateLimitService rateLimitService;
    private final com.percy.cursos.repository.IssuedTicketRepository tickets;

    public ReservationService(
            ReservationRepository reservationRepository,
            MesaRepository mesaRepository,
            TableSessionRepository tableSessionRepository,
            BarEventRepository barEventRepository,
            KioskRateLimitService rateLimitService, com.percy.cursos.repository.IssuedTicketRepository tickets) {
        this.tickets = tickets;
        this.reservationRepository = reservationRepository;
        this.mesaRepository = mesaRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.barEventRepository = barEventRepository;
        this.rateLimitService = rateLimitService;
    }

    @Transactional(readOnly = true)
    public PublicReservationAvailabilityResponse getAvailability(LocalDateTime requestedDateTime) {
        LocalDateTime target = requestedDateTime != null ? requestedDateTime : LocalDateTime.now().plusHours(1);
        LocalDateTime from = target.minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = target.plusMinutes(OVERLAP_MINUTES);

        Set<Integer> reservedTableIds = reservationRepository.findActiveTableReservationsBetween(from, to).stream()
                .map(r -> r.getMesa().getId())
                .collect(Collectors.toSet());

        List<PublicReservationAvailabilityResponse.AvailableTable> tables = mesaRepository.findAllByOrderByNumeroMesaAsc().stream()
                .map(m -> new PublicReservationAvailabilityResponse.AvailableTable(
                        m.getId(),
                        m.getNumeroMesa(),
                        m.getCapacidad(),
                        !reservedTableIds.contains(m.getId())))
                .toList();

        return new PublicReservationAvailabilityResponse(target.toString(), tables);
    }

    public ReservationResponse createPublicReservation(PublicReservationRequest req, String clientIp) {
        rateLimitService.checkAllowed(clientIp);
        if (req.reservationDateTime().isBefore(LocalDateTime.now())) {
            throw new BadRequestException("La fecha y hora de la reserva no pueden estar en el pasado");
        }
        if (req.guests().size() != req.partySize()
                || req.guests().stream().filter(PublicReservationRequest.GuestInput::isHost).count() != 1) {
            throw new BadRequestException("Incluye a todos los asistentes y marca exactamente un titular");
        }

        String contactName = cleanRequired(req.contactName(), "El nombre de contacto es obligatorio", 100);
        String contactPhone = cleanRequired(req.contactPhone(), "El teléfono de contacto es obligatorio", 25);

        Mesa mesa = null;
        LocalDateTime from = req.reservationDateTime().minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = req.reservationDateTime().plusMinutes(OVERLAP_MINUTES);
        if (req.mesaId() != null) {
            mesaRepository.lockForReservation(req.mesaId());
            mesa = mesaRepository.findById(req.mesaId())
                    .orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada con ID: " + req.mesaId()));
            if (mesa.getCapacidad() == null || mesa.getCapacidad() < req.partySize()) {
                throw new ConflictException("La mesa no tiene capacidad para todo el grupo");
            }
            if (!reservationRepository.findOverlappingForTable(mesa.getId(), from, to).isEmpty()) {
                throw new ConflictException("La " + mesa.getNumeroMesa()
                        + " ya tiene una reserva confirmada cerca de ese horario");
            }
        } else {
            // "Cualquier mesa disponible": asigna una mesa real con capacidad y sin solapamiento
            List<Mesa> candidates = mesaRepository.findAllByOrderByNumeroMesaAsc().stream()
                    .filter(m -> m.getCapacidad() != null && m.getCapacidad() >= req.partySize())
                    .sorted(java.util.Comparator.comparingInt(Mesa::getCapacidad))
                    .toList();
            for (Mesa candidate : candidates) {
                mesaRepository.lockForReservation(candidate.getId());
                if (reservationRepository.findOverlappingForTable(candidate.getId(), from, to).isEmpty()) {
                    mesa = candidate;
                    break;
                }
            }
            if (mesa == null) {
                throw new ConflictException("No hay mesas disponibles para " + req.partySize()
                        + " personas en ese horario. Prueba otro horario.");
            }
        }

        Reservation reservation = new Reservation();
        reservation.setContactName(contactName);
        reservation.setContactPhone(contactPhone);
        reservation.setReservationDateTime(req.reservationDateTime());
        reservation.setPartySize(req.partySize());
        reservation.setMesa(mesa);
        reservation.setZonePreference(truncate(InputSanitizer.cleanText(req.zonePreference()), 50));
        reservation.setNotes(truncate(InputSanitizer.cleanText(req.notes()), 200));
        reservation.setStatus(ReservationStatus.CONFIRMED);

        for (PublicReservationRequest.GuestInput gi : req.guests()) {
            String guestName = cleanRequired(gi.guestName(), "Todos los invitados deben tener nombre", 100);
            String doc = truncate(InputSanitizer.cleanText(gi.documentNumber()), 15);
            reservation.addGuest(new ReservationGuest(guestName, doc, gi.isHost()));
        }

        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_created code={} partySize={} mesa={}",
                saved.getReservationCode(), saved.getPartySize(),
                mesa != null ? mesa.getNumeroMesa() : "sin-mesa");
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public ReservationResponse getPublicByToken(String token) {
        Reservation reservation = reservationRepository.findByQrToken(token.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        return toResponse(reservation);
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> searchForDoor(String query) {
        String q = InputSanitizer.cleanText(query);
        List<Reservation> list = (q == null)
                ? reservationRepository.findByStatusInOrderByReservationDateTimeAsc(
                        List.of(ReservationStatus.CONFIRMED, ReservationStatus.PARTIAL_CHECKIN, ReservationStatus.COMPLETED_CHECKIN))
                : reservationRepository.searchDoorReservations(q);
        return list.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> findReservationPass(String tokenOrCode) {
        String code = tokenOrCode.trim();
        return reservationRepository.findByQrToken(code)
                .or(() -> reservationRepository.findByReservationCodeIgnoreCase(code))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Marca el ingreso individual de un invitado en puerta.
     * Al ingresar el primer invitado, ocupa la mesa asignada y abre su TableSession.
     */
    public ReservationResponse checkInGuest(Integer reservationId, Integer guestId, Usuario doorOperator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));

        if (reservation.getStatus() == ReservationStatus.CANCELLED || reservation.getStatus() == ReservationStatus.NO_SHOW) {
            throw new ConflictException("La reserva está " + reservation.getStatus() + " y no admite ingresos");
        }

        ReservationGuest guest = reservation.getGuests().stream()
                .filter(g -> g.getId().equals(guestId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Invitado no encontrado en esta reserva"));

        if (guest.isCheckedIn()) {
            return toResponse(reservation);
        }

        boolean wasFirstCheckIn = reservation.getGuests().stream().noneMatch(ReservationGuest::isCheckedIn);
        LocalDateTime now = LocalDateTime.now();
        if (wasFirstCheckIn && now.isBefore(reservation.getReservationDateTime().minusHours(EARLY_CHECKIN_HOURS))) {
            throw new ConflictException("Aún es muy pronto para hacer check-in de esta reserva ("
                    + reservation.getReservationDateTime().toLocalDate() + ")");
        }
        if (wasFirstCheckIn && isGracePeriodOver(reservation, now)) {
            throw new ConflictException("Ya pasó el tiempo de tolerancia de la reserva");
        }

        guest.setCheckedIn(true);
        guest.setCheckedInAt(LocalDateTime.now());
        guest.setCheckedInBy(doorOperator);

        long totalChecked = reservation.getGuests().stream().filter(ReservationGuest::isCheckedIn).count();
        reservation.setStatus(totalChecked >= reservation.getGuests().size()
                ? ReservationStatus.COMPLETED_CHECKIN
                : ReservationStatus.PARTIAL_CHECKIN);

        // Si hay evento activo hoy, sumar +1 al aforo en vivo
        barEventRepository.lockForGuestAdmission(LocalDate.now(), BarEventStatus.ACTIVE)
                .stream().findFirst().ifPresent(ev -> {
                    if (ev.getCurrentAttendance() + tickets.countByTierEventIdAndStatus(ev.getId(),
                            com.percy.cursos.model.IssuedTicketStatus.VALID) >= ev.getMaxCapacity()) {
                        throw new ConflictException("Aforo máximo alcanzado");
                    }
                    ev.setCurrentAttendance(ev.getCurrentAttendance() + 1);
                    barEventRepository.save(ev);
                });

        // Al llegar el primer integrante del grupo, se ocupa la mesa asignada
        if (wasFirstCheckIn && reservation.getMesa() != null) {
            Mesa mesa = reservation.getMesa();
            mesaRepository.lockForReservation(mesa.getId());
            if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())
                    || tableSessionRepository.findCurrentByMesaId(mesa.getId()).isPresent()) {
                throw new ConflictException("La mesa de esta reserva aún está ocupada");
            }
            mesa.setEstado("OCUPADA");
            mesaRepository.save(mesa);
            TableSession session = new TableSession(mesa, null, TableSessionStatus.WAITING_WAITER);
            session.setReservation(reservation);
            tableSessionRepository.save(session);
        }

        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_guest_checkin code={} guest={} status={} by={}",
                saved.getReservationCode(), guest.getGuestName(), saved.getStatus(), doorOperator.getUsername());
        return toResponse(saved);
    }

    public ReservationResponse cancelReservation(Integer reservationId, Usuario operator) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (reservation.getStatus() == ReservationStatus.PARTIAL_CHECKIN
                || reservation.getStatus() == ReservationStatus.COMPLETED_CHECKIN) {
            throw new ConflictException("No se puede cancelar una reserva que ya tiene invitados dentro del local");
        }
        reservation.setStatus(ReservationStatus.CANCELLED);
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_cancelled code={} by={}", saved.getReservationCode(), operator.getUsername());
        return toResponse(saved);
    }

    /** Marca automáticamente como NO_SHOW las reservas vencidas sin ningún check-in. */
    @Scheduled(fixedDelay = 300000)
    public void expireNoShowReservations() {
        LocalDateTime now = LocalDateTime.now();
        List<Reservation> confirmed = reservationRepository.findByStatusInOrderByReservationDateTimeAsc(
                List.of(ReservationStatus.CONFIRMED));
        int expired = 0;
        for (Reservation r : confirmed) {
            if (isGracePeriodOver(r, now)
                    && r.getGuests().stream().noneMatch(ReservationGuest::isCheckedIn)) {
                r.setStatus(ReservationStatus.NO_SHOW);
                reservationRepository.save(r);
                expired++;
            }
        }
        if (expired > 0) {
            log.info("event=reservations_marked_noshow count={}", expired);
        }
    }

    private boolean isGracePeriodOver(Reservation reservation, LocalDateTime now) {
        int grace = reservation.getGraceMinutes() != null ? reservation.getGraceMinutes() : 30;
        return !now.isBefore(reservation.getReservationDateTime().plusMinutes(grace));
    }

    private ReservationResponse toResponse(Reservation r) {
        int checkedInCount = (int) r.getGuests().stream().filter(ReservationGuest::isCheckedIn).count();
        List<ReservationResponse.GuestView> guests = r.getGuests().stream()
                .map(g -> new ReservationResponse.GuestView(
                        g.getId(),
                        g.getGuestName(),
                        g.getDocumentNumber(),
                        g.isHost(),
                        g.isCheckedIn(),
                        g.getCheckedInAt()))
                .toList();

        return new ReservationResponse(
                r.getId(),
                r.getReservationCode(),
                r.getQrToken(),
                r.getContactName(),
                r.getContactPhone(),
                r.getReservationDateTime(),
                r.getPartySize(),
                r.getMesa() != null ? r.getMesa().getId() : null,
                r.getMesa() != null ? r.getMesa().getNumeroMesa() : null,
                r.getZonePreference(),
                r.getNotes(),
                r.getStatus().name(),
                r.getGraceMinutes(),
                checkedInCount,
                r.getCreatedAt(),
                guests);
    }

    private String cleanRequired(String raw, String message, int maxLen) {
        String cleaned = InputSanitizer.cleanText(raw);
        if (cleaned == null) {
            throw new BadRequestException(message);
        }
        return truncate(cleaned, maxLen);
    }

    private String truncate(String val, int maxLen) {
        return (val != null && val.length() > maxLen) ? val.substring(0, maxLen) : val;
    }
}
