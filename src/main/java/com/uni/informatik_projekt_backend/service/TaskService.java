package com.uni.informatik_projekt_backend.service;

import com.uni.informatik_projekt_backend.model.*;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.notification.TaskNotifications;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Regeln für Aufgaben. Lesen dürfen alle Familienmitglieder, ändern nur Eltern (Rolle admin).
 * Ausnahme: Annehmen und "erledigt" melden dürfen auch Kinder.
 * Den Status bestimmt immer der Server, nie die App.
 * Änderungen an geladenen Aufgaben speichert {@code @Transactional} am Ende der Methode von selbst.
 */
@Service
public class TaskService {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final long MAX_REWARD_CENTS = 100_000_000L; // 1.000.000 €

    /** Eingaben der App; returnComment zählt nur beim Zurückgeben. */
    public record TaskRequest(String title, String description, UUID assignedTo, Long rewardCents,
                              LocalDate dueDate, LocalTime dueTime, String recurrence, String returnComment) {
    }

    public record TemplateRequest(String title, String description, Long rewardCents, String recurrence) {
    }

    private final TaskRepository taskRepository;
    private final TaskTemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final FamilyWalletRepository familyWalletRepository;
    private final TransactionRepository transactionRepository;
    private final TaskNotifications taskNotifications;

    public TaskService(TaskRepository taskRepository,
                       TaskTemplateRepository templateRepository,
                       UserRepository userRepository,
                       WalletRepository walletRepository,
                       FamilyWalletRepository familyWalletRepository,
                       TransactionRepository transactionRepository,
                       TaskNotifications taskNotifications) {
        this.taskRepository = taskRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.walletRepository = walletRepository;
        this.familyWalletRepository = familyWalletRepository;
        this.transactionRepository = transactionRepository;
        this.taskNotifications = taskNotifications;
    }

    // -------------------------------------------------------------------------
    // Aufgaben
    // -------------------------------------------------------------------------

    public List<Task> list(UUID familyId, User user) {
        requireMember(familyId, user);
        return taskRepository.findByFamilyIdAndDeletedAtIsNull(familyId);
    }

    @Transactional
    public Task create(TaskRequest req, User user) {
        requireParent(user);
        Task task = new Task();
        task.setFamilyId(user.getFamilyId());
        task.setCreatedBy(user.getId());
        apply(task, req);
        requireFutureDeadline(task);
        task.setStatus(statusFor(task));
        return taskRepository.save(task);
    }

    /** Ändert eine Aufgabe. Eine als erledigt gemeldete geht damit zurück an das Kind. */
    @Transactional
    public Task update(UUID id, TaskRequest req, User user) {
        Task task = loadForParent(id, user);
        requireNotApproved(task);
        boolean returned = Task.DONE.equals(task.getStatus());
        LocalDate oldDate = task.getDueDate();
        LocalTime oldTime = task.getDueTime();

        apply(task, req);
        boolean deadlineChanged = !Objects.equals(oldDate, task.getDueDate())
                || !Objects.equals(oldTime, task.getDueTime());
        // Eine alte Deadline darf beim reinen Bearbeiten stehen bleiben
        if (deadlineChanged || returned) requireFutureDeadline(task);
        if (deadlineChanged && task.isArchived()) {
            // Mit neuer Deadline ist eine beendete Aufgabe wieder aktiv
            task.setArchived(false);
            task.setCompletedAt(null);
        }
        if (returned) task.setReturnComment(trimToNull(req.returnComment()));
        task.setStatus(statusFor(task));
        if (returned) taskNotifications.returned(task, user);
        return task;
    }

    /** Ein Familienmitglied nimmt eine offene Aufgabe an und bearbeitet sie ab jetzt selbst. */
    @Transactional
    public Task accept(UUID id, User user) {
        Task task = loadForMember(id, user);
        if (!Task.OPEN.equals(task.getStatus()) || task.getAssignedTo() != null || task.isArchived())
            throw error(HttpStatus.CONFLICT, "Diese Aufgabe ist nicht mehr offen.");
        if (isPast(task)) throw error(HttpStatus.CONFLICT, "Die Deadline ist schon abgelaufen.");
        task.setAssignedTo(user.getId());
        task.setStatus(Task.ACCEPTED);
        taskNotifications.accepted(task, user);
        return task;
    }

    /** Die zugewiesene Person meldet die Aufgabe als erledigt; danach prüfen die Eltern. */
    @Transactional
    public Task markDone(UUID id, User user) {
        Task task = loadForMember(id, user);
        if (!user.getId().equals(task.getAssignedTo()))
            throw error(HttpStatus.FORBIDDEN, "Diese Aufgabe ist dir nicht zugewiesen.");
        if (!Task.ACCEPTED.equals(task.getStatus()) || task.isArchived())
            throw error(HttpStatus.CONFLICT, "Diese Aufgabe kann gerade nicht als erledigt gemeldet werden.");
        if (isPast(task)) throw error(HttpStatus.CONFLICT, "Die Deadline ist schon abgelaufen.");
        task.setStatus(Task.DONE);
        taskNotifications.markedDone(task, user);
        return task;
    }

