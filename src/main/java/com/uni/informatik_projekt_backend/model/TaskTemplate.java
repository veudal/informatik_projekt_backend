package com.uni.informatik_projekt_backend.model;

import jakarta.persistence.*;

import java.util.UUID;

/** Gespeicherte Vorlage (Favorit) einer Familie, aus der neue Aufgaben entstehen. */
@Entity
@Table(name = "task_templates")
public class TaskTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "reward_cents", nullable = false)
    private Long rewardCents;

    private String recurrence; // null = einmalig, 'weekly', 'monthly'

    public TaskTemplate() {}

    public TaskTemplate(UUID familyId, String title, String description, Long rewardCents, String recurrence) {
        this.familyId = familyId;
        this.title = title;
        this.description = description;
        this.rewardCents = rewardCents;
        this.recurrence = recurrence;
    }

    public UUID getId() { return id; }

    public UUID getFamilyId() { return familyId; }

    public String getTitle() { return title; }

    public String getDescription() { return description; }

    public Long getRewardCents() { return rewardCents; }

    public String getRecurrence() { return recurrence; }
}
