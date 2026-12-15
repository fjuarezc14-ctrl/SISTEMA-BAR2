package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.*;
import com.percy.cursos.repository.*;
import com.percy.cursos.service.storage.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

class ReservationPaymentsTest {
    private final ReservationRepository repo = mock(ReservationRepository.class);
    private final ReservationPolicy policy = new ReservationPolicy();
    private final ReservationZone box = new ReservationZone();
    private final Reservation r = new Reservation();
    private final LocalDateTime now = LocalDateTime.now();
    private final PaymentGateway gateway = new ManualPaymentGateway(mock(PaymentMethodSettingService.class));
    private final ReservationPayments payments = new ReservationPayments(repo, gateway, null);
    private final Usuario host = new Usuario("Host", "host", null, null, "ROLE_HOST");
    private final Usuario admin = new Usuario("Admin", "admin", null, null, "ROLE_ADMIN");

    ReservationPaymentsTest() {
        policy.setBankAccount("123456789");
        policy.setRefundDeadlineHours(24);
        box.setTablePrice(new BigDecimal("500.00"));
        box.setPaymentMode(PaymentMode.DEPOSIT);
        box.setDepositType(DepositType.PERCENT);
        box.setDepositValue(new BigDecimal("50"));
        r.setId(3);
        r.setReservationDateTime(now.plusDays(3));
        r.setGraceMinutes(90);
        payments.hold(r, box, policy, now);
        when(repo.findById(3)).thenReturn(Optional.of(r));
        when(repo.findLockedByPaymentReference(r.getPaymentReference())).thenReturn(Optional.of(r));
    }

    @Test
    void depositAndFullPricesAreValidated() {
        assertEquals(new BigDecimal("250.00"), r.getCheckoutAmount());
        assertEquals(new BigDecimal("500.00"), r.getAmountDue());
        box.setDepositValue(new BigDecimal("101"));
        assertThrows(BadRequestException.class, box::checkoutAmount);
        box.setDepositType(DepositType.FIXED);
        assertEquals(new BigDecimal("101"), box.checkoutAmount());
        box.setPaymentMode(PaymentMode.FULL);
        assertEquals(box.getTablePrice(), box.checkoutAmount());
    }

    @Test
    void pendingHoldExpiresAtTheBoundary() {
        ReservationPayments.expire(r, now.plusMinutes(15).minusNanos(1));
        assertEquals(ReservationStatus.PENDING_PAYMENT, r.getStatus());
        ReservationPayments.expire(r, now.plusMinutes(15));
        assertEquals(ReservationStatus.EXPIRED, r.getStatus());
        assertEquals(ReservationPaymentStatus.NONE, r.getPaymentStatus());
        assertThrows(ConflictException.class, () -> payments.review(3, review(ReservationPayments.ReviewAction.APPROVE), host, policy));
    }

    private ReservationPayments.Review review(ReservationPayments.ReviewAction action) {
        return new ReservationPayments.Review(action, "OP123", r.getReceiptUploadedAt());
    }

    @Test
    void uploadHoldsUntilArrivalAndOnlyStaffVerificationConfirms(@TempDir Path dir) {
        var files = new FileStorageService(dir.toString(), 3145728);
        var flow = new ReservationPayments(repo, gateway, files);
        var receipt = new MockMultipartFile("file", "file.jpg", "image/jpeg", new byte[]{-1,-40,-1,1});
        flow.upload(r.getPaymentReference(), "BANK", receipt, policy);
        assertEquals(ReservationStatus.PENDING_PAYMENT, r.getStatus());
        assertEquals(r.getReservationDateTime().plusMinutes(90), r.getPaymentExpiresAt());
        assertThrows(ConflictException.class, () -> flow.upload(r.getPaymentReference(), "BANK", receipt, policy));
        assertThrows(AccessDeniedException.class, () -> flow.review(3, review(ReservationPayments.ReviewAction.REJECT), host, policy));
        var previous = review(ReservationPayments.ReviewAction.APPROVE);
        flow.review(3, review(ReservationPayments.ReviewAction.REJECT), admin, policy);
        assertNull(r.getReceiptPath());
        assertThrows(ConflictException.class, () -> flow.review(3, previous, host, policy));
        flow.upload(r.getPaymentReference(), "BANK", receipt, policy);
        flow.review(3, review(ReservationPayments.ReviewAction.APPROVE), host, policy);
        assertEquals(ReservationStatus.CONFIRMED, r.getStatus());
        assertEquals(r.getCheckoutAmount(), r.getAmountPaid());
        assertThrows(ConflictException.class, () -> flow.review(3, review(ReservationPayments.ReviewAction.APPROVE), host, policy));
        ReservationPayments.noShow(r);
        assertEquals(ReservationPaymentStatus.FORFEITED, r.getPaymentStatus());
    }

