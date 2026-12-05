package com.percy.cursos.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import com.percy.cursos.dto.AperturaCajaRequest;
import com.percy.cursos.dto.OpeningChecklist;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.DigitalPaymentChannel;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.PaymentMethodSettingRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.util.CashDenominations;
import com.percy.cursos.util.InputSanitizer;

@Service
public class CashOpeningService {
    private final TurnoCajaRepository shifts;
    private final CashAuditEventRepository audit;
    private final PedidoService orderService;
    private final PedidoRepository orders;
    private final QrOrderPaymentRepository qrPayments;
    private final PaymentMethodSettingRepository paymentSettings;
    private final BarEventRepository events;

    public CashOpeningService(TurnoCajaRepository shifts, CashAuditEventRepository audit, PedidoService orderService,
            PedidoRepository orders,
            QrOrderPaymentRepository qrPayments, PaymentMethodSettingRepository paymentSettings,
            BarEventRepository events) {
        this.shifts = shifts;
        this.audit = audit;
        this.orderService = orderService;
        this.orders = orders;
        this.qrPayments = qrPayments;
        this.paymentSettings = paymentSettings;
        this.events = events;
    }

    public TurnoCaja open(Usuario operator, CashRegister register, AperturaCajaRequest request) {
        BigDecimal counted = request.getFondoInicial();
        String denominations = null;
        if (request.getDenominations() != null) {
            CashDenominations.Count count = CashDenominations.count(request.getDenominations());
            if (count.total().compareTo(counted) != 0) {
                throw new BadRequestException("El fondo inicial no coincide con el conteo por denominación.");
            }
            counted = count.total();
            denominations = count.json();
        }
        String note = InputSanitizer.cleanText(request.getOpeningNote());
        Usuario authorizer = null;
        BigDecimal suggested = register.getSuggestedOpeningFloat();
        if (suggested != null && counted.subtract(suggested).abs().compareTo(register.getOpeningTolerance()) > 0) {
            if (note == null || request.getAdminPin() == null || request.getAdminPin().isBlank()) {
                throw new ConflictException("La diferencia supera la tolerancia. Ingresa el motivo y el PIN de un administrador.");
            }
            authorizer = orderService.validarPinAdmin(request.getAdminPin(), operator.getUsername());
        }

        TurnoCaja shift = new TurnoCaja(operator, register, counted);
        shift.recordOpening(previousShift(register), denominations, note, authorizer);
        TurnoCaja saved = shifts.saveAndFlush(shift);
        audit.save(new CashAuditEvent(CashAuditEvent.Type.SHIFT_OPENED, operator, null, saved, counted, note));
        if (saved.getOpeningDifference() != null && saved.getOpeningDifference().signum() != 0) {
            audit.save(new CashAuditEvent(CashAuditEvent.Type.OPENING_DIFFERENCE, operator,
                    saved.getHandoverFromUser(), saved, saved.getOpeningDifference(), note));
        }
        if (authorizer != null) {
            audit.save(new CashAuditEvent(CashAuditEvent.Type.OPENING_OVERRIDE, authorizer,
                    operator, saved, counted.subtract(suggested), note));
        }
        return saved;
    }

    public OpeningChecklist checklist(CashRegister register) {
        List<String> warnings = new ArrayList<>();
        TurnoCaja previous = previousShift(register);
        if (previous != null && orders.hasUnpaidAccountsAt(previous.getFechaCierre())) {
            warnings.add("Quedan cuentas del local pendientes desde el cierre anterior.");
        }
        if (qrPayments.existsByStatusIn(List.of(QrPaymentStatus.PENDING_DIGITAL_VERIFY,
                QrPaymentStatus.PENDING_WAITER_CASH, QrPaymentStatus.COLLECTED_BY_WAITER))) {
            warnings.add("Hay órdenes QR pendientes de liquidar.");
        }
        for (DigitalPaymentChannel channel : DigitalPaymentChannel.values()) {
            if (paymentSettings.findByChannel(channel).filter(setting -> setting.isComplete() && setting.isEnabled()).isEmpty()) {
                warnings.add("El cobro por QR de " + channel.name() + " no está disponible.");
            }
        }
        if (CashRegisterBootstrapService.DOOR_REGISTER_CODE.equals(register.getCode())
                && !events.findByEventDateAndStatus(LocalDate.now(), BarEventStatus.ACTIVE).isEmpty()) {
            warnings.add("Hay un evento activo hoy.");
        }
        OpeningChecklist.PreviousShift continuity = previous == null ? null : new OpeningChecklist.PreviousShift(
                previous.getId(), previous.getFechaCierre(), previous.getUsuario().getNombreCompleto(),
                previous.getConteoEfectivoCiego());
        return new OpeningChecklist(register.getSuggestedOpeningFloat(), register.getOpeningTolerance(), continuity, warnings);
    }

    private TurnoCaja previousShift(CashRegister register) {
        return shifts.findFirstByCashRegisterIdAndEstadoAndFechaCierreIsNotNullOrderByFechaCierreDescIdDesc(
                register.getId(), "CERRADO").orElse(null);
    }
}
