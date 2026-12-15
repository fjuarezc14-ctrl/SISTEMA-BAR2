package com.percy.cursos.controller;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.ReservationConfigDto.DateBlockRequest;
import com.percy.cursos.dto.ReservationConfigDto.DateBlockView;
import com.percy.cursos.dto.ReservationConfigDto.PolicyView;
import com.percy.cursos.dto.ReservationConfigDto.ZoneRequest;
import com.percy.cursos.dto.ReservationConfigDto.ZoneView;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.ReservationDateBlock;
import com.percy.cursos.model.ReservationPolicy;
import com.percy.cursos.model.ReservationZone;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ReservationDateBlockRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.ReservationZoneRepository;
import com.percy.cursos.util.InputSanitizer;
import jakarta.validation.Valid;

/**
 * Configuración administrativa de reservas: reglas del local, zonas/salones y cierres por fecha.
 * Base URL: /api/v1/admin/reservation-config
 */
@RestController
@RequestMapping("/api/v1/admin/reservation-config")
@PreAuthorize("hasRole('ADMIN')")
@Transactional
public class ReservationConfigController {

    private static final Logger log = LoggerFactory.getLogger(ReservationConfigController.class);

    private final ReservationPolicyRepository policyRepo;
    private final ReservationZoneRepository zoneRepo;
    private final ReservationDateBlockRepository blockRepo;
    private final MesaRepository mesaRepo;
    private final ReservationRepository reservationRepo;

    public ReservationConfigController(
            ReservationPolicyRepository policyRepo,
            ReservationZoneRepository zoneRepo,
            ReservationDateBlockRepository blockRepo,
            MesaRepository mesaRepo,
            ReservationRepository reservationRepo) {
        this.policyRepo = policyRepo;
        this.zoneRepo = zoneRepo;
        this.blockRepo = blockRepo;
        this.mesaRepo = mesaRepo;
        this.reservationRepo = reservationRepo;
    }

    @GetMapping("/policy")
    @Transactional(readOnly = true)
    public ResponseEntity<PolicyView> getPolicy() {
        ReservationPolicy p = getOrCreatePolicy();
        return ResponseEntity.ok(toPolicyView(p));
    }

    @PutMapping("/policy")
    public ResponseEntity<PolicyView> updatePolicy(@Valid @RequestBody PolicyView req, Authentication auth) {
        if (req.autoConfirmMaxPartySize() > req.maxPartySize()) {
            throw new ConflictException("El umbral de auto-confirmación no puede superar el máximo por reserva");
        }
        ReservationPolicy p = getOrCreatePolicy();
        String prevBank = p.getBankAccount();
        p.setAutoConfirmMaxPartySize(req.autoConfirmMaxPartySize());
        p.setMaxPartySize(req.maxPartySize());
        p.setDefaultGraceMinutes(req.defaultGraceMinutes());
        p.setDefaultPricingNotice(InputSanitizer.cleanText(req.defaultPricingNotice()));
        p.setDressCodeText(InputSanitizer.cleanText(req.dressCodeText()));
        p.setEntryRulesText(InputSanitizer.cleanText(req.entryRulesText()));
        p.setBirthdayPerkText(InputSanitizer.cleanText(req.birthdayPerkText()));
        p.setOpenDays(normalizeOpenDays(req.openDays()));
        p.setBookingCutoffTime(InputSanitizer.cleanText(req.bookingCutoffTime()));
        if (req.paymentHoldMinutes() != null) p.setPaymentHoldMinutes(req.paymentHoldMinutes());
        if (req.refundDeadlineHours() != null) p.setRefundDeadlineHours(req.refundDeadlineHours());
        if (req.doorToleranceMinutes() != null) p.setDoorToleranceMinutes(req.doorToleranceMinutes());
        String account = InputSanitizer.digitsOnly(req.bankAccount());
        String bank = InputSanitizer.cleanText(req.bankName());
        String holder = InputSanitizer.cleanText(req.accountHolder());
        if ((bank != null || account != null || holder != null)
                && (bank == null || holder == null || account == null || account.length() < 6)) {
            throw new BadRequestException("Completa el banco, titular y número de cuenta o CCI.");
        }
        p.setBankName(bank);
        p.setAccountHolder(holder);
        p.setBankAccount(account);
        p.setOpeningTime(req.openingTime().trim());
        p.setWhatsappContactPhone(req.whatsappContactPhone());
        p.setArrivalCutoffTime(req.arrivalCutoffTime().trim());
        String noShow = InputSanitizer.cleanText(req.noShowPolicyText());
        p.setNoShowPolicyText(noShow != null ? noShow
                : "Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.");
        ReservationPolicy saved = policyRepo.save(p);
        boolean bankChanged = !java.util.Objects.equals(prevBank, saved.getBankAccount());
        log.info("event=reservation_config_updated target=policy operator={} openDays={} opening={} cutoff={} bankChanged={}",
                operatorName(auth), saved.getOpenDays(), saved.getOpeningTime(), saved.getArrivalCutoffTime(), bankChanged);
        return ResponseEntity.ok(toPolicyView(saved));
    }

