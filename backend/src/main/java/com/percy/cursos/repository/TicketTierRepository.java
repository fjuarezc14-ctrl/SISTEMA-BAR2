package com.percy.cursos.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.TicketTier;

@Repository
public interface TicketTierRepository extends JpaRepository<TicketTier, Integer> {
    List<TicketTier> findByEventIdOrderByPriceAsc(Integer eventId);
}
