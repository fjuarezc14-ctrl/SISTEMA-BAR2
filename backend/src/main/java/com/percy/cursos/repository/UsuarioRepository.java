package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Usuario;
import jakarta.persistence.LockModeType;

@Repository
public interface UsuarioRepository extends JpaRepository<Usuario, Integer> {
    // Toma el bloqueo de escritura del operador hasta el fin de la transacción, sin cambiar sus datos.
    @Modifying
    @Query("UPDATE Usuario u SET u.activo = u.activo WHERE u.id = :id")
    void lockForShiftOpening(@Param("id") Integer id);

    Optional<Usuario> findByUsername(String username);
    Optional<Usuario> findByPinDigest(String pinDigest);
    boolean existsByUsername(String username);
    boolean existsByPinDigest(String pinDigest);
    List<Usuario> findByActivoTrue();
    List<Usuario> findByRol(String rol);
    List<Usuario> findByRolAndActivoTrue(String role);
    long countByRolAndActivoTrue(String rol);

    // Bloqueo optimista por operador: impide que el mismo cajero abra 2 cajas físicas en paralelo
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("SELECT u FROM Usuario u WHERE u.id = :id")
    Optional<Usuario> findByIdForShiftOpening(@Param("id") Integer id);

    // Incremento atómico de versión en BD: adquiere lock de fila en PostgreSQL e impide aperturas paralelas incluso con OSIV
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Usuario u SET u.version = u.version + 1 WHERE u.id = :id AND u.version = :version")
    int touchVersion(@Param("id") Integer id, @Param("version") Long version);
}
