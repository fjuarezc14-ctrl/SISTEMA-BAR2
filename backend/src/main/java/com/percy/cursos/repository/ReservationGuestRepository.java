package com.percy.cursos.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReservationGuest;

@Repository
public interface ReservationGuestRepository extends JpaRepository<ReservationGuest, Integer> {
}
