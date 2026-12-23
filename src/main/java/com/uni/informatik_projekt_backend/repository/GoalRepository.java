package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.Goal;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GoalRepository extends JpaRepository<Goal, UUID> {
    List<Goal> findByFamilyId(UUID familyId);
    List<Goal> findByOwnerId(UUID ownerId);
    List<Goal> findByFamilyIdAndStatus(UUID familyId, String status);
    List<Goal> findByStatusAndDeadlineBefore(String status, LocalDate date);

    List<Goal> findByStatusAndDeadline(String status, LocalDate date);

    /** Sperrt das Ziel bis zum Ende der Transaktion (verhindert parallele Übereinzahlungen). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Goal g where g.id = :id")
    Optional<Goal> findByIdForUpdate(@Param("id") UUID id);
}
