package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.Task;
import com.uni.informatik_projekt_backend.model.User;
import org.springframework.stereotype.Service;

import static com.uni.informatik_projekt_backend.service.notification.NotificationService.*;

/** Texte der Benachrichtigungen zu Aufgaben. */
@Service
public class TaskNotifications {

    private final NotificationService notifications;

    public TaskNotifications(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** Ein Familienmitglied nimmt eine offene Aufgabe an → Ersteller der Aufgabe. */
    public void accepted(Task task, User child) {
        if (child.getId().equals(task.getCreatedBy())) return;
        notifications.notifyUser(task.getCreatedBy(),
                "Aufgabe angenommen: " + quoted(task.getTitle()),
                name(child) + " hat " + quoted(task.getTitle()) + " angenommen. Deadline: " + deadline(task) + ".");
    }

    /** Kind meldet die Aufgabe als erledigt → Eltern (ohne die meldende Person selbst). */
    public void markedDone(Task task, User child) {
        notifications.notifyUsers(notifications.parentIdsOf(task.getFamilyId()).stream()
                        .filter(id -> !id.equals(child.getId())).toList(),
                "Aufgabe erledigt: " + quoted(task.getTitle()),
                name(child) + " hat " + quoted(task.getTitle()) + " als erledigt gemeldet.\n\n"
                        + "Bitte prüfen und bestätigen ob die Aufgabe beendet wurde: " + euro(task.getRewardCents()) + ".");
    }

    /** Eltern geben eine erledigte Aufgabe zurück → Kind. */
    public void returned(Task task, User parent) {
        StringBuilder body = new StringBuilder()
                .append(name(parent)).append(" hat ").append(quoted(task.getTitle()))
                .append(" zurückgegeben. Bitte noch einmal erledigen.");
        if (task.getReturnComment() != null)
            body.append("\n\nKommentar: ").append(task.getReturnComment());
        body.append("\n\nDeadline: ").append(deadline(task)).append('.');
        notifications.notifyUser(task.getAssignedTo(),
                "Aufgabe zurückgegeben: " + quoted(task.getTitle()), body.toString());
    }

    /** Eltern bestätigen die Aufgabe, die Belohnung ist überwiesen → Kind. */
    public void approved(Task task, User parent) {
        notifications.notifyUser(task.getAssignedTo(),
                "Aufgabe bestätigt: " + quoted(task.getTitle()),
                name(parent) + " hat " + quoted(task.getTitle()) + " bestätigt. "
                        + euro(task.getRewardCents()) + " wurden auf dein Konto überwiesen.");
    }

    /** Eltern beenden eine abgelaufene Aufgabe ohne Belohnung → Kind. */
    public void ended(Task task, User parent) {
        notifications.notifyUser(task.getAssignedTo(),
                "Aufgabe beendet: " + quoted(task.getTitle()),
                "Die Deadline für " + quoted(task.getTitle()) + " ist abgelaufen. "
                        + name(parent) + " hat die Aufgabe ohne Belohnung beendet.");
    }

    /** Erinnerung am Tag der Deadline → Kind. */
    public void dueToday(Task task) {
        String until = task.getDueTime() != null ? "heute bis " + time(task.getDueTime()) + " Uhr" : "heute";
        notifications.notifyUser(task.getAssignedTo(),
                "Heute fällig: " + quoted(task.getTitle()),
                quoted(task.getTitle()) + " muss " + until + " erledigt sein. "
                        + "Belohnung: " + euro(task.getRewardCents()) + ".");
    }

    /** Erinnerung wenige Stunden vor der Deadline → Kind. */
    public void dueSoon(Task task) {
        String at = task.getDueTime() != null ? "um " + time(task.getDueTime()) + " Uhr" : "heute um Mitternacht";
        notifications.notifyUser(task.getAssignedTo(),
                "Nur noch wenige Stunden: " + quoted(task.getTitle()),
                quoted(task.getTitle()) + " ist " + at + " fällig. "
                        + "Jetzt noch erledigen und " + euro(task.getRewardCents()) + " verdienen!");
    }

    private static String deadline(Task task) {
        String text = date(task.getDueDate());
        return task.getDueTime() != null ? text + ", " + time(task.getDueTime()) + " Uhr" : text;
    }
}
