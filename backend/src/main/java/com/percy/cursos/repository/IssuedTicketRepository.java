package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.IssuedTicket;

@Repository
public interface IssuedTicketRepository extends JpaRepository<IssuedTicket, Integer> {

    long countByTierEventIdAndStatus(Integer eventId, com.percy.cursos.model.IssuedTicketStatus status);

    Optional<IssuedTicket> findByQrToken(String qrToken);

    Optional<IssuedTicket> findByTicketCodeIgnoreCase(String ticketCode);

    @Query("SELECT t FROM IssuedTicket t WHERE t.qrToken = :tokenOrCode OR UPPER(t.ticketCode) = UPPER(:tokenOrCode)")
    Optional<IssuedTicket> findByQrTokenOrTicketCode(@Param("tokenOrCode") String tokenOrCode);

    @Modifying
    @Query("UPDATE IssuedTicket t SET t.status = t.status "
            + "WHERE t.qrToken = :code OR UPPER(t.ticketCode) = UPPER(:code)")
    void lockForScan(@Param("code") String code);

    List<IssuedTicket> findTop50ByOrderByIssuedAtDesc();

    List<IssuedTicket> findByVentaId(Integer ventaId);
}
