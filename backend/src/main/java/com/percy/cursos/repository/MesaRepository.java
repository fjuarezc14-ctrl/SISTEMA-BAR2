package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Mesa;

@Repository
public interface MesaRepository extends JpaRepository<Mesa, Integer> {
    Optional<Mesa> findByNumeroMesa(String numeroMesa);
    Optional<Mesa> findByQrToken(String qrToken);
    boolean existsByNumeroMesa(String numeroMesa);
    List<Mesa> findByEstado(String estado);
    List<Mesa> findAllByOrderByNumeroMesaAsc();
}
