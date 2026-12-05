package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.percy.cursos.model.CashAuditEvent;

public record CashAuditEntry(Integer id, CashAuditEvent.Type eventType, Integer actorId,
        Integer targetUserId, Integer cashRegisterId, Integer shiftId, Integer waiterShiftId, BigDecimal amount,
        String detail, LocalDateTime createdAt) {}