    @Test
    void purgeRemovesOnlyReservationImagesOfSevenDaysOrOlder(@TempDir Path dir) throws Exception {
        var files = new FileStorageService(dir.toString(), 3145728);
        byte[] data = {-1, -40, -1, 1};
        var area = StorageArea.RESERVATION_RECEIPT;
        var old = files.store(data, "image/jpeg", area);
        var other = files.store(data, "image/jpeg", StorageArea.PAYMENT_RECEIPT);
        var recent = files.store(data, "image/jpeg", area);
        var before = Instant.now().minus(Duration.ofDays(7));
        Files.setLastModifiedTime(dir.resolve(area.getDirectoryName()).resolve(old.fileName()), FileTime.from(before.minusSeconds(1)));
        files.purgeReservationReceipts(before);
        assertThrows(ResourceNotFoundException.class, () -> files.load(area, old.fileName()));
        assertNotNull(files.load(area, recent.fileName()));
        assertNotNull(files.load(StorageArea.PAYMENT_RECEIPT, other.fileName()));
    }

    @Test
    void sandboxRejectsForgedSignaturesAndDuplicateEventsAreHarmless() throws Exception {
        String key = UUID.randomUUID().toString();
        var sandbox = new SandboxPaymentGateway(key);
        var service = new ReservationPayments(repo, sandbox, null);
        String source = """
                {"reference":"%s","operation":"12345","status":"PAID","currency":"PEN","amount":250}
                """.formatted(r.getPaymentReference());
        byte[] body = source.getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        assertThrows(BadCredentialsException.class, () -> sandbox.verify(body, "00".repeat(32)));
        var event = sandbox.verify(body, HexFormat.of().formatHex(mac.doFinal(body)));
        assertThrows(BadRequestException.class, () -> service.confirmSandbox(
                new SandboxPaymentGateway.Event(event.reference(), "12345", "PAID", "PEN", BigDecimal.ONE)));
        service.confirmSandbox(event);
        var timestamp = r.getPaidAt();
        service.confirmSandbox(event);
        assertEquals(timestamp, r.getPaidAt());
        assertEquals(ReservationPaymentStatus.PAID, r.getPaymentStatus());
        assertEquals(new BigDecimal("250.00"), r.getAmountPaid());
    }

    @Test
    void refundsRequireStrictNoticeAndManualSettlement() {
        r.setPaymentStatus(ReservationPaymentStatus.PAID);
        payments.cancel(r, now);
        assertEquals(ReservationPaymentStatus.REFUND_PENDING, r.getPaymentStatus());
        assertThrows(AccessDeniedException.class, () -> payments.review(3, review(ReservationPayments.ReviewAction.REFUND), host, policy));
        payments.review(3, review(ReservationPayments.ReviewAction.REFUND), admin, policy);
        assertEquals(ReservationPaymentStatus.REFUNDED, r.getPaymentStatus());
        r.setPaymentStatus(ReservationPaymentStatus.PAID);
        payments.cancel(r, r.getReservationDateTime().minusHours(24));
        assertEquals(ReservationPaymentStatus.FORFEITED, r.getPaymentStatus());
        r.setRefundDeadlineHours(0);
        r.setPaymentStatus(ReservationPaymentStatus.PAID);
        payments.cancel(r, now);
        assertEquals(ReservationPaymentStatus.FORFEITED, r.getPaymentStatus());
    }

