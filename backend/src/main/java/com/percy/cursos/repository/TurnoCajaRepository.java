package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.TurnoCaja;

/**
 * Multicaja: pueden coexistir varios turnos ABIERTO (uno por caja y uno por cajero), por eso
 * las búsquedas de turnos abiertos devuelven listas y nunca un resultado único global.
 */
@Repository
public interface TurnoCajaRepository extends JpaRepository<TurnoCaja, Integer> {

    List<TurnoCaja> findByUsuarioIdOrderByFechaAperturaDesc(Integer usuarioId);

    // Turno(s) abierto(s) del operador; las reglas de negocio garantizan como máximo uno
    @Query("SELECT t FROM TurnoCaja t WHERE t.usuario.id = :userId AND t.estado = 'ABIERTO' ORDER BY t.fechaApertura DESC")
    List<TurnoCaja> findOpenByUserId(@Param("userId") Integer userId);

    // QA-023: Bloqueo pesimista focalizado desde la primera lectura para serializar cobros/cierres concurrentes
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TurnoCaja t WHERE t.id = :id")
    Optional<TurnoCaja> findByIdForUpdate(@Param("id") Integer id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TurnoCaja t WHERE t.usuario.id = :userId AND t.estado = 'ABIERTO' ORDER BY t.fechaApertura DESC")
    List<TurnoCaja> findOpenByUserIdForUpdate(@Param("userId") Integer userId);

    // Turno(s) abierto(s) en una caja; las reglas de negocio garantizan como máximo uno
    @Query("SELECT t FROM TurnoCaja t WHERE t.cashRegister.id = :registerId AND t.estado = 'ABIERTO' ORDER BY t.fechaApertura DESC")
    List<TurnoCaja> findOpenByCashRegisterId(@Param("registerId") Integer registerId);

    @Query("SELECT t FROM TurnoCaja t WHERE t.estado = 'ABIERTO' ORDER BY t.fechaApertura DESC")
    List<TurnoCaja> findAllOpen();

    // Turnos del consolidado: abiertos dentro de [from, to) y, solo cuando el rango incluye hoy,
    // los que siguen abiertos habiendo iniciado antes de :to (evita contaminar reportes históricos como "Ayer")
    @Query("SELECT t FROM TurnoCaja t WHERE (t.fechaApertura >= :from AND t.fechaApertura < :to) "
            + "OR (:includeOpen = true AND t.estado = 'ABIERTO' AND t.fechaApertura < :to) "
            + "ORDER BY t.fechaApertura DESC")
    List<TurnoCaja> findForConsolidatedSummary(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("includeOpen") boolean includeOpen);

    Optional<TurnoCaja> findFirstByCashRegisterIdAndEstadoAndFechaCierreIsNotNullOrderByFechaCierreDescIdDesc(
            Integer cashRegisterId, String estado);

    boolean existsByCashRegisterId(Integer registerId);

    // Migración: turnos anteriores a Multicaja quedan asignados a la caja por defecto
    @Modifying
    @Query("UPDATE TurnoCaja t SET t.cashRegister = :register WHERE t.cashRegister IS NULL")
    int assignRegisterWhereMissing(@Param("register") CashRegister register);
}