    /** Bestätigt eine erledigte Aufgabe und überweist die Belohnung vom Familienkonto. */
    @Transactional
    public Task approve(UUID id, User user) {
        Task task = loadForParent(id, user);
        requireNotApproved(task);
        if (!Task.DONE.equals(task.getStatus()) || task.isArchived() || task.getAssignedTo() == null)
            throw error(HttpStatus.CONFLICT, "Die Aufgabe wurde noch nicht als erledigt gemeldet.");
        requireFamilyMember(task.getAssignedTo(), task.getFamilyId());

        task.setRewardTxId(payReward(task, user).getId());
        task.setStatus(Task.APPROVED);
        task.setApprovedBy(user.getId());
        task.setCompletedAt(Instant.now());

        if (task.getRecurrence() != null && task.getDueDate() != null) taskRepository.save(nextOccurrence(task));
        taskNotifications.approved(task, user);
        return task;
    }

    /** Beendet eine abgelaufene Aufgabe ohne Belohnung. */
    @Transactional
    public Task end(UUID id, User user) {
        Task task = loadForParent(id, user);
        requireNotApproved(task);
        if (!isPast(task)) throw error(HttpStatus.CONFLICT, "Die Aufgabe ist noch nicht abgelaufen.");
        task.setArchived(true);
        task.setCompletedAt(Instant.now());
        taskNotifications.ended(task, user);
        return task;
    }

    /** Macht {@link #end} rückgängig. */
    @Transactional
    public Task reopen(UUID id, User user) {
        Task task = loadForParent(id, user);
        requireNotApproved(task);
        task.setArchived(false);
        task.setCompletedAt(null);
        return task;
    }

    @Transactional
    public void delete(UUID id, User user) {
        loadForParent(id, user).setDeletedAt(Instant.now());
    }

    /** Macht {@link #delete} rückgängig. */
    @Transactional
    public Task restore(UUID id, User user) {
        Task task = load(id, user);
        task.setDeletedAt(null);
        return task;
    }

