package com.uni.informatik_projekt_backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "tasks")
public class Task {

    public static final String OPEN = "open";
    /** Zugewiesen und in Bearbeitung. */
    public static final String ACCEPTED = "accepted";
    /** Vom Kind als erledigt gemeldet, wartet auf Bestätigung. */
    public static final String DONE = "done";
    /** Von den Eltern bestätigt, Belohnung ist gebucht. */
    public static final String APPROVED = "approved";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "assigned_to")
    private UUID assignedTo;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "reward_cents", nullable = false)
    private Long rewardCents;

    @Column(name = "due_date")
    private LocalDate dueDate;

    /** null = bis Ende des Tages. */
    @Column(name = "due_time")
    private LocalTime dueTime;

    private String recurrence; // null = einmalig, 'weekly', 'monthly'

    @Column(nullable = false)
    private String status; // siehe Konstanten oben

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "reward_tx_id")
    private UUID rewardTxId;

    /** Kommentar der Eltern bei der letzten Rückgabe. */
    @Column(name = "return_comment", columnDefinition = "TEXT")
    private String returnComment;

    /** Abgelaufen und von den Eltern beendet (ohne Belohnung). */
    @Column(nullable = false)
    private boolean archived;

    /** Zeitpunkt der Bestätigung oder des Beendens. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** Gelöschte Aufgaben bleiben gespeichert, damit "Rückgängig" funktioniert. */
    @JsonIgnore
    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Task() {}

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public void setFamilyId(UUID familyId) {
        this.familyId = familyId;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(UUID createdBy) {
        this.createdBy = createdBy;
    }

    public UUID getAssignedTo() {
        return assignedTo;
    }

    public void setAssignedTo(UUID assignedTo) {
        this.assignedTo = assignedTo;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Long getRewardCents() {
        return rewardCents;
    }

    public void setRewardCents(Long rewardCents) {
        this.rewardCents = rewardCents;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public String getRecurrence() {
        return recurrence;
    }

    public void setRecurrence(String recurrence) {
        this.recurrence = recurrence;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public UUID getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(UUID approvedBy) {
        this.approvedBy = approvedBy;
    }

    public UUID getRewardTxId() {
        return rewardTxId;
    }

    public void setRewardTxId(UUID rewardTxId) {
        this.rewardTxId = rewardTxId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public LocalTime getDueTime() {
        return dueTime;
    }

    public void setDueTime(LocalTime dueTime) {
        this.dueTime = dueTime;
    }

    public String getReturnComment() {
        return returnComment;
    }

    public void setReturnComment(String returnComment) {
        this.returnComment = returnComment;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }
}
