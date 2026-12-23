package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.SentReminder;
import com.uni.informatik_projekt_backend.model.Task;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.GoalSettlementService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.uni.informatik_projekt_backend.service.notification.DeadlineReminderService.Reminder.*;
import static com.uni.informatik_projekt_backend.service.notification.DeadlineReminderService.reminderAt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeadlineReminderServiceTests {
    @Mock private TaskRepository taskRepository;
    @Mock private GoalRepository goalRepository;
    @Mock private GoalContributionRepository contributionRepository;
    @Mock private GoalSettlementService goalSettlementService;
    @Mock private SentReminderRepository sentReminderRepository;
    @Mock private TaskNotifications taskNotifications;
    @Mock private GoalNotifications goalNotifications;

    @InjectMocks private DeadlineReminderService service;

    private static final LocalDate DAY = LocalDate.of(2026, 12, 24);
    private static final LocalDateTime END_OF_DAY = DAY.plusDays(1).atStartOfDay();

    private static LocalDateTime at(int hour, int minute) {
        return DAY.atTime(hour, minute);
    }

    // --- Zeitpunkt der Erinnerung ---------------------------------------------

    @Test
    void noDayReminderAtNight() {
        assertEquals(NONE, reminderAt(at(0, 15), DAY, END_OF_DAY));
        assertEquals(NONE, reminderAt(at(6, 59), DAY, END_OF_DAY));
    }

    @Test
    void dayReminderInTheMorning() {
        assertEquals(DUE_TODAY, reminderAt(at(7, 0), DAY, END_OF_DAY));
    }

    @Test
    void soonReminderThreeHoursBefore() {
        assertEquals(DUE_SOON, reminderAt(at(21, 0), DAY, END_OF_DAY));
        assertEquals(DUE_SOON, reminderAt(at(15, 0), DAY, at(18, 0)));
    }

    @Test
    void noDayReminderShortlyBeforeTheSoonReminder() {
        // Deadline 11:00: um 7:00 sind es nur 4 h, "wenige Stunden" kommt um 8:00 -> nur das
        assertEquals(NONE, reminderAt(at(7, 0), DAY, at(11, 0)));
        assertEquals(DUE_SOON, reminderAt(at(8, 0), DAY, at(11, 0)));
    }

    @Test
    void noReminderAfterTheDeadline() {
        assertEquals(NONE, reminderAt(at(18, 0), DAY, at(18, 0)));
    }

    @Test
    void deadlineShortlyAfterMidnightIsSoonTheEveningBefore() {
        assertEquals(DUE_SOON, reminderAt(DAY.minusDays(1).atTime(22, 30), DAY, at(1, 0)));
    }

    // --- Jede Erinnerung nur einmal -------------------------------------------

    @Test
    void eachReminderIsSentOnlyOnce() {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setAssignedTo(UUID.randomUUID());
        task.setStatus(Task.ACCEPTED);
        task.setDueDate(DAY);
        task.setDueTime(LocalTime.of(18, 0));
        when(taskRepository.findByStatusAndArchivedFalseAndDeletedAtIsNullAndDueDateBetween(
                eq(Task.ACCEPTED), any(), any())).thenReturn(List.of(task));
        when(goalRepository.findByStatusAndDeadline(any(), any())).thenReturn(List.of());

        Set<String> sent = new HashSet<>();
        when(sentReminderRepository.existsById(anyString())).thenAnswer(i -> sent.contains(i.<String>getArgument(0)));
        when(sentReminderRepository.save(any())).thenAnswer(i -> {
            sent.add(i.<SentReminder>getArgument(0).getKey());
            return i.getArgument(0);
        });

        service.run(at(8, 0));
        service.run(at(8, 15));   // gleicher Tag, schon erinnert
        service.run(at(15, 30));
        service.run(at(16, 45));  // schon erinnert

        verify(taskNotifications, times(1)).dueToday(task);
        verify(taskNotifications, times(1)).dueSoon(task);
    }
}
