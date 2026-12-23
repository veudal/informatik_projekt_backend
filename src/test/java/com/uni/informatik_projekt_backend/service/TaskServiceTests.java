package com.uni.informatik_projekt_backend.service;

import com.uni.informatik_projekt_backend.model.Task;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.notification.TaskNotifications;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskServiceTests {
    @Mock private TaskRepository taskRepository;
    @Mock private TaskTemplateRepository templateRepository;
    @Mock private UserRepository userRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private FamilyWalletRepository familyWalletRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TaskNotifications taskNotifications;

    @InjectMocks private TaskService service;

    private UUID familyId;
    private User child;
    private Task task;

    @BeforeEach
    void setUp() {
        familyId = UUID.randomUUID();
        child = new User();
        child.setId(UUID.randomUUID());
        child.setFamilyId(familyId);
        child.setRole("active");

        task = new Task();
        task.setId(UUID.randomUUID());
        task.setFamilyId(familyId);
        task.setCreatedBy(UUID.randomUUID());
        task.setTitle("Zimmer aufräumen");
        task.setRewardCents(200L);
        task.setDueDate(LocalDate.now().plusDays(2));
        task.setStatus(Task.OPEN);
        when(taskRepository.findByIdForUpdate(task.getId())).thenReturn(Optional.of(task));
    }

    @Test
    void childCanAcceptOpenTaskAndCreatorIsNotified() {
        service.accept(task.getId(), child);

        assertEquals(Task.ACCEPTED, task.getStatus());
        assertEquals(child.getId(), task.getAssignedTo());
        verify(taskNotifications).accepted(task, child);
    }

    @Test
    void taskThatIsAlreadyTakenCannotBeAccepted() {
        task.setAssignedTo(UUID.randomUUID());
        task.setStatus(Task.ACCEPTED);

        var e = assertThrows(ResponseStatusException.class, () -> service.accept(task.getId(), child));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(taskNotifications, never()).accepted(any(), any());
    }

    @Test
    void assigneeCanMarkDoneAndParentsAreNotified() {
        task.setAssignedTo(child.getId());
        task.setStatus(Task.ACCEPTED);

        service.markDone(task.getId(), child);

        assertEquals(Task.DONE, task.getStatus());
        verify(taskNotifications).markedDone(task, child);
    }

    @Test
    void onlyTheAssigneeCanMarkDone() {
        task.setAssignedTo(UUID.randomUUID());
        task.setStatus(Task.ACCEPTED);

        var e = assertThrows(ResponseStatusException.class, () -> service.markDone(task.getId(), child));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        verify(taskNotifications, never()).markedDone(any(), any());
    }

    @Test
    void expiredTaskCannotBeMarkedDone() {
        task.setAssignedTo(child.getId());
        task.setStatus(Task.ACCEPTED);
        task.setDueDate(LocalDate.now().minusDays(1));

        assertThrows(ResponseStatusException.class, () -> service.markDone(task.getId(), child));
        assertEquals(Task.ACCEPTED, task.getStatus());
    }

    @Test
    void otherFamiliesCannotTouchTheTask() {
        child.setFamilyId(UUID.randomUUID());

        var e = assertThrows(ResponseStatusException.class, () -> service.accept(task.getId(), child));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
    }
}
