package com.uni.informatik_projekt_backend.controller;

import com.uni.informatik_projekt_backend.model.Notification;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.NotificationRepository;
import com.uni.informatik_projekt_backend.repository.UserRepository;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Benachrichtigungen des angemeldeten Benutzers (jeder sieht nur seine eigenen). */
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private UserRepository userRepository;

    /** Alle Benachrichtigungen, neueste zuerst. */
    @GetMapping
    public List<Notification> getMyNotifications() {
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(currentUser().getId());
    }

    @GetMapping("/unread-count")
    public long getUnreadCount() {
        return notificationRepository.countByUserIdAndReadAtIsNull(currentUser().getId());
    }

    /** Markiert eine Benachrichtigung als gelesen (beim Öffnen). */
    @PostMapping("/{id}/read")
    public Notification markAsRead(@PathVariable UUID id) {
        Notification notification = notificationRepository.findByIdAndUserId(id, currentUser().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Benachrichtigung nicht gefunden."));
        if (notification.getReadAt() == null) {
            notification.setReadAt(Instant.now());
            notification = notificationRepository.save(notification);
        }
        return notification;
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
    }
}
