package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.SentReminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Repository
public interface SentReminderRepository extends JpaRepository<SentReminder, String> {

    @Transactional
    @Modifying
    @Query("delete from SentReminder r where r.createdAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
