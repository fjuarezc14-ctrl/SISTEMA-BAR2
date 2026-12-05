package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.percy.cursos.model.WaiterShift;

public interface WaiterShiftRepository extends JpaRepository<WaiterShift, Integer> {
    @Modifying
    @Query("UPDATE WaiterShift s SET s.version = s.version + 1 WHERE s.id = :id AND s.status = :status")
    int claimHandover(@Param("id") Integer id, @Param("status") WaiterShift.Status status);

    @Query("SELECT s FROM WaiterShift s JOIN FETCH s.waiter WHERE s.status IN :statuses ORDER BY s.openedAt, s.id")
    List<WaiterShift> findByStatuses(@Param("statuses") Collection<WaiterShift.Status> statuses);

    @Query("""
            SELECT s FROM WaiterShift s JOIN FETCH s.waiter
            WHERE s.openedAt >= :from AND s.openedAt < :to
            ORDER BY s.id
            """)
    List<WaiterShift> findOpenedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<WaiterShift> findByStatusOrderByClosedAtAscIdAsc(WaiterShift.Status status);

    Optional<WaiterShift> findByPaymentShiftId(Integer paymentShiftId);

    Optional<WaiterShift> findByWaiterIdAndStatus(Integer waiterId, WaiterShift.Status status);

    Optional<WaiterShift> findFirstByWaiterIdOrderByOpenedAtDescIdDesc(Integer waiterId);
}
