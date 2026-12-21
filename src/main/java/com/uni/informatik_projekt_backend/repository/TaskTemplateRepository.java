package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.TaskTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface TaskTemplateRepository extends JpaRepository<TaskTemplate, UUID> {
    List<TaskTemplate> findByFamilyIdOrderByTitle(UUID familyId);
}
