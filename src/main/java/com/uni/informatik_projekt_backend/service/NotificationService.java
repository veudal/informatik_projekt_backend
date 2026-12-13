package com.uni.informatik_projekt_backend.service;

import com.uni.informatik_projekt_backend.model.Goal;
import com.uni.informatik_projekt_backend.model.Notification;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.NotificationRepository;
import com.uni.informatik_projekt_backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class NotificationService {

    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private UserRepository userRepository;

    /**
     * Benachrichtigt alle Mitglieder der Familie (auch den Einzahler selbst)
     * über eine Einzahlung in ein Sparziel.
     *
     * @param newTotalCents Stand des Ziels nach der Einzahlung
     */
    public void notifyGoalContribution(User contributor, Goal goal, long amountCents, long newTotalCents) {
        String title = "Einzahlung in „" + goal.getGoalName() + "“";
        String progress = "Aktueller Stand: " + euro(newTotalCents) + " von " + euro(goal.getTargetCents()) + ".";
        boolean reached = goal.getTargetCents() != null && newTotalCents >= goal.getTargetCents();
        String reachedNote = reached ? "\n\nDas Ziel ist damit erreicht! 🎉" : "";

        List<Notification> notifications = userRepository.findByFamilyId(goal.getFamilyId()).stream()
                .map(member -> {
                    boolean self = member.getId().equals(contributor.getId());
                    String who = self ? "Du hast" : name(contributor) + " hat";
                    String body = who + " " + euro(amountCents) + " in das Ziel „"
                            + goal.getGoalName() + "“ eingezahlt.\n\n" + progress + reachedNote;
                    return new Notification(member.getId(), title, body);
                })
                .toList();
        notificationRepository.saveAll(notifications);
    }

    private static String name(User user) {
        if (user.getFirstName() != null && !user.getFirstName().isBlank()) return user.getFirstName().trim();
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName().trim();
        return "Ein Familienmitglied";
    }

    private static String euro(Long cents) {
        return String.format(Locale.GERMANY, "%.2f €", (cents != null ? cents : 0L) / 100.0);
    }
}
