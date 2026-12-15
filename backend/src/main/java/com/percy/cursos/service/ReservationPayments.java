package com.percy.cursos.service;

import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.*;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.service.storage.*;
import com.percy.cursos.util.InputSanitizer;
import java.time.*;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class ReservationPayments {
    private static final Logger log = LoggerFactory.getLogger(ReservationPayments.class);
    private final ReservationRepository reservations;
    private final PaymentGateway gateway;
    private final FileStorageService storage;

    public ReservationPayments(ReservationRepository reservations, PaymentGateway gateway, FileStorageService storage) {
        this.reservations = reservations;
        this.gateway = gateway;
        this.storage = storage;
    }

    public List<PaymentGateway.Destination> destinations(ReservationPolicy policy) {
        return gateway.destinations(policy);
    }

    public void hold(Reservation r, ReservationZone zone, ReservationPolicy policy, LocalDateTime now) {
        if (destinations(policy).isEmpty()) {
            throw new ConflictException("La zona todavía no tiene un medio de pago habilitado.");
        }
        r.setStatus(ReservationStatus.PENDING_PAYMENT);
        r.setPaymentStatus(ReservationPaymentStatus.PENDING);
        r.setPaymentReference(UUID.randomUUID().toString());
        r.setAmountDue(zone.getTablePrice());
        r.setCheckoutAmount(zone.checkoutAmount());
        r.setPaymentKind(zone.getPaymentKind());
        r.setRefundDeadlineHours(policy.getRefundDeadlineHours());
        resetDeadline(r, now, policy);
    }

    private void resetDeadline(Reservation r, LocalDateTime now, ReservationPolicy policy) {
        LocalDateTime deadline = now.plusMinutes(policy.getPaymentHoldMinutes());
        r.setPaymentExpiresAt(deadline.isBefore(arrival(r)) ? deadline : arrival(r));
    }

    private LocalDateTime arrival(Reservation r) {
        return r.getReservationDateTime().plusMinutes(r.getGraceMinutes());
    }

    public Reservation checkout(String reference) {
        Reservation r = reservations.findLockedByPaymentReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado"));
        expire(r, LocalDateTime.now());
        return r;
    }

    public Reservation upload(String reference, String channel, MultipartFile file, ReservationPolicy policy) {
        Reservation r = checkout(reference);
        requirePending(r);
        if (r.getReceiptPath() != null) throw new ConflictException("Tu captura ya está en revisión.");
        if (gateway instanceof SandboxPaymentGateway
                || destinations(policy).stream().noneMatch(d -> d.channel().equals(channel))) {
            throw new BadRequestException("Selecciona un medio de pago vigente.");
        }
        var stored = storage.store(file, StorageArea.RESERVATION_RECEIPT);
        r.setReceiptPath(stored.fileName());
        r.setReceiptUploadedAt(LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        r.setPaymentChannel(channel);
        r.setPaymentRejection(null);
        r.setPaymentExpiresAt(arrival(r));
        return r;
    }

    public FileContent receipt(Integer id) {
        var r = reservations.findById(id).orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (r.getReceiptUploadedAt() == null || !r.getReceiptUploadedAt().isAfter(LocalDateTime.now().minusDays(7))) {
            throw new ResourceNotFoundException("Captura no disponible");
        }
        return storage.load(StorageArea.RESERVATION_RECEIPT, r.getReceiptPath());
    }

    @Scheduled(fixedDelay = 60000)
    public void purgeReceipts() {
        Instant before = Instant.now().minus(Duration.ofDays(7));
        storage.purgeReservationReceipts(before);
        reservations.forgetOldReceipts(LocalDateTime.ofInstant(before, ZoneId.systemDefault()));
    }

    public enum ReviewAction { APPROVE, REJECT, REFUND }

    public record Review(
            @jakarta.validation.constraints.NotNull(message = "La acción es obligatoria")
            ReviewAction action,
            @jakarta.validation.constraints.Size(max = 160, message = "El detalle no puede superar 160 caracteres")
            String detail,
            LocalDateTime receiptUploadedAt) {}

    public Reservation review(Integer id, Review req, Usuario operator, ReservationPolicy policy) {
        if (!List.of("ROLE_ADMIN", "ROLE_HOST", "ROLE_CAJERO").contains(operator.getRol())) {
            throw new AccessDeniedException("Se requiere acceso a Puerta.");
        }
        if (req == null || req.action() == null) {
            throw new BadRequestException("Acción inválida");
        }
        boolean admin = "ROLE_ADMIN".equals(operator.getRol());
        if (!admin && req.action() != ReviewAction.APPROVE) throw new AccessDeniedException("Solo administrador");
        reservations.lockForCheckIn(id);
        var r = reservations.findById(id).orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        String detail = InputSanitizer.cleanText(req.detail());
        if (req.action() == ReviewAction.REFUND) {
            if (r.getPaymentStatus() != ReservationPaymentStatus.REFUND_PENDING) {
                throw new ConflictException("No hay una devolución pendiente.");
            }
            r.setRefundOperation(operation(detail));
            r.setPaymentStatus(ReservationPaymentStatus.REFUNDED);
        } else {
            requirePending(r);
            if (r.getReceiptUploadedAt() == null || !r.getReceiptUploadedAt().equals(req.receiptUploadedAt())) {
                throw new ConflictException("Actualiza la captura antes de revisarla.");
            }
            if (req.action() == ReviewAction.APPROVE) {
                confirm(r, r.getPaymentChannel() + "-" + operation(detail));
            } else if (req.action() == ReviewAction.REJECT) {
                if (detail == null || detail.length() > 160) throw new BadRequestException("Indica el motivo del rechazo.");
                r.setPaymentRejection(detail);
                r.setReceiptPath(null);
                r.setReceiptUploadedAt(null);
                resetDeadline(r, LocalDateTime.now(), policy);
            }
        }
        r.setReviewedBy(operator.getUsername());
        log.info("event=reservation_payment_review id={} action={} by={}", id, req.action(), operator.getUsername());
        return r;
    }

    private String operation(String value) {
        if (value == null || !value.matches("[A-Za-z0-9-]{4,64}")) {
            throw new BadRequestException("Indica el número de operación verificado (4 a 64 caracteres).");
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private void requirePending(Reservation r) {
        if (r.getStatus() != ReservationStatus.PENDING_PAYMENT || !LocalDateTime.now().isBefore(r.getPaymentExpiresAt())) {
            throw new ConflictException("La reserva ya no admite pagos.");
        }
    }

    private void confirm(Reservation r, String operation) {
        r.setPaymentId(operation);
        r.setPaidAt(LocalDateTime.now());
        r.setAmountPaid(r.getCheckoutAmount());
        r.setPaymentStatus(ReservationPaymentStatus.PAID);
        r.setStatus(ReservationStatus.CONFIRMED);
    }

    public void confirmSandbox(SandboxPaymentGateway.Event event) {
        if (!(gateway instanceof SandboxPaymentGateway)) throw new AccessDeniedException("Sandbox inactivo");
        if (event == null || event.reference() == null) throw new BadRequestException("Falta la referencia del pago.");
        var r = checkout(event.reference());
        String id = "SANDBOX-" + operation(event.operation());
        if (id.equals(r.getPaymentId())) return;
        requirePending(r);
        if (!"PAID".equals(event.status()) || !"PEN".equals(event.currency())
                || event.amount() == null || r.getCheckoutAmount().compareTo(event.amount()) != 0) {
            throw new BadRequestException("El pago no coincide con la reserva");
        }
        confirm(r, id);
    }

    public void cancel(Reservation r, LocalDateTime now) {
        if (r.getPaymentStatus() == ReservationPaymentStatus.PAID) {
            int hours = r.getRefundDeadlineHours();
            if (hours > 0 && now.plusHours(hours).isBefore(r.getReservationDateTime())) gateway.requestRefund(r);
            else r.setPaymentStatus(ReservationPaymentStatus.FORFEITED);
        }
        if (r.getPaymentStatus() == ReservationPaymentStatus.PENDING) {
            throw new ConflictException("Revisa el pago antes de cancelar.");
        }
        r.setStatus(ReservationStatus.CANCELLED);
    }

    public static void expire(Reservation r, LocalDateTime now) {
        if (r.getStatus() == ReservationStatus.PENDING_PAYMENT && !now.isBefore(r.getPaymentExpiresAt())) {
            r.setStatus(ReservationStatus.EXPIRED);
            r.setPaymentStatus(ReservationPaymentStatus.NONE);
        }
    }

    public static void noShow(Reservation r) {
        if (r.getPaymentStatus() == ReservationPaymentStatus.PAID) r.setPaymentStatus(ReservationPaymentStatus.FORFEITED);
        r.setStatus(ReservationStatus.NO_SHOW);
    }
}
