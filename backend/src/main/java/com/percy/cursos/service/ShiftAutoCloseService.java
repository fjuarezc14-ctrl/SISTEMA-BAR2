package com.percy.cursos.service;

import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

/**
 * Cierre automático diario de turnos olvidados (06:00, hora de Lima).
 * No inventa conteos: los turnos quedan cerrados sin arqueo para que el Administrador los revise.
 */
@Service
public class ShiftAutoCloseService {

    private static final Logger log = LoggerFactory.getLogger(ShiftAutoCloseService.class);
    static final String AUTO_CLOSE_DETAIL = "Cierre automático 06:00 · arqueo pendiente de revisión";

    private final WaiterShiftRepository waiterShifts;
    private final TurnoCajaRepository cashShifts;
    private final CashAuditEventRepository audit;

    public ShiftAutoCloseService(WaiterShiftRepository waiterShifts, TurnoCajaRepository cashShifts,
            CashAuditEventRepository audit) {
        this.waiterShifts = waiterShifts;
        this.cashShifts = cashShifts;
        this.audit = audit;
    }

    @Scheduled(cron = "${app.shifts.auto-close-cron:0 0 6 * * *}", zone = "America/Lima")
    public void closeForgottenShifts() {
        int closed = closeAllOpenShifts();
        if (closed > 0) {
            log.info("event=shifts_auto_closed count={}", closed);
        }
    }

    /** Cierra turnos de mozo/admin abiertos y cajas físicas abiertas; devuelve cuántos cerró. */
    @Transactional
    public int closeAllOpenShifts() {
        int count = 0;
        List<WaiterShift> openWaiterShifts = waiterShifts.findByStatuses(List.of(WaiterShift.Status.OPEN));
        for (WaiterShift shift : openWaiterShifts) {
            shift.forceClose();
            audit.save(CashAuditEvent.waiterMovement(CashAuditEvent.Type.FORCE_CLOSE, null, shift, null, null,
                    AUTO_CLOSE_DETAIL));
            count++;
        }
        waiterShifts.flush();

        // Cajas físicas que sigan abiertas (los canales digitales virtuales se mantienen)
        for (TurnoCaja turno : cashShifts.findAllOpen()) {
            boolean virtual = turno.getCashRegister() != null && turno.getCashRegister().isVirtualChannel();
            if (virtual) {
                continue;
            }
            turno.setFechaCierre(LocalDateTime.now());
            turno.setEstado("CERRADO");
            cashShifts.save(turno);
            audit.save(new CashAuditEvent(CashAuditEvent.Type.FORCE_CLOSE, null, turno.getUsuario(), turno, null,
                    AUTO_CLOSE_DETAIL));
            count++;
        }
        return count;
    }
}
