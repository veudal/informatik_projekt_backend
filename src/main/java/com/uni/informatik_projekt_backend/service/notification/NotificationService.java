package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.Notification;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.NotificationRepository;
import com.uni.informatik_projekt_backend.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Verschickt Benachrichtigungen. Kennt keine Aufgaben, Ziele oder Überweisungen –
 * die Texte bauen {@link TaskNotifications}, {@link GoalNotifications} und {@link TransferNotifications}.
 * <p>
 * Jede Benachrichtigung läuft über {@link #notifyUser}: Wird später Push eingebaut,
 * reicht es, ihn dort einmal anzuschließen.
 */
@Service
public class NotificationService {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    public NotificationService(NotificationRepository notificationRepository, UserRepository userRepository) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
    }

    // -------------------------------------------------------------------------
    // Verschicken
    // -------------------------------------------------------------------------

    /** Eine Benachrichtigung für genau einen Benutzer. */
    public void notifyUser(UUID userId, String title, String body) {
        if (userId == null) return;
        notificationRepository.save(new Notification(userId, title, body));
        // Hier später: Push an alle Geräte des Benutzers senden
    }

    /** Dieselbe Benachrichtigung für mehrere Benutzer. */
    public void notifyUsers(Collection<UUID> userIds, String title, String body) {
        userIds.forEach(id -> notifyUser(id, title, body));
    }

    // -------------------------------------------------------------------------
    // Empfänger
    // -------------------------------------------------------------------------

    public List<User> membersOf(UUID familyId) {
        if (familyId == null) return List.of();
        return userRepository.findByFamilyId(familyId);
    }

    /** Eltern = Rolle admin (wie in TaskService). */
    public List<UUID> parentIdsOf(UUID familyId) {
        return membersOf(familyId).stream()
                .filter(u -> "admin".equals(u.getRole()))
                .map(User::getId)
                .toList();
    }

    public User user(UUID userId) {
        return userId == null ? null : userRepository.findById(userId).orElse(null);
    }

    // -------------------------------------------------------------------------
    // Formatierung für die Texte
    // -------------------------------------------------------------------------

    public static String name(User user) {
        if (user == null) return "Ein Familienmitglied";
        if (user.getFirstName() != null && !user.getFirstName().isBlank()) return user.getFirstName().trim();
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName().trim();
        return "Ein Familienmitglied";
    }

    public static String euro(Long cents) {
        return String.format(Locale.GERMANY, "%.2f €", (cents != null ? cents : 0L) / 100.0);
    }

    public static String date(LocalDate date) {
        return date.format(DATE);
    }

    public static String time(LocalTime time) {
        return time.format(TIME);
    }

    public static String quoted(String text) {
        return "„" + text + "“";
    }
}
