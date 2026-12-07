package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentStatus;

@Repository
public interface QrOrderPaymentRepository extends JpaRepository<QrOrderPayment, Integer> {

    @Query("""
            select count(q) > 0 from QrOrderPayment q left join q.tableSession.assignedWaiter w
            where q.receiptImagePath = :file and (w.username = :username or
                (w.id is null and q.status in ('PENDING_DIGITAL_VERIFY', 'PENDING_WAITER_CASH')))
            """)
    boolean canWaiterReadReceipt(@Param("file") String file, @Param("username") String username);

    Optional<QrOrderPayment> findByPedidoId(Integer pedidoId);

    List<QrOrderPayment> findByWaiterShiftIdOrderByCollectedAtDescIdDesc(Integer waiterShiftId);

    boolean existsByTableSessionAssignedWaiterIdAndStatusIn(Integer waiterId, List<QrPaymentStatus> statuses);

    boolean existsByStatusIn(List<QrPaymentStatus> statuses);

    boolean existsByOperationCodeIgnoreCase(String operationCode);

    List<QrOrderPayment> findByTableSessionIdOrderByCreatedAtDesc(Integer tableSessionId);

    List<QrOrderPayment> findByStatusInOrderByCreatedAtAsc(List<QrPaymentStatus> statuses);

    @Query("SELECT COUNT(q) > 0 FROM QrOrderPayment q WHERE q.tableSession.id = :sessionId "
            + "AND q.status IN ('PENDING_DIGITAL_VERIFY', 'PENDING_WAITER_CASH', 'COLLECTED_BY_WAITER')")
    boolean hasPendingSettlementInSession(@Param("sessionId") Integer sessionId);
}
