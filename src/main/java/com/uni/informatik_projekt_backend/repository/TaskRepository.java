package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.Task;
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
public interface TaskRepository extends JpaRepository<Task, UUID> {
    List<Task> findByFamilyIdAndDeletedAtIsNull(UUID familyId);

    /** Kandidaten für Deadline-Erinnerungen: laufende Aufgaben mit Deadline im Zeitraum. */
    List<Task> findByStatusAndArchivedFalseAndDeletedAtIsNullAndDueDateBetween(
            String status, LocalDate from, LocalDate to);

    /** Sperrt die Aufgabe, damit die Belohnung nicht doppelt gebucht wird. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> findByIdForUpdate(@Param("id") UUID id);
}
