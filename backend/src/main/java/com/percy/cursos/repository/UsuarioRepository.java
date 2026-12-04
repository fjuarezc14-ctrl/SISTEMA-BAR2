package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Usuario;

@Repository
public interface UsuarioRepository extends JpaRepository<Usuario, Integer> {
    // Toma el bloqueo de escritura del operador hasta el fin de la transacción, sin cambiar sus datos.
    @Modifying
    @Query("UPDATE Usuario u SET u.activo = u.activo WHERE u.id = :id")
    void lockForShiftOpening(@Param("id") Integer id);

    Optional<Usuario> findByUsername(String username);
    Optional<Usuario> findByPin(String pin);
    boolean existsByUsername(String username);
    boolean existsByPin(String pin);
    List<Usuario> findByActivoTrue();
    List<Usuario> findByRol(String rol);
    List<Usuario> findByRolAndActivoTrue(String role);
    long countByRolAndActivoTrue(String rol);
}
