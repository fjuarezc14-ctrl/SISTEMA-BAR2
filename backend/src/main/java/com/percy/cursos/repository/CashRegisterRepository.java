package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.CashRegister;
import jakarta.persistence.LockModeType;

@Repository
public interface CashRegisterRepository extends JpaRepository<CashRegister, Integer> {

    Optional<CashRegister> findByCode(String code);

    boolean existsByCode(String code);

    List<CashRegister> findAllByOrderByCodeAsc();

    List<CashRegister> findByActiveTrueOrderByCodeAsc();

    // Serializa la validación de códigos de operación entre pedidos de mesas distintas.
    @Modifying
    @Query("UPDATE CashRegister c SET c.active = c.active WHERE c.code = :code")
    void lockForOperationCode(@Param("code") String code);

    /**
     * Carga la caja forzando el incremento de su versión al confirmar la transacción.
     * Si dos cajeros abren turno en la misma caja al mismo tiempo, el segundo commit falla con
     * bloqueo optimista (funciona igual en PostgreSQL y SQLite, sin SELECT ... FOR UPDATE).
     */
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("SELECT c FROM CashRegister c WHERE c.id = :id")
    Optional<CashRegister> findByIdForShiftOpening(@Param("id") Integer id);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE CashRegister c SET c.version = c.version + 1 WHERE c.id = :id AND c.version = :version")
    int touchVersion(@Param("id") Integer id, @Param("version") Long version);
}
