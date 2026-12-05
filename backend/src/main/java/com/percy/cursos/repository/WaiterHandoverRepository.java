package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.percy.cursos.model.WaiterHandover;

public interface WaiterHandoverRepository extends JpaRepository<WaiterHandover, Integer> {
    @Query("""
            SELECT h FROM WaiterHandover h
            JOIN FETCH h.waiterShift s JOIN FETCH s.waiter
            JOIN FETCH h.receivedBy
            JOIN FETCH h.cashierShift c LEFT JOIN FETCH c.cashRegister r
            WHERE h.createdAt >= :from AND h.createdAt < :to
            AND (:registerId IS NULL OR r.id = :registerId)
            ORDER BY h.createdAt DESC, h.id DESC
            """)
    List<WaiterHandover> findReceivedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
            @Param("registerId") Integer registerId);
}
