package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.Goal;
import com.uni.informatik_projekt_backend.model.SentReminder;
import com.uni.informatik_projekt_backend.model.Task;
import com.uni.informatik_projekt_backend.repository.GoalContributionRepository;
import com.uni.informatik_projekt_backend.repository.GoalRepository;
import com.uni.informatik_projekt_backend.repository.SentReminderRepository;
import com.uni.informatik_projekt_backend.repository.TaskRepository;
import com.uni.informatik_projekt_backend.service.GoalSettlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.concurrent.TimeUnit;

/**
 * Erinnert an Deadlines von laufenden Aufgaben (an das Kind) und noch nicht erreichten Sparzielen (an die Familie):
 * <ul>
 *   <li><b>Heute fällig</b>: am Tag der Deadline, frühestens ab {@link #DAY_REMINDER_FROM} Uhr.</li>
 *   <li><b>Nur noch wenige Stunden</b>: {@link #SOON} vor der Deadline.</li>
 * </ul>
 * Damit sich beide nicht überschneiden, entfällt "heute fällig", wenn "wenige Stunden" ohnehin
 * innerhalb von {@link #MIN_GAP} folgen würde. Jede Erinnerung kommt nur einmal je Deadline
 * (Tabelle sent_reminders); wird die Deadline geändert, wird neu erinnert.
 * <p>
 * Läuft der Server gerade nicht (z. B. Render im Ruhezustand), wird beim nächsten Lauf nachgeholt,
 * solange die Deadline noch nicht vorbei ist.
 */
@Service
public class DeadlineReminderService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeadlineReminderService.class);
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    static final Duration SOON = Duration.ofHours(3);
    static final Duration MIN_GAP = Duration.ofHours(2);
    static final LocalTime DAY_REMINDER_FROM = LocalTime.of(7, 0);
    private static final Duration KEEP_SENT = Duration.ofDays(60);

    enum Reminder { NONE, DUE_TODAY, DUE_SOON }

    private final TaskRepository taskRepository;
    private final GoalRepository goalRepository;
    private final GoalContributionRepository contributionRepository;
    private final GoalSettlementService goalSettlementService;
    private final SentReminderRepository sentReminderRepository;
    private final TaskNotifications taskNotifications;
    private final GoalNotifications goalNotifications;

    public DeadlineReminderService(TaskRepository taskRepository,
                                   GoalRepository goalRepository,
                                   GoalContributionRepository contributionRepository,
                                   GoalSettlementService goalSettlementService,
                                   SentReminderRepository sentReminderRepository,
                                   TaskNotifications taskNotifications,
                                   GoalNotifications goalNotifications) {
        this.taskRepository = taskRepository;
        this.goalRepository = goalRepository;
        this.contributionRepository = contributionRepository;
        this.goalSettlementService = goalSettlementService;
        this.sentReminderRepository = sentReminderRepository;
        this.taskNotifications = taskNotifications;
        this.goalNotifications = goalNotifications;
    }

    @Scheduled(fixedRate = 15, initialDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void sendDueReminders() {
        try {
            run(LocalDateTime.now(ZONE));
            sentReminderRepository.deleteOlderThan(Instant.now().minus(KEEP_SENT));
        } catch (RuntimeException e) {
            LOGGER.warn("Deadline-Erinnerungen fehlgeschlagen", e);
        }
    }

    /** Verschickt alle Erinnerungen, die zum Zeitpunkt {@code now} fällig sind. */
    void run(LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        // Bis morgen laden: Eine Deadline kurz nach Mitternacht ist schon heute Abend "bald"
        for (Task task : taskRepository.findByStatusAndArchivedFalseAndDeletedAtIsNullAndDueDateBetween(
                Task.ACCEPTED, today, today.plusDays(1))) {
            if (task.getAssignedTo() == null) continue;
            remindTask(task, now);
        }
        for (Goal goal : goalRepository.findByStatusAndDeadline(GoalSettlementService.STATUS_ACTIVE, today)) {
            remindGoal(goal, now);
        }
    }

    private void remindTask(Task task, LocalDateTime now) {
        LocalDateTime deadline = task.getDueTime() != null
                ? task.getDueDate().atTime(task.getDueTime())
                : task.getDueDate().plusDays(1).atStartOfDay(); // ohne Uhrzeit: bis Ende des Tages
        switch (reminderAt(now, task.getDueDate(), deadline)) {
            case DUE_TODAY -> once("task-day:" + task.getId() + ":" + task.getDueDate(),
                    () -> taskNotifications.dueToday(task));
            case DUE_SOON -> once("task-soon:" + task.getId() + ":" + deadline,
                    () -> taskNotifications.dueSoon(task));
            case NONE -> { }
        }
    }

    private void remindGoal(Goal goal, LocalDateTime now) {
        Reminder reminder = reminderAt(now, goal.getDeadline(), goal.getDeadline().plusDays(1).atStartOfDay());
        if (reminder == Reminder.NONE) return;
        Long sum = contributionRepository.sumAmountByGoalId(goal.getId());
        long saved = sum != null ? sum : 0L;
        // Erreichte oder abgeholte Ziele brauchen keine Erinnerung
        if (saved >= goal.getTargetCents() || goalSettlementService.isCollected(goal.getId())) return;

        if (reminder == Reminder.DUE_TODAY)
            once("goal-day:" + goal.getId() + ":" + goal.getDeadline(), () -> goalNotifications.dueToday(goal, saved));
        else
            once("goal-soon:" + goal.getId() + ":" + goal.getDeadline(), () -> goalNotifications.dueSoon(goal, saved));
    }

    /** Welche Erinnerung ist zum Zeitpunkt {@code now} dran? */
    static Reminder reminderAt(LocalDateTime now, LocalDate dueDate, LocalDateTime deadline) {
        if (!now.isBefore(deadline)) return Reminder.NONE;
        Duration left = Duration.between(now, deadline);
        if (left.compareTo(SOON) <= 0) return Reminder.DUE_SOON;
        boolean dueToday = now.toLocalDate().equals(dueDate) && !now.toLocalTime().isBefore(DAY_REMINDER_FROM);
        // "Heute fällig" nicht kurz vor "wenige Stunden" schicken
        if (dueToday && left.compareTo(SOON.plus(MIN_GAP)) >= 0) return Reminder.DUE_TODAY;
        return Reminder.NONE;
    }

    private void once(String key, Runnable send) {
        if (sentReminderRepository.existsById(key)) return;
        try {
            send.run();
            sentReminderRepository.save(new SentReminder(key));
        } catch (RuntimeException e) {
            LOGGER.warn("Erinnerung {} fehlgeschlagen", key, e);
        }
    }
}
