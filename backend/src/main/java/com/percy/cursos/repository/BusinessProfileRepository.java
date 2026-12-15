package com.percy.cursos.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import com.percy.cursos.model.BusinessProfile;

public interface BusinessProfileRepository extends JpaRepository<BusinessProfile, Integer> {
}
