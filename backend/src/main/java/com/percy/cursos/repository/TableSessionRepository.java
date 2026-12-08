package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;

@Repository
public interface TableSessionRepository extends JpaRepository<TableSession, Integer> {
    // Serializa el reclamo antes de consultar el mozo asignado.
    @Modifying
    @Query("UPDATE TableSession ts SET ts.status = ts.status WHERE ts.id = :id")
    void lockForClaim(@Param("id") Integer id);


    @Query("SELECT ts FROM TableSession ts WHERE ts.mesa.id = :mesaId AND ts.status <> 'CLOSED' ORDER BY ts.openedAt DESC")
    List<TableSession> findActiveByMesaId(@Param("mesaId") Integer mesaId);

    default Optional<TableSession> findCurrentByMesaId(Integer mesaId) {
        return findActiveByMesaId(mesaId).stream().findFirst();
    }

    List<TableSession> findByStatusInOrderByOpenedAtAsc(List<TableSessionStatus> statuses);

    List<TableSession> findByAssignedWaiterIdAndStatusOrderByOpenedAtDesc(Integer waiterId, TableSessionStatus status);

    Optional<TableSession> findBySessionToken(String sessionToken);
}
