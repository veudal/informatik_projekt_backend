package com.uni.informatik_projekt_backend.model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/** Eine bereits verschickte Deadline-Erinnerung (Tabelle sent_reminders). */
@Entity
@Table(name = "sent_reminders")
public class SentReminder {

    /** Art, Objekt und Deadline, z. B. "task-day:&lt;id&gt;:2026-12-24". */
    @Id
    @Column(name = "reminder_key")
    private String key;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public SentReminder() {}

    public SentReminder(String key) {
        this.key = key;
    }

    public String getKey() { return key; }

    public Instant getCreatedAt() { return createdAt; }
}