    private String normalizeOpenDays(List<String> rawDays) {
        try {
            return rawDays.stream()
                    .map(d -> DayOfWeek.valueOf(d.trim().toUpperCase(Locale.ROOT)))
                    .distinct()
                    .sorted()
                    .map(DayOfWeek::name)
                    .collect(Collectors.joining(","));
        } catch (Exception ex) {
            throw new BadRequestException("Día de atención inválido en la configuración de horarios");
        }
    }

    @GetMapping("/zones")
    @Transactional(readOnly = true)
    public ResponseEntity<List<ZoneView>> listZones() {
        return ResponseEntity.ok(zoneRepo.findAllByOrderByDisplayOrderAscNameAsc().stream()
                .map(this::toZoneView)
                .toList());
    }

    @PostMapping("/zones")
    public ResponseEntity<ZoneView> createZone(@Valid @RequestBody ZoneRequest req, Authentication auth) {
        String name = InputSanitizer.cleanText(req.name());
        if (name == null || zoneRepo.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Ya existe una zona con el nombre: " + name);
        }
        ReservationZone zone = new ReservationZone();
        applyZone(zone, req, name);
        ReservationZone saved = zoneRepo.save(zone);
        log.info("event=reservation_zone_created zone={} paymentMode={} tablePrice={} operator={}",
                saved.getName(), saved.getPaymentMode(), saved.getTablePrice(), operatorName(auth));
        return ResponseEntity.status(HttpStatus.CREATED).body(toZoneView(saved));
    }

