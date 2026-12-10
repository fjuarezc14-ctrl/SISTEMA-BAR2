package com.percy.cursos.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReservationPolicy;

@Repository
public interface ReservationPolicyRepository extends JpaRepository<ReservationPolicy, Integer> {
}
