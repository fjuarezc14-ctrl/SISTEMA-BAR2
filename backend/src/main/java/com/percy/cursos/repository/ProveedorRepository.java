package com.percy.cursos.repository;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Proveedor;

@Repository
public interface ProveedorRepository extends JpaRepository<Proveedor, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Proveedor p where p.id = :id")
    Optional<Proveedor> findForPurchase(@Param("id") Integer id);

    Optional<Proveedor> findByRucDni(String rucDni);
    boolean existsByRucDni(String rucDni);
}