    @PutMapping("/zones/{id}")
    public ResponseEntity<ZoneView> updateZone(
            @PathVariable Integer id,
            @Valid @RequestBody ZoneRequest req,
            Authentication auth) {
        ReservationZone zone = zoneRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + id));
        String oldName = zone.getName();
        String name = InputSanitizer.cleanText(req.name());
        if (name == null) {
            throw new ConflictException("El nombre de la zona es obligatorio");
        }
        zoneRepo.findByNameIgnoreCase(name)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new ConflictException("Ya existe otra zona con el nombre: " + name);
                });
        applyZone(zone, req, name);
        ReservationZone saved = zoneRepo.save(zone);
        int renamedTables = 0;
        int renamedReservations = 0;
        if (!oldName.equalsIgnoreCase(name)) {
            renamedTables = mesaRepo.renameZone(oldName, name);
            renamedReservations = reservationRepo.renameZonePreference(oldName, name);
        }
        log.info("event=reservation_zone_updated id={} oldName={} newName={} active={} paymentMode={} tablePrice={} renamedTables={} renamedReservations={} operator={}",
                id, oldName, name, saved.isActive(), saved.getPaymentMode(), saved.getTablePrice(),
                renamedTables, renamedReservations, operatorName(auth));
        return ResponseEntity.ok(toZoneView(saved));
    }

    @DeleteMapping("/zones/{id}")
    public ResponseEntity<Void> deleteZone(@PathVariable Integer id, Authentication auth) {
        ReservationZone zone = zoneRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + id));
        if (mesaRepo.countByZoneNameIgnoreCase(zone.getName()) > 0
                || reservationRepo.countActiveByZoneName(zone.getName()) > 0
                || blockRepo.existsByZoneId(id)) {
            throw new ConflictException(
                    "No se puede eliminar la zona porque tiene mesas, reservas activas o bloqueos asociados. Desactívala en su lugar.");
        }
        zoneRepo.delete(zone);
        log.info("event=reservation_zone_deleted id={} name={} operator={}", id, zone.getName(), operatorName(auth));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/blocks")
    @Transactional(readOnly = true)
    public ResponseEntity<List<DateBlockView>> listBlocks() {
        return ResponseEntity.ok(blockRepo.findByActiveTrueOrderByBlockDateAsc().stream()
                .map(b -> toBlockView(b, countAffectedReservations(b.getBlockDate(), b.getZone())))
                .toList());
    }

    @PostMapping("/blocks")
    public ResponseEntity<DateBlockView> createBlock(@Valid @RequestBody DateBlockRequest req, Authentication auth) {
        if (req.blockDate().isBefore(LocalDate.now())) {
            throw new BadRequestException("No se puede bloquear una fecha pasada.");
        }
        ReservationZone zone = null;
        if (req.zoneId() != null) {
            zone = zoneRepo.findById(req.zoneId())
                    .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + req.zoneId()));
            if (blockRepo.existsByBlockDateAndZoneIdAndActiveTrue(req.blockDate(), zone.getId())) {
                throw new ConflictException("Ya existe un bloqueo activo para esta zona en esa fecha.");
            }
        } else if (blockRepo.existsByBlockDateAndZoneIsNullAndActiveTrue(req.blockDate())) {
            throw new ConflictException("Ya existe un bloqueo activo para todo el local en esa fecha.");
        }
        ReservationDateBlock block = new ReservationDateBlock(
                req.blockDate(),
                zone,
                InputSanitizer.cleanText(req.reason()));
        ReservationDateBlock saved = blockRepo.save(block);
        long affected = countAffectedReservations(saved.getBlockDate(), zone);
        log.info("event=reservation_block_created date={} zone={} affectedReservations={} operator={}",
                saved.getBlockDate(), zone != null ? zone.getName() : "ALL", affected, operatorName(auth));
        return ResponseEntity.status(HttpStatus.CREATED).body(toBlockView(saved, affected));
    }

    @DeleteMapping("/blocks/{id}")
    public ResponseEntity<Void> deleteBlock(@PathVariable Integer id, Authentication auth) {
        ReservationDateBlock block = blockRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Bloqueo no encontrado con ID: " + id));
        block.setActive(false);
        blockRepo.save(block);
        log.info("event=reservation_block_deleted id={} date={} operator={}", id, block.getBlockDate(), operatorName(auth));
        return ResponseEntity.noContent().build();
    }

    private ReservationPolicy getOrCreatePolicy() {
        return policyRepo.findById(ReservationPolicy.SINGLETON_ID)
                .orElseGet(() -> policyRepo.save(new ReservationPolicy()));
    }

    private void applyZone(ReservationZone zone, ZoneRequest req, String cleanName) {
        if (req.paymentMode() != null) zone.setPaymentMode(req.paymentMode());
        if (req.depositType() != null) zone.setDepositType(req.depositType());
        if (req.paymentKind() != null) zone.setPaymentKind(req.paymentKind());
        if (req.tablePrice() != null) zone.setTablePrice(req.tablePrice());
        if (req.depositValue() != null) zone.setDepositValue(req.depositValue());
        zone.checkoutAmount();
        zone.setName(cleanName);
        String cleanIcon = InputSanitizer.cleanText(req.icon());
        zone.setIcon(cleanIcon != null ? cleanIcon : "🍸");
        zone.setDescription(InputSanitizer.cleanText(req.description()));
        zone.setMinConsumption(req.minConsumption());
        zone.setRequiresApproval(req.requiresApproval());
        zone.setActive(req.active());
        zone.setDisplayOrder(req.displayOrder());
    }

    private PolicyView toPolicyView(ReservationPolicy p) {
        return new PolicyView(
                p.getAutoConfirmMaxPartySize(),
                p.getMaxPartySize(),
                p.getDefaultGraceMinutes(),
                p.getDefaultPricingNotice(),
                p.getDressCodeText(),
                p.getEntryRulesText(),
                p.getBirthdayPerkText(),
                p.getOpenDaysList(),
                p.getOpeningTime(),
                p.getArrivalCutoffTime(),
                p.getNoShowPolicyText(),
                p.getWhatsappContactPhone(), p.getBookingCutoffTime(), p.getPaymentHoldMinutes(),
                p.getRefundDeadlineHours(), p.getDoorToleranceMinutes(), p.getBankName(),
                p.getAccountHolder(), p.getBankAccount());
    }

    private ZoneView toZoneView(ReservationZone z) {
        return new ZoneView(
                z.getId(),
                z.getName(),
                z.getIcon(),
                z.getDescription(),
                z.getMinConsumption(),
                z.isRequiresApproval(),
                z.isActive(),
                z.getDisplayOrder(), z.getPaymentMode(), z.getDepositType(), z.getDepositValue(),
                z.getTablePrice(), z.getPaymentKind());
    }

    private DateBlockView toBlockView(ReservationDateBlock b, long affectedReservations) {
        return new DateBlockView(
                b.getId(),
                b.getBlockDate(),
                b.getZone() != null ? b.getZone().getId() : null,
                b.getZone() != null ? b.getZone().getName() : "Todo el local",
                b.getReason(),
                b.isActive(),
                affectedReservations);
    }

    private long countAffectedReservations(LocalDate blockDate, ReservationZone zone) {
        LocalDateTime from = blockDate.atStartOfDay();
        LocalDateTime to = blockDate.plusDays(1).atStartOfDay().minusNanos(1);
        return zone == null
                ? reservationRepo.countActiveForDate(from, to)
                : reservationRepo.countActiveForDateAndZone(from, to, zone.getName());
    }

    private String operatorName(Authentication auth) {
        return auth != null ? auth.getName() : "system";
    }
}