    private Transaction payReward(Task task, User user) {
        FamilyWallet familyWallet = familyWalletRepository.findByFamilyId(task.getFamilyId()).stream().findFirst()
                .flatMap(fw -> familyWalletRepository.findByIdForUpdate(fw.getId()))
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "Die Familie hat noch kein Familienkonto."));
        Long balance = familyWalletRepository.getComputedBalance(familyWallet.getId());
        long available = balance != null ? balance : 0L;
        if (task.getRewardCents() > available)
            throw error(HttpStatus.BAD_REQUEST, String.format(Locale.GERMANY,
                    "Nicht genügend Guthaben auf dem Familienkonto.\nVerfügbar: %.2f €",
                    Math.max(available, 0) / 100.0));

        Wallet wallet = walletRepository.findByUserIdForUpdate(task.getAssignedTo())
                .orElseGet(() -> walletRepository.saveAndFlush(
                        Wallet.newMemberWallet(task.getFamilyId(), task.getAssignedTo())));

        Transaction tx = new Transaction();
        tx.setWalletId(wallet.getId());
        tx.setFamilyWalletId(familyWallet.getId());
        tx.setFamilyId(task.getFamilyId());
        tx.setAmountCents(task.getRewardCents());
        // 'transfer' = Familienkonto -> Einzelkonto; nur diese Art zählt beim Saldo des Familienkontos mit
        tx.setKind("transfer");
        tx.setNote("Belohnung: " + task.getTitle());
        tx.setCreatedBy(user.getId());
        tx = transactionRepository.save(tx);

        familyWallet.setBalanceCents(available - task.getRewardCents());
        familyWalletRepository.save(familyWallet);
        return tx;
    }

    private static Task nextOccurrence(Task task) {
        Task next = new Task();
        next.setFamilyId(task.getFamilyId());
        next.setCreatedBy(task.getCreatedBy());
        next.setAssignedTo(task.getAssignedTo());
        next.setTitle(task.getTitle());
        next.setDescription(task.getDescription());
        next.setRewardCents(task.getRewardCents());
        next.setRecurrence(task.getRecurrence());
        next.setDueTime(task.getDueTime());
        next.setDueDate("weekly".equals(task.getRecurrence())
                ? task.getDueDate().plusWeeks(1)
                : task.getDueDate().plusMonths(1));
        next.setStatus(Task.ACCEPTED);
        return next;
    }

    // -------------------------------------------------------------------------
    // Vorlagen
    // -------------------------------------------------------------------------

    public List<TaskTemplate> listTemplates(UUID familyId, User user) {
        requireMember(familyId, user);
        return templateRepository.findByFamilyIdOrderByTitle(familyId);
    }

    @Transactional
    public TaskTemplate createTemplate(TemplateRequest req, User user) {
        requireParent(user);
        return templateRepository.save(new TaskTemplate(user.getFamilyId(), checkTitle(req.title()),
                trimToNull(req.description()), checkReward(req.rewardCents()), checkRecurrence(req.recurrence())));
    }

    @Transactional
    public void deleteTemplate(UUID id, User user) {
        requireParent(user);
        TaskTemplate template = templateRepository.findById(id)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Diese Vorlage existiert nicht mehr."));
        requireMember(template.getFamilyId(), user);
        templateRepository.delete(template);
    }

    // -------------------------------------------------------------------------
    // Prüfungen
    // -------------------------------------------------------------------------

    private void apply(Task task, TaskRequest req) {
        if (req.dueDate() == null) throw error(HttpStatus.BAD_REQUEST, "Bitte eine Deadline angeben.");
        // Nur bei Änderung prüfen: Die zugewiesene Person kann die Familie verlassen haben
        if (req.assignedTo() != null && !req.assignedTo().equals(task.getAssignedTo()))
            requireFamilyMember(req.assignedTo(), task.getFamilyId());
        task.setTitle(checkTitle(req.title()));
        task.setDescription(trimToNull(req.description()));
        task.setAssignedTo(req.assignedTo());
        task.setRewardCents(checkReward(req.rewardCents()));
        task.setDueDate(req.dueDate());
        task.setDueTime(req.dueTime());
        task.setRecurrence(checkRecurrence(req.recurrence()));
    }

    private static String statusFor(Task task) {
        return task.getAssignedTo() == null ? Task.OPEN : Task.ACCEPTED;
    }

    private Task loadForParent(UUID id, User user) {
        Task task = load(id, user);
        if (task.getDeletedAt() != null) throw notFound();
        return task;
    }

    /** Für Aktionen der Kinder: nur Familienzugehörigkeit nötig, keine Elternrolle. */
    private Task loadForMember(UUID id, User user) {
        Task task = taskRepository.findByIdForUpdate(id).orElseThrow(TaskService::notFound);
        requireMember(task.getFamilyId(), user);
        if (task.getDeletedAt() != null) throw notFound();
        return task;
    }

    private Task load(UUID id, User user) {
        requireParent(user);
        Task task = taskRepository.findByIdForUpdate(id).orElseThrow(TaskService::notFound);
        requireMember(task.getFamilyId(), user);
        return task;
    }

    private static void requireMember(UUID familyId, User user) {
        if (user.getFamilyId() == null || !user.getFamilyId().equals(familyId))
            throw error(HttpStatus.FORBIDDEN, "Das gehört nicht zu deiner Familie.");
    }

    private static void requireParent(User user) {
        if (user.getFamilyId() == null || !"admin".equals(user.getRole()))
            throw error(HttpStatus.FORBIDDEN, "Das dürfen nur Eltern.");
    }

    private void requireFamilyMember(UUID userId, UUID familyId) {
        boolean member = userRepository.findById(userId)
                .filter(u -> familyId.equals(u.getFamilyId())).isPresent();
        if (!member) throw error(HttpStatus.BAD_REQUEST, "Die zugewiesene Person gehört nicht zur Familie.");
    }

    private static void requireNotApproved(Task task) {
        if (Task.APPROVED.equals(task.getStatus()))
            throw error(HttpStatus.CONFLICT, "Die Aufgabe ist schon bestätigt und bezahlt.");
    }

    private static void requireFutureDeadline(Task task) {
        if (isPast(task)) throw error(HttpStatus.BAD_REQUEST, "Die Deadline liegt in der Vergangenheit.");
    }

    private static boolean isPast(Task task) {
        if (task.getDueDate() == null) return false;
        LocalDateTime now = LocalDateTime.now(ZONE);
        return task.getDueTime() == null
                ? now.toLocalDate().isAfter(task.getDueDate())
                : !task.getDueDate().atTime(task.getDueTime()).isAfter(now);
    }

    private static String checkTitle(String title) {
        String trimmed = trimToNull(title);
        if (trimmed == null) throw error(HttpStatus.BAD_REQUEST, "Bitte einen Titel angeben.");
        if (trimmed.length() > 200) throw error(HttpStatus.BAD_REQUEST, "Der Titel ist zu lang.");
        return trimmed;
    }

    private static Long checkReward(Long cents) {
        if (cents == null || cents <= 0 || cents > MAX_REWARD_CENTS)
            throw error(HttpStatus.BAD_REQUEST, "Die Belohnung ist ungültig.");
        return cents;
    }

    private static String checkRecurrence(String recurrence) {
        if (recurrence == null || "weekly".equals(recurrence) || "monthly".equals(recurrence)) return recurrence;
        throw error(HttpStatus.BAD_REQUEST, "Unbekannte Wiederholung.");
    }

    private static String trimToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static ResponseStatusException notFound() {
        return error(HttpStatus.NOT_FOUND, "Diese Aufgabe existiert nicht mehr.");
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
