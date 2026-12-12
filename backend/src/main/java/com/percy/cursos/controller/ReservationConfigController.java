package com.percy.cursos.controller;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
import com.percy.cursos.repository.ReservationDateBlockRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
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
public class ReservationConfigController {

    private final ReservationPolicyRepository policyRepo;
    private final ReservationZoneRepository zoneRepo;
    private final ReservationDateBlockRepository blockRepo;

    public ReservationConfigController(
            ReservationPolicyRepository policyRepo,
            ReservationZoneRepository zoneRepo,
            ReservationDateBlockRepository blockRepo) {
        this.policyRepo = policyRepo;
        this.zoneRepo = zoneRepo;
        this.blockRepo = blockRepo;
    }

    @GetMapping("/policy")
    public ResponseEntity<PolicyView> getPolicy() {
        ReservationPolicy p = getOrCreatePolicy();
        return ResponseEntity.ok(toPolicyView(p));
    }

    @PutMapping("/policy")
    public ResponseEntity<PolicyView> updatePolicy(@Valid @RequestBody PolicyView req) {
        if (req.autoConfirmMaxPartySize() > req.maxPartySize()) {
            throw new ConflictException("El umbral de auto-confirmación no puede superar el máximo por reserva");
        }
        ReservationPolicy p = getOrCreatePolicy();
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
        return ResponseEntity.ok(toPolicyView(policyRepo.save(p)));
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
    public ResponseEntity<List<ZoneView>> listZones() {
        return ResponseEntity.ok(zoneRepo.findAllByOrderByDisplayOrderAscNameAsc().stream()
                .map(this::toZoneView)
                .toList());
    }

    @PostMapping("/zones")
    public ResponseEntity<ZoneView> createZone(@Valid @RequestBody ZoneRequest req) {
        String name = InputSanitizer.cleanText(req.name());
        if (name == null || zoneRepo.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Ya existe una zona con el nombre: " + name);
        }
        ReservationZone zone = new ReservationZone();
        applyZone(zone, req, name);
        return ResponseEntity.status(HttpStatus.CREATED).body(toZoneView(zoneRepo.save(zone)));
    }

    @PutMapping("/zones/{id}")
    public ResponseEntity<ZoneView> updateZone(@PathVariable Integer id, @Valid @RequestBody ZoneRequest req) {
        ReservationZone zone = zoneRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + id));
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
        return ResponseEntity.ok(toZoneView(zoneRepo.save(zone)));
    }

    @DeleteMapping("/zones/{id}")
    public ResponseEntity<Void> deleteZone(@PathVariable Integer id) {
        ReservationZone zone = zoneRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + id));
        zoneRepo.delete(zone);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/blocks")
    public ResponseEntity<List<DateBlockView>> listBlocks() {
        return ResponseEntity.ok(blockRepo.findByActiveTrueOrderByBlockDateAsc().stream()
                .map(this::toBlockView)
                .toList());
    }

    @PostMapping("/blocks")
    public ResponseEntity<DateBlockView> createBlock(@Valid @RequestBody DateBlockRequest req) {
        ReservationZone zone = null;
        if (req.zoneId() != null) {
            zone = zoneRepo.findById(req.zoneId())
                    .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con ID: " + req.zoneId()));
        }
        ReservationDateBlock block = new ReservationDateBlock(
                req.blockDate(),
                zone,
                InputSanitizer.cleanText(req.reason()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toBlockView(blockRepo.save(block)));
    }

    @DeleteMapping("/blocks/{id}")
    public ResponseEntity<Void> deleteBlock(@PathVariable Integer id) {
        ReservationDateBlock block = blockRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Bloqueo no encontrado con ID: " + id));
        block.setActive(false);
        blockRepo.save(block);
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
        zone.setIcon(req.icon() != null && !req.icon().isBlank() ? req.icon().trim() : "🍸");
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

    private DateBlockView toBlockView(ReservationDateBlock b) {
        return new DateBlockView(
                b.getId(),
                b.getBlockDate(),
                b.getZone() != null ? b.getZone().getId() : null,
                b.getZone() != null ? b.getZone().getName() : "Todo el local",
                b.getReason(),
                b.isActive());
    }
}
