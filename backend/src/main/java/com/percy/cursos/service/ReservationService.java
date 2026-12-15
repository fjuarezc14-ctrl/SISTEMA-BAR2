package com.percy.cursos.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.DoorTableAvailabilityResponse;
import com.percy.cursos.dto.PublicReservationAvailabilityResponse;
import com.percy.cursos.dto.PublicReservationRequest;
import com.percy.cursos.dto.ReservationResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.TableUnavailableException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.PaymentMode;
import com.percy.cursos.model.ReservationDateBlock;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationPolicy;
import com.percy.cursos.model.ReservationStatus;
import com.percy.cursos.model.ReservationZone;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.TicketTier;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ReservationDateBlockRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.ReservationZoneRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.util.InputSanitizer;

/**
 * Gestión de reservas web y en puerta:
 * zonas/salones, aforo flexible, reservas multi-mesa, flujo de aprobación y check-in nominal.
 */
@Service
@Transactional
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);
    private static final long OVERLAP_MINUTES = 120L;
    private final ReservationPayments payments;

    private final ReservationRepository reservationRepository;
    private final MesaRepository mesaRepository;
    private final TableSessionRepository tableSessionRepository;
    private final BarEventRepository barEventRepository;
    private final ReservationZoneRepository zoneRepository;
    private final ReservationPolicyRepository policyRepository;
    private final ReservationDateBlockRepository dateBlockRepository;
    private final KioskRateLimitService rateLimitService;
    private final com.percy.cursos.repository.IssuedTicketRepository tickets;
    private final DoorAuditService doorAuditService;

    public ReservationService(
            ReservationRepository reservationRepository,
            MesaRepository mesaRepository,
            TableSessionRepository tableSessionRepository,
            BarEventRepository barEventRepository,
            ReservationZoneRepository zoneRepository,
            ReservationPolicyRepository policyRepository,
            ReservationDateBlockRepository dateBlockRepository,
            KioskRateLimitService rateLimitService,
            com.percy.cursos.repository.IssuedTicketRepository tickets,
            ReservationPayments payments,
            DoorAuditService doorAuditService) {
        this.payments = payments;
        this.tickets = tickets;
        this.reservationRepository = reservationRepository;
        this.mesaRepository = mesaRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.barEventRepository = barEventRepository;
        this.zoneRepository = zoneRepository;
        this.policyRepository = policyRepository;
        this.dateBlockRepository = dateBlockRepository;
        this.rateLimitService = rateLimitService;
        this.doorAuditService = doorAuditService;
    }

    @Transactional(readOnly = true)
    public PublicReservationAvailabilityResponse getAvailability(LocalDateTime requestedDateTime, Integer partySize) {
        LocalDateTime target = requestedDateTime != null ? requestedDateTime : LocalDateTime.now();
        LocalDate targetDate = target.toLocalDate();
        if (targetDate.isAfter(LocalDate.now().plusDays(180))) {
            throw new BadRequestException("Solo puedes consultar disponibilidad hasta 180 días adelante.");
        }
        LocalDateTime from = target.minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = target.plusMinutes(OVERLAP_MINUTES);

        ReservationPolicy policy = getPolicyOrDefault();
        checkBookingCutoff(policy, targetDate, LocalDateTime.now());
        Set<Integer> reservedTableIds = collectReservedTableIds(from, to, null);

        List<Mesa> allReservableTables = mesaRepository.findAllByOrderByNumeroMesaAsc().stream()
                .filter(Mesa::isReservable)
                .toList();

        List<PublicReservationAvailabilityResponse.AvailableTable> tables = allReservableTables.stream()
                .map(m -> new PublicReservationAvailabilityResponse.AvailableTable(
                        m.getId(),
                        m.getNumeroMesa(),
                        m.getCapacidad(),
                        m.getCapacidadMaximaEfectiva(),
                        resolveTableZoneName(m),
                        !reservedTableIds.contains(m.getId())))
                .toList();

        List<ReservationDateBlock> blocks = dateBlockRepository.findByBlockDateAndActiveTrue(targetDate);
        ReservationDateBlock fullBlock = blocks.stream().filter(b -> b.getZone() == null).findFirst().orElse(null);

        List<ReservationZone> activeZones = zoneRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc();
        List<PublicReservationAvailabilityResponse.ZoneAvailability> zoneViews = activeZones.stream()
                .map(z -> buildZoneAvailability(z, allReservableTables, reservedTableIds, blocks, fullBlock, partySize))
                .toList();

        PublicReservationAvailabilityResponse.EventNotice eventNotice = findEventNotice(targetDate);
        PublicReservationAvailabilityResponse.PolicySummary policySummary = new PublicReservationAvailabilityResponse.PolicySummary(
                policy.getAutoConfirmMaxPartySize(),
                policy.getMaxPartySize(),
                policy.getDefaultGraceMinutes(),
                policy.getDefaultPricingNotice(),
                policy.getDressCodeText(),
                policy.getEntryRulesText(),
                policy.getBirthdayPerkText(),
                policy.getOpenDaysList(),
                policy.getOpeningTime(),
                policy.getArrivalCutoffTime(),
                policy.getNoShowPolicyText(),
                policy.getWhatsappContactPhone(), policy.getBookingCutoffTime(), policy.getPaymentHoldMinutes(),
                policy.getRefundDeadlineHours(), policy.getDoorToleranceMinutes());

        boolean closedBySchedule = !policy.getOpenDaysList().contains(targetDate.getDayOfWeek().name());
        boolean isBlocked = fullBlock != null || closedBySchedule;
        String resolvedBlockReason = fullBlock != null
                ? fullBlock.getReason()
                : (closedBySchedule ? "El local no atiende reservas en este día de la semana." : null);

        return new PublicReservationAvailabilityResponse(
                target.toString(),
                isBlocked,
                resolvedBlockReason,
                eventNotice,
                policySummary,
                zoneViews,
                tables);
    }

    private ReservationZone validateZone(List<Mesa> tables, LocalDate date) {
        var names = tables.stream().map(this::resolveTableZoneName).distinct().toList();
        if (names.size() > 1) throw new ConflictException("Selecciona mesas de una sola zona.");
        if (tables.stream().anyMatch(m -> !m.isReservable())) throw new TableUnavailableException();
        var zone = zoneRepository.findByNameIgnoreCase(names.getFirst()).orElse(null);
        if (zone != null && (!zone.isActive() || dateBlockRepository.findByBlockDateAndActiveTrue(date)
                .stream().anyMatch(block -> block.getZone() == null || block.getZone().getId().equals(zone.getId())))) {
            throw new TableUnavailableException();
        }
        return zone;
    }

    private void validateReassignment(Reservation r, List<Mesa> tables) {
        var zone = validateZone(tables, r.getReservationDateTime().toLocalDate());
        if ((r.getPaymentKind() != null || (zone != null && zone.getPaymentMode() != PaymentMode.NONE))
                && (r.getPaymentKind() == null || zone == null || !zone.getName().equalsIgnoreCase(r.getZonePreference()))) {
            throw new ConflictException("No se puede cambiar la tarifa de una reserva desde Puerta.");
        }
    }

    static void checkBookingCutoff(ReservationPolicy policy, LocalDate date, LocalDateTime now) {
        var cutoff = policy.getBookingCutoffTime();
        if (date.equals(now.toLocalDate()) && cutoff != null && !cutoff.isBlank()
                && !now.toLocalTime().isBefore(LocalTime.parse(cutoff))) {
            throw new ConflictException("BOOKING_CLOSED", "Ya cerraron las reservas de hoy. Elige otra fecha.");
        }
    }

    public ReservationResponse checkout(String reference) {
        return toResponse(payments.checkout(reference));
    }

    public List<PaymentGateway.Destination> paymentMethods() {
        return payments.destinations(getPolicyOrDefault());
    }

    public ReservationResponse uploadReceipt(String reference, String channel,
            org.springframework.web.multipart.MultipartFile file, String ip) {
        rateLimitService.checkAllowed(ip);
        return toResponse(payments.upload(reference, channel, file, getPolicyOrDefault()));
    }

    public List<ReservationResponse> reviews() {
        return reservationRepository.findAwaitingReview().stream().map(this::toResponse).toList();
    }

    public ReservationResponse review(Integer id, ReservationPayments.Review review, Usuario operator) {
        return toResponse(payments.review(id, review, operator, getPolicyOrDefault()));
    }

    public ReservationResponse createPublicReservation(PublicReservationRequest req, String clientIp) {
        rateLimitService.checkAllowed(clientIp);
        Reservation saved = createReservationInternal(req, false);
        log.info("event=reservation_created source=public code={} status={} partySize={} tables={}",
                saved.getReservationCode(), saved.getStatus(), saved.getPartySize(), formatTableNames(saved));
        return toResponse(saved);
    }

    public ReservationResponse createDoorReservation(PublicReservationRequest req, Usuario operator) {
        Reservation saved = createReservationInternal(req, true);
        log.info("event=reservation_created source=door code={} status={} partySize={} tables={} by={}",
                saved.getReservationCode(), saved.getStatus(), saved.getPartySize(),
                formatTableNames(saved), operator.getUsername());
        return toResponse(saved);
    }

    private Reservation createReservationInternal(PublicReservationRequest req, boolean fromDoor) {
        ReservationPolicy policy = getPolicyOrDefault();
        LocalDateTime now = LocalDateTime.now();
        if (fromDoor) {
            if (req.reservationDateTime().isBefore(now)) {
                throw new BadRequestException("La fecha y hora de la reserva no pueden estar en el pasado");
            }
        } else {
            LocalDate reqDate = req.reservationDateTime().toLocalDate();
            checkBookingCutoff(policy, reqDate, now);
            if (reqDate.isBefore(now.toLocalDate())) {
                throw new BadRequestException("La fecha de la reserva no puede estar en el pasado");
            }
            if (reqDate.equals(now.toLocalDate())) {
                LocalDateTime cutoffToday = computeCutoffDateTime(reqDate, policy);
                if (cutoffToday != null && !now.isBefore(cutoffToday)) {
                    throw new BadRequestException("El horario de reservas web para hoy ya cerró (hora límite: "
                            + policy.getArrivalCutoffTime() + ")");
                }
            }
        }
        if (req.partySize() > policy.getMaxPartySize()) {
            throw new BadRequestException("El máximo permitido por reserva es de " + policy.getMaxPartySize() + " personas");
        }
        if (req.guests().isEmpty() || req.guests().size() > req.partySize()) {
            throw new BadRequestException("La lista de invitados debe tener entre 1 y " + req.partySize() + " personas");
        }
        if (req.guests().stream().filter(PublicReservationRequest.GuestInput::isHost).count() != 1) {
            throw new BadRequestException("Debes marcar exactamente un titular en la lista de invitados");
        }

        String contactName = cleanRequired(req.contactName(), "El nombre de contacto es obligatorio", 100);
        String contactPhone = cleanRequired(req.contactPhone(), "El teléfono de contacto es obligatorio", 25);
        String zonePref = truncate(InputSanitizer.cleanText(req.zonePreference()), 50);

        LocalDate targetDate = req.reservationDateTime().toLocalDate();
        ReservationZone zone = zonePref != null ? zoneRepository.findByNameIgnoreCase(zonePref).orElse(null) : null;

        if (!fromDoor) {
            if (zone != null && !zone.isActive()) {
                throw new ConflictException("La zona seleccionada no está habilitada para reservas.");
            }
            if (!isWithinOpeningWindow(req.reservationDateTime().toLocalTime(), policy)) {
                throw new BadRequestException("La hora de la reserva debe estar entre "
                        + policy.getOpeningTime() + " y " + policy.getArrivalCutoffTime() + ".");
            }
            if (!policy.getOpenDaysList().contains(targetDate.getDayOfWeek().name())) {
                throw new ConflictException("El local no atiende reservas en el día seleccionado.");
            }
            LocalDateTime dayStart = targetDate.atStartOfDay();
            LocalDateTime dayEnd = targetDate.plusDays(1).atStartOfDay().minusNanos(1);
            boolean hasActiveForPhone = reservationRepository
                    .existsByContactPhoneAndReservationDateTimeBetweenAndStatusIn(
                            contactPhone,
                            dayStart,
                            dayEnd,
                            List.of(
                                    ReservationStatus.PENDING_PAYMENT,
                                    ReservationStatus.PENDING_APPROVAL,
                                    ReservationStatus.CONFIRMED,
                                    ReservationStatus.PARTIAL_CHECKIN));
            if (hasActiveForPhone) {
                throw new ConflictException(
                        "Ya tienes una reserva activa con este teléfono para esa fecha. Puedes consultarla con tu código.");
            }
            List<ReservationDateBlock> blocks = dateBlockRepository.findByBlockDateAndActiveTrue(targetDate);
            blocks.stream().filter(b -> b.getZone() == null).findFirst().ifPresent(b -> {
                throw new ConflictException("No hay reservas disponibles para esa fecha: " + b.getReason());
            });
            if (zone != null) {
                blocks.stream()
                        .filter(b -> b.getZone() != null && b.getZone().getId().equals(zone.getId()))
                        .findFirst()
                        .ifPresent(b -> {
                            throw new ConflictException("La zona " + zone.getName() + " está cerrada en esa fecha: " + b.getReason());
                        });
            }
        }

        LocalDateTime from = req.reservationDateTime().minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = req.reservationDateTime().plusMinutes(OVERLAP_MINUTES);

        List<Integer> explicitMesaIds = resolveRequestedMesaIds(req.mesaId(), req.mesaIds());
        List<Mesa> assignedTables = new ArrayList<>();
        boolean requiresApproval = !fromDoor && (req.partySize() > policy.getAutoConfirmMaxPartySize()
                || (zone != null && zone.isRequiresApproval()));

        if (!explicitMesaIds.isEmpty()) {
            assignedTables = lockAndValidateTables(explicitMesaIds, req.partySize(), from, to, null);
        } else {
            assignedTables = findBestTableCombination(req.partySize(), zonePref, from, to);
            if (assignedTables.isEmpty() && !requiresApproval) {
                throw new TableUnavailableException();
            }
        }

        // La mesa determina el precio incluso si el cliente omite o cambia la zona.
        ReservationZone actual = assignedTables.isEmpty() ? zone : validateZone(assignedTables, targetDate);
        if (actual != null && actual.getPaymentMode() != PaymentMode.NONE) {
            if (assignedTables.isEmpty()) throw new TableUnavailableException();
            if (fromDoor) throw new ConflictException("Usa la reserva web para las zonas con pago obligatorio.");
            if (!req.reservationDateTime().toLocalTime().equals(LocalTime.parse(policy.getOpeningTime()))) {
                throw new BadRequestException("Selecciona la hora de apertura para esta reserva.");
            }
        } else if (zone != null && zone.getPaymentMode() != PaymentMode.NONE) {
            throw new ConflictException("La mesa no pertenece a la zona seleccionada.");
        }
        if (!fromDoor && actual != null && actual.isRequiresApproval()) requiresApproval = true;
        Reservation reservation = new Reservation();
        reservation.setContactName(contactName);
        reservation.setContactPhone(contactPhone);
        reservation.setReservationDateTime(req.reservationDateTime());
        reservation.setPartySize(req.partySize());
        reservation.setAssignedTables(assignedTables);
        reservation.setZonePreference(actual != null ? actual.getName() : zonePref);
        reservation.setOccasion(truncate(InputSanitizer.cleanText(req.occasion()), 50));
        reservation.setNotes(truncate(InputSanitizer.cleanText(req.notes()), 200));
        reservation.setGraceMinutes(resolveReservationGraceMinutes(req.reservationDateTime(), policy, fromDoor));
        reservation.setMinConsumption(actual != null && actual.getMinConsumption().compareTo(BigDecimal.ZERO) > 0
                ? actual.getMinConsumption()
                : null);

        PublicReservationAvailabilityResponse.EventNotice eventNotice = findEventNotice(targetDate);
        if (eventNotice != null && eventNotice.startingCoverPrice() != null
                && eventNotice.startingCoverPrice().compareTo(BigDecimal.ZERO) > 0) {
            reservation.setCoverPricePerPerson(eventNotice.startingCoverPrice());
        }

        reservation.setStatus(requiresApproval ? ReservationStatus.PENDING_APPROVAL : ReservationStatus.CONFIRMED);

        if (!fromDoor) checkBookingCutoff(policy, targetDate, LocalDateTime.now());
        if (actual != null && actual.getPaymentMode() != PaymentMode.NONE) {
            payments.hold(reservation, actual, policy, now);
        }

        for (PublicReservationRequest.GuestInput gi : req.guests()) {
            String guestName = cleanRequired(gi.guestName(), "Todos los invitados deben tener nombre", 100);
            String doc = truncate(InputSanitizer.cleanText(gi.documentNumber()), 15);
            reservation.addGuest(new ReservationGuest(guestName, doc, gi.isHost()));
        }

        return reservationRepository.save(reservation);
    }

    /**
     * Permite completar o actualizar la lista de invitados usando el qrToken antes del check-in.
     */
    public ReservationResponse updatePublicGuests(String qrToken, List<PublicReservationRequest.GuestInput> guestInputs) {
        Reservation reservation = reservationRepository.findLockedByQrToken(qrToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (reservation.getStatus() != ReservationStatus.PENDING_APPROVAL
                && reservation.getStatus() != ReservationStatus.CONFIRMED) {
            throw new ConflictException("La lista de invitados ya no puede modificarse en estado " + reservation.getStatus());
        }
        if (guestInputs == null || guestInputs.isEmpty() || guestInputs.size() > reservation.getPartySize()) {
            throw new BadRequestException("La lista debe tener entre 1 y " + reservation.getPartySize() + " invitados");
        }
        if (guestInputs.stream().filter(PublicReservationRequest.GuestInput::isHost).count() != 1) {
            throw new BadRequestException("Debe haber exactamente un titular en la lista");
        }

        reservation.getGuests().clear();
        for (PublicReservationRequest.GuestInput gi : guestInputs) {
            String guestName = cleanRequired(gi.guestName(), "Todos los invitados deben tener nombre", 100);
            String doc = truncate(InputSanitizer.cleanText(gi.documentNumber()), 15);
            reservation.addGuest(new ReservationGuest(guestName, doc, gi.isHost()));
        }
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_guests_updated code={} count={}", saved.getReservationCode(), saved.getGuests().size());
        return toResponse(saved);
    }

    /**
     * Aprueba una reserva pendiente asignando una o varias mesas y consumo mínimo opcional.
     */
    public ReservationResponse approveReservation(
            Integer reservationId,
            List<Integer> mesaIds,
            BigDecimal minConsumption,
            Usuario operator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));
        if (reservation.getStatus() != ReservationStatus.PENDING_APPROVAL) {
            throw new ConflictException("Solo se pueden aprobar reservas pendientes de aprobación");
        }

        LocalDateTime from = reservation.getReservationDateTime().minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = reservation.getReservationDateTime().plusMinutes(OVERLAP_MINUTES);

        if (mesaIds != null && !mesaIds.isEmpty()) {
            List<Mesa> chosen = lockAndValidateTables(mesaIds, reservation.getPartySize(), from, to, reservation.getId());
            reservation.setAssignedTables(chosen);
        } else if (reservation.getEffectiveTables().isEmpty()) {
            List<Mesa> autoTables = findBestTableCombination(
                    reservation.getPartySize(), reservation.getZonePreference(), from, to);
            if (autoTables.isEmpty()) {
                throw new ConflictException("Selecciona al menos una mesa disponible para aprobar esta reserva");
            }
            reservation.setAssignedTables(autoTables);
        } else {
            List<Integer> currentIds = reservation.getEffectiveTables().stream().map(Mesa::getId).toList();
            lockAndValidateTables(currentIds, reservation.getPartySize(), from, to, reservation.getId());
        }

        validateReassignment(reservation, reservation.getEffectiveTables());
        if (minConsumption != null) {
            reservation.setMinConsumption(minConsumption.compareTo(BigDecimal.ZERO) > 0 ? minConsumption : null);
        }
        reservation.setStatus(ReservationStatus.CONFIRMED);
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_approved code={} tables={} by={}",
                saved.getReservationCode(), formatTableNames(saved), operator.getUsername());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public ReservationResponse getPublicByToken(String token) {
        Reservation reservation = reservationRepository.findByQrToken(token.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        return toResponse(reservation);
    }

    /**
     * Consulta pública de pase por código de reserva y teléfono de contacto.
     */
    @Transactional(readOnly = true)
    public ReservationResponse lookupPublicPass(String code, String phone, String clientIp) {
        rateLimitService.checkAllowed(clientIp);
        String cleanCode = cleanRequired(code, "Ingresa el código de reserva", 20);
        String cleanPhone = cleanRequired(phone, "Ingresa el teléfono de contacto", 25);
        Reservation reservation = reservationRepository
                .findByReservationCodeIgnoreCaseAndContactPhone(cleanCode, cleanPhone)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No encontramos una reserva con ese código y teléfono."));
        return toResponse(reservation);
    }

    /**
     * Cancela una reserva desde el enlace público antes de que tenga check-in, liberando sus mesas.
     */
    public ReservationResponse cancelPublicReservation(String qrToken) {
        Reservation reservation = reservationRepository.findLockedByQrToken(qrToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            return toResponse(reservation);
        }
        if (reservation.getStatus() != ReservationStatus.PENDING_APPROVAL
                && reservation.getStatus() != ReservationStatus.CONFIRMED) {
            throw new ConflictException("Esta reserva ya no puede cancelarse desde la web.");
        }
        payments.cancel(reservation, LocalDateTime.now());
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_cancelled source=public code={}", saved.getReservationCode());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> searchForDoor(String query) {
        return searchForDoor(query, false);
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> searchForDoor(String query, boolean includeInactive) {
        String q = InputSanitizer.cleanText(query);
        List<Reservation> list;
        if (q == null) {
            list = includeInactive
                    ? reservationRepository.findAllByOrderByReservationDateTimeAsc()
                    : reservationRepository.findByStatusInOrderByReservationDateTimeAsc(
                            List.of(
                                    ReservationStatus.PENDING_PAYMENT,
                                    ReservationStatus.PENDING_APPROVAL,
                                    ReservationStatus.CONFIRMED,
                                    ReservationStatus.PARTIAL_CHECKIN,
                                    ReservationStatus.COMPLETED_CHECKIN));
        } else {
            // Limita la búsqueda y escapa comodines SQL para evitar consultas triviales sobre toda la tabla
            String escaped = truncate(q, 80)
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_");
            list = reservationRepository.searchDoorReservations(escaped);
        }
        return list.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public DoorTableAvailabilityResponse getDoorTableAvailability(
            LocalDateTime requestedDateTime,
            Integer excludeReservationId) {
        LocalDateTime target = requestedDateTime != null ? requestedDateTime : LocalDateTime.now().plusHours(1);
        LocalDateTime from = target.minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = target.plusMinutes(OVERLAP_MINUTES);

        Set<Integer> reservedTableIds = collectReservedTableIds(from, to, excludeReservationId);

        List<DoorTableAvailabilityResponse.DoorAvailableTable> tables = mesaRepository.findAllByOrderByNumeroMesaAsc().stream()
                .map(m -> new DoorTableAvailabilityResponse.DoorAvailableTable(
                        m.getId(),
                        m.getNumeroMesa(),
                        m.getCapacidad(),
                        m.getCapacidadMaximaEfectiva(),
                        resolveTableZoneName(m),
                        !reservedTableIds.contains(m.getId()),
                        m.getEstado()))
                .toList();

        return new DoorTableAvailabilityResponse(target.toString(), tables);
    }

    @Transactional(readOnly = true)
    public DoorStatus doorStatus() {
        return statusAt(getPolicyOrDefault(), LocalDateTime.now());
    }

    public record DoorStatus(boolean open, boolean openingDay, LocalDate serviceDate, String openingTime,
            LocalDateTime accessFrom) {}

    static DoorStatus statusAt(ReservationPolicy policy, LocalDateTime now) {
        LocalTime opening = LocalTime.parse(policy.getOpeningTime());
        LocalTime cutoff = LocalTime.parse(policy.getArrivalCutoffTime());
        LocalDate date = now.toLocalDate();
        if (cutoff.isBefore(opening) && now.toLocalTime().isBefore(cutoff)) {
            date = date.minusDays(1);
        } else if (!now.isBefore(date.plusDays(1).atTime(opening).minusMinutes(policy.getDoorToleranceMinutes()))) {
            date = date.plusDays(1);
        }
        boolean day = policy.getOpenDaysList().contains(date.getDayOfWeek().name());
        var start = date.atTime(opening).minusMinutes(policy.getDoorToleranceMinutes());
        return new DoorStatus(day && !now.isBefore(start), day, date, policy.getOpeningTime(), start);
    }

    public DoorStatus requireDoor(Usuario operator, String reason, String action, Reservation reservation) {
        if (reason != null && reason.length() > 512) {
            throw new BadRequestException("Motivo de acceso inválido");
        }
        var status = doorStatus();
        if (reservation != null && !reservation.getReservationDateTime().toLocalDate().equals(status.serviceDate())) {
            throw new ConflictException("DOOR_NOT_OPEN", "La reserva no corresponde a esta jornada.");
        }
        if (status.open()) return status;
        String motive;
        try {
            motive = reason == null ? null : InputSanitizer.cleanText(
                    java.net.URLDecoder.decode(reason, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Motivo de acceso inválido");
        }
        if (operator != null && "ROLE_ADMIN".equals(operator.getRol()) && motive != null
                && motive.length() >= 4 && motive.length() <= 160) {
            Integer reservationId = reservation == null ? null : reservation.getId();
            log.warn("event=door_override operator={} action={} reservation={} reason={}", operator.getUsername(),
                    action, reservationId, motive.replaceAll("[\\r\\n]", " "));
            doorAuditService.recordOverride(operator, action, reservationId, motive, status.serviceDate());
            return status;
        }
        throw new ConflictException("DOOR_NOT_OPEN", status.openingDay()
                ? "Puerta aún cerrada. Acceso desde las " + status.accessFrom().toLocalTime()
                : "El local no abre esta jornada.");
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> findReservationPass(String tokenOrCode, Usuario operator, String reason) {
        requireDoor(operator, reason, "lookup", null);
        String code = tokenOrCode.trim();
        return reservationRepository.findByQrToken(code)
                .or(() -> reservationRepository.findByReservationCodeIgnoreCase(code))
                .filter(r -> r.getReservationDateTime().toLocalDate().equals(doorStatus().serviceDate()))
                .filter(r -> r.getStatus() != ReservationStatus.PENDING_PAYMENT && r.getStatus() != ReservationStatus.EXPIRED)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public ReservationResponse checkInGuest(Integer reservationId, Integer guestId, Usuario doorOperator, String reason) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));
        requireDoor(doorOperator, reason, "check_in", reservation);

        ReservationGuest guest = reservation.getGuests().stream()
                .filter(g -> g.getId().equals(guestId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Invitado no encontrado en esta reserva"));

        if (guest.isCheckedIn()) {
            return toResponse(reservation);
        }

        return admitGuests(reservation, List.of(guest), doorOperator);
    }

    public ReservationResponse checkInAllGuests(Integer reservationId, Usuario doorOperator, String reason) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));
        requireDoor(doorOperator, reason, "check_in", reservation);

        List<ReservationGuest> pending = reservation.getGuests().stream()
                .filter(g -> !g.isCheckedIn())
                .toList();

        return admitGuests(reservation, pending, doorOperator);
    }

    private ReservationResponse admitGuests(
            Reservation reservation,
            List<ReservationGuest> toAdmit,
            Usuario doorOperator) {
        if (reservation.getStatus() == ReservationStatus.PENDING_APPROVAL) {
            throw new ConflictException("Esta reserva aún está pendiente de aprobación; apruébala antes de registrar ingreso");
        }
        if (reservation.getStatus() == ReservationStatus.CANCELLED || reservation.getStatus() == ReservationStatus.NO_SHOW
                || reservation.getStatus() == ReservationStatus.PENDING_PAYMENT || reservation.getStatus() == ReservationStatus.EXPIRED) {
            throw new ConflictException("La reserva está " + reservation.getStatus() + " y no admite ingresos");
        }
        if (toAdmit.isEmpty()) {
            return toResponse(reservation);
        }

        boolean wasFirstCheckIn = reservation.getGuests().stream().noneMatch(ReservationGuest::isCheckedIn);
        LocalDateTime now = LocalDateTime.now();
        if (wasFirstCheckIn && isGracePeriodOver(reservation, now)) {
            throw new ConflictException("Ya pasó el tiempo de tolerancia de la reserva");
        }

        for (ReservationGuest guest : toAdmit) {
            guest.setCheckedIn(true);
            guest.setCheckedInAt(now);
            guest.setCheckedInBy(doorOperator);
        }

        long totalChecked = reservation.getGuests().stream().filter(ReservationGuest::isCheckedIn).count();
        reservation.setStatus(totalChecked >= reservation.getGuests().size()
                ? ReservationStatus.COMPLETED_CHECKIN
                : ReservationStatus.PARTIAL_CHECKIN);

        LocalDate serviceDate = doorStatus().serviceDate();
        barEventRepository.lockForGuestAdmission(serviceDate, BarEventStatus.ACTIVE)
                .stream().findFirst().ifPresent(ev -> {
                    long reservedValid = tickets.countByTierEventIdAndStatus(
                            ev.getId(), com.percy.cursos.model.IssuedTicketStatus.VALID);
                    if (ev.getCurrentAttendance() + reservedValid + toAdmit.size() > ev.getMaxCapacity()) {
                        throw new ConflictException("Aforo máximo alcanzado");
                    }
                    ev.setCurrentAttendance(ev.getCurrentAttendance() + toAdmit.size());
                    barEventRepository.save(ev);
                });

        // Al llegar el primer integrante del grupo, se ocupan todas las mesas asignadas
        if (wasFirstCheckIn) {
            for (Mesa mesa : reservation.getEffectiveTables().stream().sorted(Comparator.comparing(Mesa::getId)).toList()) {
                mesaRepository.lockForReservation(mesa.getId());
                if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())
                        || tableSessionRepository.findCurrentByMesaId(mesa.getId()).isPresent()) {
                    throw new ConflictException("La mesa " + mesa.getNumeroMesa() + " de esta reserva aún está ocupada");
                }
                mesa.setEstado("OCUPADA");
                mesaRepository.save(mesa);
                TableSession session = new TableSession(mesa, null, TableSessionStatus.WAITING_WAITER);
                session.setReservation(reservation);
                tableSessionRepository.save(session);
            }
        }

        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_guest_checkin code={} count={} status={} by={}",
                saved.getReservationCode(), toAdmit.size(), saved.getStatus(), doorOperator.getUsername());
        return toResponse(saved);
    }

    public ReservationResponse addGuest(
            Integer reservationId,
            PublicReservationRequest.GuestInput guestInput,
            Usuario operator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));

        if (reservation.getStatus() == ReservationStatus.CANCELLED || reservation.getStatus() == ReservationStatus.NO_SHOW
                || reservation.getStatus() == ReservationStatus.PENDING_PAYMENT || reservation.getStatus() == ReservationStatus.EXPIRED) {
            throw new ConflictException("No se pueden añadir invitados a una reserva " + reservation.getStatus());
        }
        ReservationPolicy policy = getPolicyOrDefault();
        if (reservation.getGuests().size() >= policy.getMaxPartySize()) {
            throw new ConflictException("Máximo " + policy.getMaxPartySize() + " personas por reserva");
        }
        List<Mesa> tables = reservation.getEffectiveTables();
        if (!tables.isEmpty()) {
            int combinedMax = tables.stream().mapToInt(Mesa::getCapacidadMaximaEfectiva).sum();
            if (reservation.getGuests().size() + 1 > combinedMax) {
                throw new ConflictException("Las mesas asignadas tienen aforo máximo de " + combinedMax + " personas");
            }
        }

        String guestName = cleanRequired(guestInput.guestName(), "El nombre del invitado es obligatorio", 100);
        String doc = truncate(InputSanitizer.cleanText(guestInput.documentNumber()), 15);
        reservation.addGuest(new ReservationGuest(guestName, doc, false));
        if (reservation.getGuests().size() > reservation.getPartySize()) {
            reservation.setPartySize(reservation.getGuests().size());
        }
        if (reservation.getStatus() == ReservationStatus.COMPLETED_CHECKIN) {
            reservation.setStatus(ReservationStatus.PARTIAL_CHECKIN);
        }

        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_guest_added code={} guest={} partySize={} by={}",
                saved.getReservationCode(), guestName, saved.getPartySize(), operator.getUsername());
        return toResponse(saved);
    }

    public ReservationResponse reassignTables(Integer reservationId, List<Integer> mesaIds, Usuario operator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada con ID: " + reservationId));

        if ((reservation.getStatus() != ReservationStatus.CONFIRMED
                && reservation.getStatus() != ReservationStatus.PENDING_APPROVAL)
                || reservation.getGuests().stream().anyMatch(ReservationGuest::isCheckedIn)) {
            throw new ConflictException("Solo se pueden cambiar mesas de reservas sin ingresos registrados");
        }
        if (mesaIds == null || mesaIds.isEmpty()) {
            throw new BadRequestException("Debes seleccionar al menos una mesa");
        }

        LocalDateTime from = reservation.getReservationDateTime().minusMinutes(OVERLAP_MINUTES);
        LocalDateTime to = reservation.getReservationDateTime().plusMinutes(OVERLAP_MINUTES);
        List<Mesa> chosen = lockAndValidateTables(mesaIds, reservation.getPartySize(), from, to, reservation.getId());

        validateReassignment(reservation, chosen);
        reservation.setAssignedTables(chosen);
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_table_reassigned code={} tables={} by={}",
                saved.getReservationCode(), formatTableNames(saved), operator.getUsername());
        return toResponse(saved);
    }

    public ReservationResponse markNoShow(Integer reservationId, Usuario operator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (reservation.getStatus() != ReservationStatus.CONFIRMED
                || reservation.getGuests().stream().anyMatch(ReservationGuest::isCheckedIn)) {
            throw new ConflictException("Solo se pueden marcar como No Asistió reservas confirmadas sin ingresos");
        }
        if (reservation.getPaymentKind() != null && !isGracePeriodOver(reservation, LocalDateTime.now())) {
            throw new ConflictException("La mesa pagada se conserva hasta la hora límite de llegada.");
        }
        ReservationPayments.noShow(reservation);
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_noshow code={} by={}", saved.getReservationCode(), operator.getUsername());
        return toResponse(saved);
    }

    public ReservationResponse cancelReservation(Integer reservationId, Usuario operator) {
        reservationRepository.lockForCheckIn(reservationId);
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (reservation.getStatus() == ReservationStatus.NO_SHOW || reservation.getStatus() == ReservationStatus.EXPIRED) {
            throw new ConflictException("La reserva ya venció.");
        }
        if (reservation.getStatus() == ReservationStatus.PARTIAL_CHECKIN
                || reservation.getStatus() == ReservationStatus.COMPLETED_CHECKIN) {
            throw new ConflictException("No se puede cancelar una reserva que ya tiene invitados dentro del local");
        }
        payments.cancel(reservation, LocalDateTime.now());
        Reservation saved = reservationRepository.save(reservation);
        log.info("event=reservation_cancelled code={} by={}", saved.getReservationCode(), operator.getUsername());
        return toResponse(saved);
    }

    /** Marca automáticamente como NO_SHOW las reservas vencidas sin ningún check-in. */
    @Scheduled(fixedDelay = 60000)
    public void expireNoShowReservations() {
        LocalDateTime now = LocalDateTime.now();
        for (Reservation r : reservationRepository.findExpirable(now)) {
            ReservationPayments.expire(r, now);
            if (r.getStatus() == ReservationStatus.CONFIRMED && isGracePeriodOver(r, now)
                    && r.getGuests().stream().noneMatch(ReservationGuest::isCheckedIn)) {
                ReservationPayments.noShow(r);
            }
        }
    }

    private boolean isGracePeriodOver(Reservation reservation, LocalDateTime now) {
        int grace = reservation.getGraceMinutes() != null ? reservation.getGraceMinutes() : 30;
        return !now.isBefore(reservation.getReservationDateTime().plusMinutes(grace));
    }

    private ReservationPolicy getPolicyOrDefault() {
        return policyRepository.findById(ReservationPolicy.SINGLETON_ID)
                .orElseGet(ReservationPolicy::new);
    }

    private Set<Integer> collectReservedTableIds(LocalDateTime from, LocalDateTime to, Integer excludeReservationId) {
        Set<Integer> ids = new HashSet<>();
        for (Reservation r : reservationRepository.findActiveTableReservationsBetween(from, to)) {
            if (excludeReservationId != null && excludeReservationId.equals(r.getId())) {
                continue;
            }
            for (Mesa m : r.getEffectiveTables()) {
                ids.add(m.getId());
            }
        }
        return ids;
    }

    private List<Integer> resolveRequestedMesaIds(Integer mesaId, List<Integer> mesaIds) {
        List<Integer> combined = new ArrayList<>();
        if (mesaIds != null) {
            for (Integer id : mesaIds) {
                if (id != null && !combined.contains(id)) {
                    combined.add(id);
                }
            }
        }
        if (mesaId != null && !combined.contains(mesaId)) {
            combined.add(mesaId);
        }
        return combined;
    }

    private List<Mesa> lockAndValidateTables(
            List<Integer> mesaIds,
            int partySize,
            LocalDateTime from,
            LocalDateTime to,
            Integer excludeReservationId) {
        List<Mesa> result = new ArrayList<>();
        int totalMaxCapacity = 0;
        for (Integer id : mesaIds.stream().distinct().sorted().toList()) {
            mesaRepository.lockForReservation(id);
            Mesa mesa = mesaRepository.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada con ID: " + id));
            boolean overlap = reservationRepository.findOverlappingForTable(mesa.getId(), from, to).stream()
                    .anyMatch(other -> excludeReservationId == null || !other.getId().equals(excludeReservationId));
            if (overlap) {
                throw new TableUnavailableException();
            }
            totalMaxCapacity += mesa.getCapacidadMaximaEfectiva();
            result.add(mesa);
        }
        if (totalMaxCapacity < partySize) {
            throw new ConflictException("Las mesas seleccionadas tienen aforo máximo de " + totalMaxCapacity
                    + " personas y el grupo es de " + partySize);
        }
        return result;
    }

    private List<Mesa> findBestTableCombination(
            int partySize,
            String zonePreference,
            LocalDateTime from,
            LocalDateTime to) {
        // Bloquear siempre en el mismo orden antes de elegir por aforo.
        List<Mesa> candidates = mesaRepository.findAllByOrderByNumeroMesaAsc().stream()
                .filter(Mesa::isReservable)
                .filter(m -> zonePreference == null || zonePreference.isBlank()
                        || zonePreference.equalsIgnoreCase(resolveTableZoneName(m)))
                .toList();
        candidates.stream().map(Mesa::getId).distinct().sorted().forEach(mesaRepository::lockForReservation);
        Set<Integer> reservedIds = collectReservedTableIds(from, to, null);
        List<Mesa> zoneTables = candidates.stream()
                .filter(m -> !reservedIds.contains(m.getId()))
                .toList();

        // 1. Intentar una sola mesa con aforo suficiente
        Mesa single = zoneTables.stream()
                .filter(m -> m.getCapacidadMaximaEfectiva() >= partySize)
                .min(Comparator.comparingInt(Mesa::getCapacidadMaximaEfectiva))
                .orElse(null);
        if (single != null) {
            return List.of(single);
        }

        // 2. Combinar mesas de una misma zona de mayor a menor aforo hasta cubrir partySize
        var byZone = zoneTables.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        this::resolveTableZoneName,
                        java.util.LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));
        for (List<Mesa> sameZoneTables : byZone.values()) {
            List<Mesa> sortedDesc = sameZoneTables.stream()
                    .sorted(Comparator.comparingInt(Mesa::getCapacidadMaximaEfectiva).reversed())
                    .toList();
            List<Mesa> combo = new ArrayList<>();
            int accumulated = 0;
            for (Mesa candidate : sortedDesc) {
                combo.add(candidate);
                accumulated += candidate.getCapacidadMaximaEfectiva();
                if (accumulated >= partySize) {
                    return combo;
                }
            }
        }
        return List.of();
    }

    private PublicReservationAvailabilityResponse.ZoneAvailability buildZoneAvailability(
            ReservationZone zone,
            List<Mesa> allReservableTables,
            Set<Integer> reservedTableIds,
            List<ReservationDateBlock> blocks,
            ReservationDateBlock fullBlock,
            Integer partySize) {
        ReservationDateBlock zoneBlock = blocks.stream()
                .filter(b -> b.getZone() != null && b.getZone().getId().equals(zone.getId()))
                .findFirst()
                .orElse(null);

        String blockedReason = fullBlock != null
                ? fullBlock.getReason()
                : (zoneBlock != null ? zoneBlock.getReason() : null);

        int maxFreeCapacity = allReservableTables.stream()
                .filter(m -> zone.getName().equalsIgnoreCase(resolveTableZoneName(m)))
                .filter(m -> !reservedTableIds.contains(m.getId()))
                .mapToInt(Mesa::getCapacidadMaximaEfectiva)
                .sum();

        boolean hasEnoughSpace = partySize == null || partySize <= 0 || maxFreeCapacity >= partySize;
        boolean available = blockedReason == null && (hasEnoughSpace || (zone.isRequiresApproval() && zone.getPaymentMode() == PaymentMode.NONE));

        return new PublicReservationAvailabilityResponse.ZoneAvailability(
                zone.getId(),
                zone.getName(),
                zone.getIcon(),
                zone.getDescription(),
                zone.getMinConsumption(),
                zone.isRequiresApproval(),
                available,
                blockedReason,
                maxFreeCapacity, zone.getPaymentMode(), zone.getDepositType(), zone.getDepositValue(),
                zone.getTablePrice(), zone.getPaymentKind(), zone.checkoutAmount());
    }

    private PublicReservationAvailabilityResponse.EventNotice findEventNotice(LocalDate date) {
        return barEventRepository.findByEventDateAndStatus(date, BarEventStatus.ACTIVE).stream()
                .findFirst()
                .map(ev -> {
                    BigDecimal minPrice = ev.getTiers().stream()
                            .map(TicketTier::getPrice)
                            .filter(Objects::nonNull)
                            .filter(p -> p.compareTo(BigDecimal.ZERO) > 0)
                            .min(BigDecimal::compareTo)
                            .orElse(BigDecimal.ZERO);
                    return new PublicReservationAvailabilityResponse.EventNotice(
                            ev.getId(),
                            ev.getName(),
                            ev.getStartTime() != null ? ev.getStartTime().toString() : null,
                            minPrice);
                })
                .orElse(null);
    }

    private String resolveTableZoneName(Mesa m) {
        if (m.getZoneName() != null && !m.getZoneName().isBlank()) {
            return m.getZoneName();
        }
        String n = m.getNumeroMesa() != null ? m.getNumeroMesa().toLowerCase() : "";
        if (n.contains("terraza")) return "Terraza";
        if (n.contains("vip")) return "Box VIP";
        if (n.contains("catedral")) return "Catedral";
        return "Salón Principal";
    }

    private String formatTableNames(Reservation r) {
        List<Mesa> tables = r.getEffectiveTables();
        if (tables.isEmpty()) {
            return "sin-mesa";
        }
        return tables.stream().map(Mesa::getNumeroMesa).collect(Collectors.joining(" + "));
    }

    private ReservationResponse toResponse(Reservation r) {
        ReservationPolicy policy = getPolicyOrDefault();
        int grace = r.getGraceMinutes() != null ? r.getGraceMinutes() : policy.getDefaultGraceMinutes();
        int checkedInCount = (int) r.getGuests().stream().filter(ReservationGuest::isCheckedIn).count();
        List<Mesa> effectiveTables = r.getEffectiveTables();
        Mesa primary = effectiveTables.isEmpty() ? null : effectiveTables.get(0);

        List<ReservationResponse.AssignedTableView> tableViews = effectiveTables.stream()
                .map(m -> new ReservationResponse.AssignedTableView(
                        m.getId(),
                        m.getNumeroMesa(),
                        resolveTableZoneName(m)))
                .toList();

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
                r.getStatus() == ReservationStatus.PENDING_PAYMENT || r.getStatus() == ReservationStatus.EXPIRED
                        ? null : r.getQrToken(),
                r.getContactName(),
                r.getContactPhone(),
                r.getReservationDateTime(),
                r.getReservationDateTime() != null ? r.getReservationDateTime().plusMinutes(grace) : null,
                r.getPartySize(),
                primary != null ? primary.getId() : null,
                effectiveTables.isEmpty() ? null : formatTableNames(r),
                tableViews,
                r.getZonePreference(),
                r.getOccasion(),
                r.getMinConsumption(),
                r.getCoverPricePerPerson(),
                r.getNotes(),
                r.getStatus().name(),
                grace,
                policy.getOpeningTime(),
                policy.getArrivalCutoffTime(),
                policy.getNoShowPolicyText(),
                policy.getDressCodeText(),
                policy.getEntryRulesText(),
                checkedInCount,
                r.getCreatedAt(),
                r.getAmountDue(), r.getAmountPaid(), r.getAmountDue().subtract(r.getAmountPaid()),
                r.getCheckoutAmount(), r.getPaymentKind(), r.getPaymentStatus(), r.getPaidAt(), r.getPaymentExpiresAt(),
                r.getRefundDeadlineHours(),
                r.getStatus() == ReservationStatus.PENDING_PAYMENT ? r.getPaymentReference() : null,
                r.getPaymentChannel(), r.getReceiptUploadedAt(), r.getPaymentRejection(), r.getReceiptPath() != null,
                guests);
    }

    /**
     * Calcula los minutos de tolerancia hasta la hora límite configurada por el dueño para reservas web.
     */
    private int resolveReservationGraceMinutes(LocalDateTime reservationDateTime, ReservationPolicy policy, boolean fromDoor) {
        if (fromDoor || reservationDateTime == null) {
            return policy.getDefaultGraceMinutes();
        }
        LocalDateTime cutoffDateTime = computeCutoffDateTime(reservationDateTime.toLocalDate(), policy);
        if (cutoffDateTime != null && cutoffDateTime.isAfter(reservationDateTime)) {
            return (int) Math.max(1, Duration.between(reservationDateTime, cutoffDateTime).toMinutes());
        }
        return policy.getDefaultGraceMinutes();
    }

    private boolean isWithinOpeningWindow(LocalTime time, ReservationPolicy policy) {
        try {
            LocalTime opening = LocalTime.parse(policy.getOpeningTime());
            LocalTime cutoff = LocalTime.parse(policy.getArrivalCutoffTime());
            if (cutoff.isBefore(opening)) {
                return !time.isBefore(opening) || !time.isAfter(cutoff);
            }
            return !time.isBefore(opening) && !time.isAfter(cutoff);
        } catch (java.time.format.DateTimeParseException ex) {
            return true;
        }
    }

    private LocalDateTime computeCutoffDateTime(LocalDate date, ReservationPolicy policy) {
        try {
            LocalTime open = LocalTime.parse(policy.getOpeningTime());
            LocalTime cutoff = LocalTime.parse(policy.getArrivalCutoffTime());
            return cutoff.isBefore(open) ? date.plusDays(1).atTime(cutoff) : date.atTime(cutoff);
        } catch (java.time.format.DateTimeParseException ex) {
            log.warn("No se pudo calcular la hora límite de llegada: {}", ex.getMessage());
            return null;
        }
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
