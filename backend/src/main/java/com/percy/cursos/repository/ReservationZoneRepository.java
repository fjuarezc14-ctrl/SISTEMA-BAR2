package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReservationZone;

@Repository
public interface ReservationZoneRepository extends JpaRepository<ReservationZone, Integer> {

    List<ReservationZone> findAllByOrderByDisplayOrderAscNameAsc();

    List<ReservationZone> findByActiveTrueOrderByDisplayOrderAscNameAsc();

    Optional<ReservationZone> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);
}
