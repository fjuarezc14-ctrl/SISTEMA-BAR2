package com.percy.cursos.service;

import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.DoorAuditEventResponse;
import com.percy.cursos.model.DoorAuditEvent;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.DoorAuditEventRepository;

/**
 * Servicio de auditoría para registrar y consultar overrides administrativos en Puerta.
 */
@Service
public class DoorAuditService {

    private final DoorAuditEventRepository repository;

    public DoorAuditService(DoorAuditEventRepository repository) {
        this.repository = repository;
    }

    /**
     * Persiste un override en una transacción independiente para que quede registrado incluso desde consultas readOnly.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordOverride(Usuario operator, String action, Integer reservationId, String reason, LocalDate serviceDate) {
        repository.save(new DoorAuditEvent(
                DoorAuditEvent.Type.DOOR_OVERRIDE,
                operator,
                action,
                reservationId,
                reason,
                serviceDate));
    }

    @Transactional(readOnly = true)
    public List<DoorAuditEventResponse> listRecent() {
        return repository.findTop100ByOrderByCreatedAtDesc().stream()
                .map(ev -> new DoorAuditEventResponse(
                        ev.getId(),
                        ev.getEventType().name(),
                        ev.getOperator().getUsername(),
                        ev.getOperator().getNombreCompleto(),
                        ev.getAction(),
                        ev.getReservationId(),
                        ev.getReason(),
                        ev.getServiceDate(),
                        ev.getCreatedAt()))
                .toList();
    }
}
