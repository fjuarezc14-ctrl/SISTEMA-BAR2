package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Mesa;

@Repository
public interface MesaRepository extends JpaRepository<Mesa, Integer> {
    Optional<Mesa> findByNumeroMesa(String numeroMesa);
    Optional<Mesa> findByQrToken(String qrToken);

    @Modifying
    @Query("UPDATE Mesa m SET m.estado = m.estado WHERE m.qrToken = :token")
    void lockForQrOrder(@Param("token") String token);

    @Modifying
    @Query("UPDATE Mesa m SET m.estado = m.estado WHERE m.id = :id")
    void lockForReservation(@Param("id") Integer id);
    boolean existsByNumeroMesa(String numeroMesa);
    List<Mesa> findByEstado(String estado);
    List<Mesa> findAllByOrderByNumeroMesaAsc();
    long countByZoneNameIgnoreCase(String zoneName);

    @Modifying
    @Query("UPDATE Mesa m SET m.zoneName = :newName WHERE LOWER(m.zoneName) = LOWER(:oldName)")
    int renameZone(@Param("oldName") String oldName, @Param("newName") String newName);
}
