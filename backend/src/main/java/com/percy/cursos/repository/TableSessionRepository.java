package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    // QA-024: Bloqueo pesimista desde primera lectura para serializar cierre de sesión y pedidos QR
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ts FROM TableSession ts WHERE ts.id = :id")
    Optional<TableSession> findByIdForUpdate(@Param("id") Integer id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ts FROM TableSession ts WHERE ts.sessionToken = :token")
    Optional<TableSession> findBySessionTokenForUpdate(@Param("token") String token);

    Optional<TableSession> findBySessionToken(String sessionToken);
}
