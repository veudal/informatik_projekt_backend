package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.GoalContribution;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GoalContributionRepository extends JpaRepository<GoalContribution, UUID> {
    List<GoalContribution> findByGoalId(UUID goalId);
    List<GoalContribution> findByUserId(UUID userId);

    /** Bisher insgesamt in das Ziel eingezahlter Betrag. */
    @Query("select coalesce(sum(c.amountCents), 0) from GoalContribution c where c.goalId = :goalId")
    Long sumAmountByGoalId(@Param("goalId") UUID goalId);
}
