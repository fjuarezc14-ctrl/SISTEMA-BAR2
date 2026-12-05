package com.percy.cursos.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import com.percy.cursos.dto.CashAuditEntry;
import com.percy.cursos.model.CashAuditEvent;

public interface CashAuditEventRepository extends JpaRepository<CashAuditEvent, Integer> {
    @Query(value = """
            SELECT new com.percy.cursos.dto.CashAuditEntry(e.id, e.eventType, a.id, u.id,
                r.id, e.shiftId, e.waiterShiftId, e.amount, e.detail, e.createdAt)
            FROM CashAuditEvent e LEFT JOIN e.actor a LEFT JOIN e.targetUser u LEFT JOIN e.cashRegister r
            WHERE (:eventType IS NULL OR e.eventType = :eventType)
              AND (:cashRegisterId IS NULL OR r.id = :cashRegisterId)
            ORDER BY e.createdAt DESC, e.id DESC
            """, countQuery = """
            SELECT COUNT(e) FROM CashAuditEvent e LEFT JOIN e.cashRegister r
            WHERE (:eventType IS NULL OR e.eventType = :eventType)
              AND (:cashRegisterId IS NULL OR r.id = :cashRegisterId)
            """)
    Page<CashAuditEntry> search(CashAuditEvent.Type eventType, Integer cashRegisterId, Pageable pageable);
}