    @Test
    void sharedCreditIsAppliedOnlyOnceAndReturnedOnVoid() {
        r.setPaymentStatus(ReservationPaymentStatus.PAID);
        r.setAmountPaid(r.getCheckoutAmount());
        var first = order("160");
        var second = order("180");
        r.setPaymentKind(PaymentKind.TABLE_FEE);
        assertEquals(0, first.getReservationCredit().signum());
        r.setPaymentKind(PaymentKind.CONSUMABLE);
        assertEquals(new BigDecimal("160"), first.applyReservationCredit());
        assertEquals(0, first.amountToCollect().signum());
        assertEquals(new BigDecimal("90.00"), second.applyReservationCredit());
        assertEquals(new BigDecimal("90.00"), second.amountToCollect());
        second.applyReservationCredit();
        assertEquals(new BigDecimal("250.00"), r.getCreditUsed());
        first.releaseReservationCredit();
        first.releaseReservationCredit();
        assertEquals(new BigDecimal("90.00"), r.getCreditUsed());
    }

    private Pedido order(String total) {
        var session = new TableSession();
        session.setReservation(r);
        var order = new Pedido();
        order.setTableSession(session);
        order.setTotalAcumulado(new BigDecimal(total));
        return order;
    }

    @Test
    void dailyCutoffDoesNotAffectFutureDates() {
        var date = now.toLocalDate();
        policy.setBookingCutoffTime("12:00");
        ReservationService.checkBookingCutoff(policy, date, date.atTime(11,59));
        assertEquals("BOOKING_CLOSED", assertThrows(ConflictException.class,
                () -> ReservationService.checkBookingCutoff(policy, date, date.atTime(12,0))).getCode());
        ReservationService.checkBookingCutoff(policy, date.plusDays(1), date.atTime(13,0));
    }

    @Test
    void doorChecksDayToleranceAndPreviousNight() {
        LocalDate friday = LocalDate.of(2026,12,11);
        assertFalse(ReservationService.statusAt(policy, friday.atTime(20,59)).open());
        assertTrue(ReservationService.statusAt(policy, friday.atTime(21,0)).open());
        assertFalse(ReservationService.statusAt(policy, friday.plusDays(2).atTime(22,0)).open());
        policy.setArrivalCutoffTime("01:00");
        assertEquals(friday, ReservationService.statusAt(policy, friday.plusDays(1).atTime(0,30)).serviceDate());
    }

    @Test
    void closedDoorRejectsScansAndCheckInExceptAdminWithReason() {
        var policies = mock(ReservationPolicyRepository.class);
        policy.setOpenDays(now.plusDays(3).getDayOfWeek().name());
        when(policies.findById(1)).thenReturn(Optional.of(policy));
        r.setReservationDateTime(now);
        var doorAudit = mock(DoorAuditService.class);
        var service = new ReservationService(repo, null, null, null, null, policies, null, null, null, payments, doorAudit);
        assertEquals("DOOR_NOT_OPEN", assertThrows(ConflictException.class,
                () -> service.checkInAllGuests(3, host, "motivo")).getCode());
        assertThrows(ConflictException.class, () -> service.findReservationPass("AA", host, null));
        assertThrows(ConflictException.class, () -> service.requireDoor(admin, "   ", "lookup", null));
        service.requireDoor(admin, "Evento privado", "lookup", null);
        verify(doorAudit).recordOverride(eq(admin), eq("lookup"), isNull(), eq("Evento privado"), any());
        assertThrows(BadRequestException.class, () -> payments.review(3, review(null), admin, policy));
    }
}
