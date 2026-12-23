package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.Goal;
import com.uni.informatik_projekt_backend.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoalNotificationsTests {
    @Mock private NotificationService notifications;
    @InjectMocks private GoalNotifications goalNotifications;

    private Goal goal;
    private User contributor;
    private User other;

    @BeforeEach
    void setUp() {
        UUID familyId = UUID.randomUUID();
        goal = new Goal();
        goal.setId(UUID.randomUUID());
        goal.setFamilyId(familyId);
        goal.setGoalName("Urlaub");
        goal.setTargetCents(1_000L);
        contributor = user(familyId, "Max");
        other = user(familyId, "Lea");
        lenient().when(notifications.membersOf(familyId)).thenReturn(List.of(contributor, other));
    }

    private static User user(UUID familyId, String name) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setFamilyId(familyId);
        u.setFirstName(name);
        return u;
    }

    /** Titel der einen Nachricht, die jedes Familienmitglied bekommt. */
    private String titleSentTo(User member) {
        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        verify(notifications).notifyUser(eq(member.getId()), title.capture(), anyString());
        return title.getValue();
    }

    @Test
    void normalContributionSendsOneMessagePerMember() {
        goalNotifications.contribution(contributor, goal, 100L, 200L);

        verify(notifications, times(2)).notifyUser(any(), anyString(), anyString());
        assertEquals("Einzahlung in „Urlaub“", titleSentTo(other));
    }

    @Test
    void crossingNinetyPercentIsAnnouncedInTheSameMessage() {
        goalNotifications.contribution(contributor, goal, 150L, 800L); // 80 % -> 95 %

        verify(notifications, times(2)).notifyUser(any(), anyString(), anyString());
        assertEquals("Fast geschafft: „Urlaub“", titleSentTo(other));
    }

    @Test
    void ninetyPercentIsOnlyAnnouncedOnce() {
        goalNotifications.contribution(contributor, goal, 20L, 920L); // 92 % -> 94 %

        assertEquals("Einzahlung in „Urlaub“", titleSentTo(other));
    }

    @Test
    void reachingTheGoalWinsOverNinetyPercent() {
        goalNotifications.contribution(contributor, goal, 500L, 500L); // 50 % -> 100 %

        verify(notifications, times(2)).notifyUser(any(), anyString(), anyString());
        assertEquals("Ziel erreicht: „Urlaub“ 🎉", titleSentTo(other));
    }

    @Test
    void newGoalIsNotSentToItsCreator() {
        goalNotifications.created(goal, contributor);

        verify(notifications).notifyUser(eq(other.getId()), anyString(), anyString());
        verify(notifications, never()).notifyUser(eq(contributor.getId()), anyString(), anyString());
    }
}
