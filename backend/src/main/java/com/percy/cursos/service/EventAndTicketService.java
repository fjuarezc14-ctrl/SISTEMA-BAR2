package com.percy.cursos.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.BarEventCreateRequest;
import com.percy.cursos.dto.BarEventResponse;
import com.percy.cursos.dto.BarEventUpdateRequest;
import com.percy.cursos.dto.IssueTicketsRequest;
import com.percy.cursos.dto.IssuedTicketResponse;
import com.percy.cursos.dto.ScanTicketRequest;
import com.percy.cursos.dto.ScanTicketResponse;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.IssuedTicket;
import com.percy.cursos.model.IssuedTicketStatus;
import com.percy.cursos.model.TicketTier;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.IssuedTicketRepository;
import com.percy.cursos.repository.TicketTierRepository;
import com.percy.cursos.util.InputSanitizer;

/**
 * Gestión de eventos, tarifas de entrada, emisión de tickets QR en puerta/preventa
 * y validación antifraude con control de aforo en vivo.
 */
@Service
@Transactional
public class EventAndTicketService {

    private static final Logger log = LoggerFactory.getLogger(EventAndTicketService.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final BarEventRepository barEventRepository;
    private final TicketTierRepository ticketTierRepository;
    private final IssuedTicketRepository issuedTicketRepository;
    private final TurnoCajaService turnoCajaService;
    private final VentaService ventaService;

    public EventAndTicketService(
            BarEventRepository barEventRepository,
            TicketTierRepository ticketTierRepository,
            IssuedTicketRepository issuedTicketRepository,
            TurnoCajaService turnoCajaService,
            VentaService ventaService) {
        this.barEventRepository = barEventRepository;
        this.ticketTierRepository = ticketTierRepository;
        this.issuedTicketRepository = issuedTicketRepository;
        this.turnoCajaService = turnoCajaService;
        this.ventaService = ventaService;
    }

    @Transactional(readOnly = true)
    public List<BarEventResponse> listEvents() {
        return barEventRepository.findAllByOrderByEventDateDescStartTimeAsc().stream()
                .map(this::toEventResponse)
                .toList();
    }

    public BarEventResponse createEvent(BarEventCreateRequest req) {
        BarEvent event = new BarEvent();
        event.setName(requireName(req.name()));
        event.setDescription(InputSanitizer.cleanText(req.description()));
        event.setEventDate(req.eventDate());
        event.setStartTime(req.startTime());
        event.setEndTime(req.endTime());
        event.setMaxCapacity(req.maxCapacity());
        event.setStatus(BarEventStatus.ACTIVE);
        applyTheme(event, req.themeBadge(), req.themeSubtitle(), req.themeAccentColor(),
                req.themeBgColor(), req.themeTextColor(), req.coverImageUrl());

        for (BarEventCreateRequest.TierInput ti : req.tiers()) {
            event.addTier(new TicketTier(requireName(ti.name()), ti.price(), ti.totalQuota()));
        }

        BarEvent saved = barEventRepository.save(event);
        log.info("event=bar_event_created id={} name={} capacity={}", saved.getId(), saved.getName(), saved.getMaxCapacity());
        return toEventResponse(saved);
    }

    public BarEventResponse updateEventStatus(Integer eventId, BarEventStatus newStatus) {
        BarEvent event = lockEvent(eventId);
        event.setStatus(newStatus);
        return toEventResponse(barEventRepository.save(event));
    }

    public BarEventResponse updateEvent(Integer eventId, BarEventUpdateRequest req) {
        BarEvent event = lockEvent(eventId);
        if (req.maxCapacity() < committedAttendance(event)) {
            throw new ConflictException("El aforo máximo no puede ser menor a los ingresos y entradas vigentes");
        }
        event.setName(requireName(req.name()));
        event.setDescription(InputSanitizer.cleanText(req.description()));
        event.setEventDate(req.eventDate());
        event.setStartTime(req.startTime());
        event.setEndTime(req.endTime());
        event.setMaxCapacity(req.maxCapacity());
        applyTheme(event, req.themeBadge(), req.themeSubtitle(), req.themeAccentColor(),
                req.themeBgColor(), req.themeTextColor(), req.coverImageUrl());
        return toEventResponse(event);
    }

    public BarEventResponse createTier(Integer eventId, BarEventCreateRequest.TierInput req) {
        BarEvent event = lockEvent(eventId);
        TicketTier tier = new TicketTier(requireName(req.name()), req.price(), req.totalQuota());
        event.addTier(tier);
        ticketTierRepository.save(tier);
        return toEventResponse(event);
    }

    public BarEventResponse updateTier(Integer eventId, Integer tierId, BarEventCreateRequest.TierInput req) {
        BarEvent event = lockEvent(eventId);
        TicketTier tier = findEventTier(event, tierId);
        if (req.totalQuota() < tier.getSoldCount()) {
            throw new ConflictException("El cupo no puede ser menor al número de entradas ya emitidas");
        }
        if (tier.getSoldCount() > 0 && req.price().compareTo(tier.getPrice()) != 0) {
            throw new ConflictException("Crea una nueva tarifa para cambiar el precio de entradas ya emitidas");
        }
        tier.setName(requireName(req.name()));
        tier.setPrice(req.price());
        tier.setTotalQuota(req.totalQuota());
        return toEventResponse(event);
    }

    public BarEventResponse updateTierStatus(Integer eventId, Integer tierId, boolean active) {
        BarEvent event = lockEvent(eventId);
        findEventTier(event, tierId).setActive(active);
        return toEventResponse(event);
    }

    public BarEventResponse deleteTier(Integer eventId, Integer tierId) {
        BarEvent event = lockEvent(eventId);
        TicketTier tier = findEventTier(event, tierId);
        if (tier.getSoldCount() != null && tier.getSoldCount() > 0) {
            throw new ConflictException("No se puede eliminar una tarifa con entradas emitidas; desactívala en su lugar");
        }
        event.getTiers().remove(tier);
        ticketTierRepository.delete(tier);
        return toEventResponse(event);
    }

    private long committedAttendance(BarEvent event) {
        return event.getCurrentAttendance() + issuedTicketRepository.countByTierEventIdAndStatus(event.getId(), IssuedTicketStatus.VALID);
    }

    private BarEvent lockEvent(Integer eventId) {
        barEventRepository.lockForManagement(eventId);
        return barEventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado"));
    }

    private TicketTier findEventTier(BarEvent event, Integer tierId) {
        return event.getTiers().stream().filter(tier -> tier.getId().equals(tierId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Tarifa de entrada no encontrada"));
    }

    private String requireName(String value) {
        String name = InputSanitizer.cleanText(value);
        if (name == null) {
            throw new BadRequestException("Ingresa un nombre válido");
        }
        return name;
    }

    @Transactional(readOnly = true)
    public List<IssuedTicketResponse> listRecentTickets() {
        return issuedTicketRepository.findTop50ByOrderByIssuedAtDesc().stream()
                .map(this::toTicketResponse)
                .toList();
    }

    /**
     * Emite una o varias entradas QR. Si el precio es mayor a 0, exige un turno de caja abierto
     * (ej. CAJA-PUERTA) y registra el cobro en VentaService.
     */
    public List<IssuedTicketResponse> issueTickets(IssueTicketsRequest req, Usuario operator, boolean isAdmin) {
        barEventRepository.lockForTicketIssue(req.tierId());
        TicketTier tier = ticketTierRepository.findById(req.tierId())
                .orElseThrow(() -> new ResourceNotFoundException("Tarifa de entrada no encontrada"));
        BarEvent event = tier.getEvent();

        if (!tier.isActive() || (event.getStatus() != BarEventStatus.ACTIVE && event.getStatus() != BarEventStatus.UPCOMING)) {
            throw new ConflictException("El evento o tarifa no se encuentran habilitados para emisión");
        }
        int remaining = tier.getTotalQuota() - tier.getSoldCount();
        if (req.quantity() > remaining) {
            throw new ConflictException("Cupo insuficiente para " + tier.getName() + " (disponibles: " + remaining + ")");
        }
        if (committedAttendance(event) + req.quantity() > event.getMaxCapacity()) {
            throw new ConflictException("Aforo máximo del evento alcanzado (" + event.getCurrentAttendance()
                    + "/" + event.getMaxCapacity() + ")");
        }

        BigDecimal totalAmount = tier.getPrice().multiply(BigDecimal.valueOf(req.quantity()));
        String cleanName = InputSanitizer.cleanText(req.attendeeName());
        String cleanDni = InputSanitizer.cleanText(req.attendeeDni());
        String tierName = tier.getName().toUpperCase(Locale.ROOT);
        boolean requiresIdentity = totalAmount.signum() == 0
                || tierName.startsWith("VIP") || tierName.startsWith("PREVENTA") || tierName.startsWith("CORTES");
        if ((requiresIdentity && cleanName == null)
                || (requiresIdentity || cleanDni != null) && (cleanDni == null || !cleanDni.matches("[0-9]{8}"))) {
            throw new ConflictException("Ingresa el nombre completo y un DNI válido de 8 dígitos");
        }
        Venta venta = null;
        if (totalAmount.signum() > 0) {
            TurnoCaja shift = turnoCajaService.requireOpenDoorShift(operator);
            venta = ventaService.recordTicketSale(
                    totalAmount,
                    cleanName,
                    shift,
                    operator,
                    req.paymentMethod(),
                    req.cashReceived(),
                    InputSanitizer.cleanText(req.operationReference()));
        } else if (!isAdmin) {
            throw new ConflictException("Solo un Administrador puede emitir entradas de cortesía sin costo");
        }

        tier.setSoldCount(tier.getSoldCount() + req.quantity());
        ticketTierRepository.save(tier);

        LocalDateTime now = LocalDateTime.now();

        List<IssuedTicket> issued = new ArrayList<>();
        for (int i = 0; i < req.quantity(); i++) {
            IssuedTicket t = new IssuedTicket();
            t.setTier(tier);
            t.setVenta(venta);
            t.setAttendeeName(cleanName);
            t.setAttendeeDni(cleanDni);
            if (req.admitImmediately()) {
                t.setStatus(IssuedTicketStatus.USED);
                t.setUsedAt(now);
                t.setScannedBy(operator);
            } else {
                t.setStatus(IssuedTicketStatus.VALID);
            }
            issued.add(issuedTicketRepository.save(t));
        }

        if (req.admitImmediately()) {
            event.setCurrentAttendance(event.getCurrentAttendance() + req.quantity());
            barEventRepository.save(event);
        }

        log.info("event=tickets_issued eventId={} tier={} qty={} admitNow={} operator={}",
                event.getId(), tier.getName(), req.quantity(), req.admitImmediately(), operator.getUsername());
        return issued.stream().map(this::toTicketResponse).toList();
    }

    /**
     * Valida atómicamente una entrada QR en puerta:
     * si es VALID la marca USED y suma +1 al aforo; si ya fue usada rechaza con 409 Conflict.
     */
    public ScanTicketResponse scanTicket(ScanTicketRequest req, Usuario operator) {
        return scanTicket(req, operator, LocalDate.now());
    }

    /**
     * Valida atómicamente una entrada QR en puerta respecto a la fecha operativa de la jornada.
     */
    public ScanTicketResponse scanTicket(ScanTicketRequest req, Usuario operator, LocalDate serviceDate) {
        String tokenOrCode = req.tokenOrCode().trim();
        // Bloqueo en orden BarEvent -> IssuedTicket (mismo orden que issueTickets) para evitar deadlocks y 409 espurios
        barEventRepository.lockForTicketScan(tokenOrCode);
        issuedTicketRepository.lockForScan(tokenOrCode);
        IssuedTicket ticket = issuedTicketRepository.findByQrTokenOrTicketCode(tokenOrCode)
                .orElseThrow(() -> new ResourceNotFoundException("Código de entrada no reconocido"));

        BarEvent event = ticket.getTier().getEvent();

        if (ticket.getStatus() == IssuedTicketStatus.CANCELLED) {
            throw new ConflictException("Esta entrada (" + ticket.getTicketCode() + ") fue anulada");
        }
        if (ticket.getStatus() == IssuedTicketStatus.USED) {
            String hora = ticket.getUsedAt() != null ? ticket.getUsedAt().format(TIME_FMT) : "—";
            String who = ticket.getScannedBy() != null ? ticket.getScannedBy().getNombreCompleto() : "Puerta";
            throw new ConflictException("Entrada ya utilizada a las " + hora + " por " + who);
        }
        if (event.getStatus() != BarEventStatus.ACTIVE && event.getStatus() != BarEventStatus.UPCOMING) {
            throw new ConflictException("El evento '" + event.getName() + "' no está activo para ingresos");
        }
        LocalDate effectiveDate = serviceDate != null ? serviceDate : LocalDate.now();
        if (event.getEventDate() != null && event.getEventDate().isAfter(effectiveDate)) {
            throw new ConflictException("Esta entrada corresponde al evento '" + event.getName()
                    + "' del " + event.getEventDate() + " y aún no está habilitada para ingreso");
        }
        if (event.getCurrentAttendance() >= event.getMaxCapacity()) {
            throw new ConflictException("Aforo máximo alcanzado (" + event.getCurrentAttendance()
                    + "/" + event.getMaxCapacity() + ")");
        }

        ticket.setStatus(IssuedTicketStatus.USED);
        ticket.setUsedAt(LocalDateTime.now());
        ticket.setScannedBy(operator);
        IssuedTicket saved = issuedTicketRepository.saveAndFlush(ticket);

        event.setCurrentAttendance(event.getCurrentAttendance() + 1);
        BarEvent savedEvent = barEventRepository.save(event);

        log.info("event=ticket_scanned code={} event={} attendance={}/{} by={}",
                saved.getTicketCode(), savedEvent.getName(), savedEvent.getCurrentAttendance(),
                savedEvent.getMaxCapacity(), operator.getUsername());

        return new ScanTicketResponse(
                true,
                "Pase válido · " + saved.getTier().getName()
                        + (saved.getAttendeeName() != null ? " (" + saved.getAttendeeName() + ")" : ""),
                toTicketResponse(saved),
                savedEvent.getCurrentAttendance(),
                savedEvent.getMaxCapacity());
    }

    private BarEventResponse toEventResponse(BarEvent e) {
        List<BarEventResponse.TierView> tiers = e.getTiers().stream()
                .map(t -> new BarEventResponse.TierView(
                        t.getId(),
                        t.getName(),
                        t.getPrice(),
                        t.getTotalQuota(),
                        t.getSoldCount(),
                        Math.max(0, t.getTotalQuota() - t.getSoldCount()),
                        t.isActive()))
                .toList();
        return new BarEventResponse(
                e.getId(),
                e.getName(),
                e.getDescription(),
                e.getEventDate(),
                e.getStartTime(),
                e.getEndTime(),
                e.getMaxCapacity(),
                e.getCurrentAttendance(),
                e.getStatus().name(),
                tiers,
                e.getThemeBadge(),
                e.getThemeSubtitle(),
                e.getThemeAccentColor(),
                e.getThemeBgColor(),
                e.getThemeTextColor(),
                e.getCoverImageUrl());
    }

    private void applyTheme(BarEvent event, String badge, String subtitle,
            String accent, String bg, String text, String coverUrl) {
        event.setThemeBadge(InputSanitizer.cleanText(badge));
        event.setThemeSubtitle(InputSanitizer.cleanText(subtitle));
        event.setThemeAccentColor(sanitizeHexColor(accent));
        event.setThemeBgColor(sanitizeHexColor(bg));
        event.setThemeTextColor(sanitizeHexColor(text));
        String cleanedUrl = coverUrl == null ? null : coverUrl.trim();
        event.setCoverImageUrl(cleanedUrl != null && !cleanedUrl.isEmpty() ? cleanedUrl : null);
    }

    private String sanitizeHexColor(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.matches("^#[0-9a-fA-F]{6}$") ? trimmed : null;
    }

    private IssuedTicketResponse toTicketResponse(IssuedTicket t) {
        BarEvent e = t.getTier().getEvent();
        return new IssuedTicketResponse(
                t.getId(),
                e.getId(),
                e.getName(),
                t.getTier().getName(),
                t.getTier().getPrice(),
                t.getTicketCode(),
                t.getQrToken(),
                t.getAttendeeName(),
                t.getAttendeeDni(),
                t.getStatus().name(),
                t.getIssuedAt(),
                t.getUsedAt(),
                t.getScannedBy() != null ? t.getScannedBy().getNombreCompleto() : null);
    }
}
