package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.Goal;
import com.uni.informatik_projekt_backend.model.User;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

import static com.uni.informatik_projekt_backend.service.notification.NotificationService.*;

/** Texte der Benachrichtigungen zu Sparzielen. Empfänger ist immer die ganze Familie. */
@Service
public class GoalNotifications {

    /** Ab diesem Anteil (in Prozent) gilt ein Ziel als "fast geschafft". */
    static final int ALMOST_PERCENT = 90;

    private final NotificationService notifications;

    public GoalNotifications(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** Neues Ziel angelegt → Familie (ohne den Ersteller). */
    public void created(Goal goal, User creator) {
        String until = goal.getDeadline() != null ? " bis zum " + date(goal.getDeadline()) : "";
        String title = "Neues Sparziel: " + quoted(goal.getGoalName());
        String body = name(creator) + " hat das Sparziel " + quoted(goal.getGoalName()) + " angelegt: "
                + euro(goal.getTargetCents()) + until + ".";
        notifications.membersOf(goal.getFamilyId()).stream()
                .filter(m -> !m.getId().equals(creator.getId()))
                .forEach(m -> notifications.notifyUser(m.getId(), title, body));
    }

    /**
     * Einzahlung → Familie (auch der Einzahler).
     * "Fast geschafft" (90 %) und "Ziel erreicht" stecken in dieser einen Nachricht,
     * damit dieselbe Einzahlung keine zweite Benachrichtigung auslöst.
     */
    public void contribution(User contributor, Goal goal, long amountCents, long savedBeforeCents) {
        long target = goal.getTargetCents();
        long savedAfter = savedBeforeCents + amountCents;
        boolean reached = savedAfter >= target;
        boolean almost = !reached && !isAlmost(savedBeforeCents, target) && isAlmost(savedAfter, target);

        String name = quoted(goal.getGoalName());
        String title;
        String details;
        if (reached) {
            title = "Ziel erreicht: " + name + " 🎉";
            details = "Damit ist das Ziel erreicht! Insgesamt wurden " + euro(savedAfter) + " gespart. "
                    + "Das Geld kann jetzt auf das Familienkonto abgeholt werden.";
        } else if (almost) {
            title = "Fast geschafft: " + name;
            details = "Schon " + percent(savedAfter, target) + " % geschafft – es fehlen nur noch "
                    + euro(target - savedAfter) + ". Mit einer kleinen Einzahlung ist das Ziel erreicht! 💪";
        } else {
            title = "Einzahlung in " + name;
            details = "Aktueller Stand: " + euro(savedAfter) + " von " + euro(target) + ".";
        }

        for (User member : notifications.membersOf(goal.getFamilyId())) {
            boolean self = member.getId().equals(contributor.getId());
            String who = self ? "Du hast" : name(contributor) + " hat";
            notifications.notifyUser(member.getId(), title,
                    who + " " + euro(amountCents) + " in das Ziel " + name + " eingezahlt.\n\n" + details);
        }
    }

    /** Gesammeltes Geld wurde auf das Familienkonto gebucht → Familie. */
    public void collected(Goal goal, User user, long amountCents) {
        notifications.notifyUsers(memberIds(goal),
                "Sparziel abgeholt: " + quoted(goal.getGoalName()),
                name(user) + " hat die gesammelten " + euro(amountCents) + " des Ziels "
                        + quoted(goal.getGoalName()) + " auf das Familienkonto gebucht.");
    }

    /**
     * Ziel ist abgelaufen, ohne erreicht zu werden; Einzahlungen gehen zurück → Familie.
     * Wer eingezahlt hat, erfährt zusätzlich, wie viel er zurückbekommt.
     */
    public void refunded(Goal goal, long savedCents, Map<UUID, Long> refundPerUser) {
        String title = "Sparziel abgelaufen: " + quoted(goal.getGoalName());
        String intro = "Das Ziel " + quoted(goal.getGoalName()) + " wurde bis zum " + date(goal.getDeadline())
                + " nicht erreicht (" + euro(savedCents) + " von " + euro(goal.getTargetCents()) + ").\n\n";
        for (UUID memberId : memberIds(goal)) {
            Long refund = refundPerUser.get(memberId);
            String body = refund != null && refund > 0
                    ? intro + "Deine Einzahlungen von " + euro(refund) + " wurden auf dein Konto zurückgebucht."
                    : intro + "Alle Einzahlungen wurden zurückgezahlt.";
            notifications.notifyUser(memberId, title, body);
        }
    }

    /** Erinnerung am letzten Tag eines noch nicht erreichten Ziels → Familie. */
    public void dueToday(Goal goal, long savedCents) {
        notifications.notifyUsers(memberIds(goal),
                "Letzter Tag: " + quoted(goal.getGoalName()),
                "Heute ist der letzte Tag für das Sparziel " + quoted(goal.getGoalName()) + ". Es fehlen noch "
                        + euro(goal.getTargetCents() - savedCents) + " – sonst wird alles zurückgezahlt.");
    }

    /** Erinnerung wenige Stunden vor Ende eines noch nicht erreichten Ziels → Familie. */
    public void dueSoon(Goal goal, long savedCents) {
        notifications.notifyUsers(memberIds(goal),
                "Nur noch wenige Stunden: " + quoted(goal.getGoalName()),
                "Bis Mitternacht kann noch in " + quoted(goal.getGoalName()) + " eingezahlt werden. "
                        + "Es fehlen noch " + euro(goal.getTargetCents() - savedCents) + ". ⏰");
    }

    private java.util.List<UUID> memberIds(Goal goal) {
        return notifications.membersOf(goal.getFamilyId()).stream().map(User::getId).toList();
    }

    static boolean isAlmost(long saved, long target) {
        return saved * 100 >= target * ALMOST_PERCENT;
    }

    private static long percent(long saved, long target) {
        return saved * 100 / target;
    }
}
