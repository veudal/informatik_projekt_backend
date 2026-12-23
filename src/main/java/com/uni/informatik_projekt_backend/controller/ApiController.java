package com.uni.informatik_projekt_backend.controller;

import com.uni.informatik_projekt_backend.model.*;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.GoalSettlementService;
import com.uni.informatik_projekt_backend.service.notification.GoalNotifications;
import com.uni.informatik_projekt_backend.service.notification.TransferNotifications;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api")
public class ApiController {

    @Autowired
    private GoalProgressRepository goalProgressRepository;
    @Autowired
    private FamilyRepository familyRepository;
    @Autowired
    private WalletRepository walletRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private GoalRepository goalRepository;
    @Autowired
    private GoalContributionRepository goalContributionRepository;
    @Autowired
    private RecurringTransferRepository recurringTransferRepository;
    @Autowired
    private PayoutRequestRepository payoutRequestRepository;
    @Autowired
    private FamilyWalletRepository familyWalletRepository;
    @Autowired
    private ExternalTransferRepository externalTransferRepository;
    @Autowired
    private InvitationRepository invitationRepository;
    @Autowired
    private GoalSettlementService goalSettlementService;
    @Autowired
    private GoalNotifications goalNotifications;
    @Autowired
    private TransferNotifications transferNotifications;

    public record CreateFamilyRequest(String name, String description) {
    }

    /**
     * direction: "deposit" (Bank -> Familienkonto) oder "withdrawal" (Familienkonto -> Bank).
     */
    public record ExternalTransferRequest(String direction, Long amountCents, String bankName, String note) {
    }

    public record MemberTransferRequest(UUID fromWalletId, UUID toWalletId, Long amountCents, String note) {
    }

    @GetMapping("/health")
    public String health() {
        return "OK";
    }

    @GetMapping("/family")
    public Family getMyFamily() {
        var id = getCurrentUser().getFamilyId();
        if (id == null) {
            return null;
        }
        return familyRepository.findById(id).orElse(null);
    }

    @GetMapping("/families/count")
    public long getFamilyCount() {
        return familyRepository.count();
    }

    private User getCurrentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));
    }

    private void verifyUserBelongsToFamily(UUID familyId) {
        User currentUser = getCurrentUser();
        if (currentUser.getFamilyId() == null || !currentUser.getFamilyId().equals(familyId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Access denied: You don't belong to this family");
        }
    }

    private static final long MAX_AMOUNT_CENTS = 100_000_000_000L; // 1.000.000.000 €

    private void checkAmount(Long amount) {
        if (amount == null || amount <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Der Betrag muss größer als 0 sein.");
        if (amount > MAX_AMOUNT_CENTS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Der Betrag ist zu hoch.");
    }

    @Transactional
    @PostMapping("/families")
    public Family createFamily(@RequestBody CreateFamilyRequest req) {
        User currentUser = getCurrentUser();
        if (currentUser.getFamilyId() != null) {
            throw new RuntimeException("User already belongs to a family");
        }
        Family f = new Family();
        f.setName(req.name());
        f.setDescription(req.description());
        Family savedFamily = familyRepository.save(f);
        currentUser.setFamilyId(savedFamily.getId());
        currentUser.setRole("admin"); // Creator of a family is always an admin
        userRepository.save(currentUser);

        // Familienkonto direkt mit anlegen
        FamilyWallet familyWallet = new FamilyWallet();
        familyWallet.setFamilyId(savedFamily.getId());
        familyWallet.setKind("family");
        familyWallet.setName("Familienkonto " + savedFamily.getName());
        familyWallet.setCurrency("EUR");
        familyWallet.setBalanceCents(0L);
        familyWallet.setCreatedAt(Instant.now());
        familyWalletRepository.save(familyWallet);

        // Einzelkonto für den Ersteller anlegen
        walletRepository.save(Wallet.newMemberWallet(savedFamily.getId(), currentUser.getId()));

        return savedFamily;
    }

    @Transactional
    @PostMapping("/families/leave")
    public ResponseEntity<Void> leaveFamily() {
        User user = getCurrentUser();
        UUID familyId = user.getFamilyId();
        if (familyId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You don't belong to a family");
        }

        List<User> members = userRepository.findByFamilyId(familyId);
        boolean isAdmin = "admin".equals(user.getRole());
        boolean otherAdminExists = members.stream()
                .anyMatch(m -> !m.getId().equals(user.getId()) && "admin".equals(m.getRole()));

        // The last admin can't leave while other members remain
        if (isAdmin && !otherAdminExists && members.size() > 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Transfer admin rights to another member before leaving");
        }

        user.setFamilyId(null);
        userRepository.save(user);
        return ResponseEntity.noContent().build();
    }

    public record MeResponse(
            UUID id, String email, String firstName, String lastName,
            String displayName, LocalDate birthDate, String role, UUID familyId) {
    }

    @GetMapping("/users/me")
    public MeResponse me() {
        User u = getCurrentUser();
        return new MeResponse(u.getId(), u.getEmail(), u.getFirstName(), u.getLastName(),
                u.getDisplayName(), u.getBirthDate(), u.getRole(), u.getFamilyId());
    }

    @GetMapping("/users/family/{familyId}")
    public List<User> getUsersByFamily(@PathVariable UUID familyId) {
        verifyUserBelongsToFamily(familyId);
        return userRepository.findByFamilyId(familyId);
    }

    @GetMapping("/wallets/family/{familyId}")
    public List<Wallet> getWalletsByFamily(@PathVariable UUID familyId) {
        verifyUserBelongsToFamily(familyId);
        return walletRepository.findByFamilyId(familyId);
    }

    @PostMapping("/wallets")
    public ResponseEntity<Wallet> createWallet(@RequestBody Wallet wallet) {
        verifyUserBelongsToFamily(wallet.getFamilyId());
        wallet.setId(null);
        wallet.setCurrency(wallet.getCurrency() != null ? wallet.getCurrency() : "EUR");
        wallet.setName(wallet.getName() != null ? wallet.getName() : "Spending");
        wallet.setKind(wallet.getKind() != null ? wallet.getKind() : "member");
        return ResponseEntity.ok(walletRepository.save(wallet));
    }

    @GetMapping("/wallets/balance/{walletId}")
    public ResponseEntity<Long> getBalance(@PathVariable UUID walletId) {
        var wallet = walletRepository.findById(walletId)
                .orElseThrow(() -> new RuntimeException("Wallet not found"));
        verifyUserBelongsToFamily(wallet.getFamilyId());
        return ResponseEntity.ok(walletRepository.getBalanceByWalletId(walletId));
    }

    @GetMapping("/transactions/wallet/{walletId}")
    public List<Transaction> getTransactionsByWallet(@PathVariable UUID walletId) {
        var wallet = walletRepository.findById(walletId)
                .orElseThrow(() -> new RuntimeException("Wallet not found"));
        verifyUserBelongsToFamily(wallet.getFamilyId());
        return transactionRepository.findByWalletId(walletId);
    }

    @GetMapping("/transactions/family-wallet/{familyWalletId}")
    public List<Transaction> getTransactionsByFamilyWallet(@PathVariable UUID familyWalletId) {
        var familyWallet = familyWalletRepository.findById(familyWalletId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Family wallet not found"));
        verifyUserBelongsToFamily(familyWallet.getFamilyId());

        // NEU: Nur Transaktionen vom Typ 'transfer' (Ein- und Auszahlungen) zurückgeben
        return transactionRepository.findByFamilyWalletId(familyWalletId).stream()
                .filter(t -> "transfer".equals(t.getKind()))
                .toList();
    }

    /** Echter Kontostand des Familienkontos aus den Buchungen (nicht aus der evtl. veralteten Spalte). */
    private long familyWalletBalance(UUID familyWalletId) {
        Long balance = familyWalletRepository.getComputedBalance(familyWalletId);
        return balance != null ? balance : 0L;
    }

    private static ResponseStatusException insufficientFunds(long available) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                String.format(java.util.Locale.GERMANY,
                        "Nicht genügend Guthaben.\nVerfügbar: %.2f €", Math.max(available, 0) / 100.0));
    }

    @Transactional
    @PostMapping("/transactions")
    public ResponseEntity<Transaction> createTransaction(@RequestBody Transaction tx) {
        if (tx.getWalletId() == null || tx.getFamilyWalletId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Both walletId and familyWalletId are required");
        }
        var wallet = walletRepository.findById(tx.getWalletId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet not found"));
        // Gesperrt laden, damit zwei parallele Abbuchungen das Konto nicht ins Minus bringen
        var familyWallet = familyWalletRepository.findByIdForUpdate(tx.getFamilyWalletId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Family wallet not found"));
        if (!wallet.getFamilyId().equals(familyWallet.getFamilyId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Personal and family wallets must belong to the same family");
        }
        verifyUserBelongsToFamily(familyWallet.getFamilyId());

        // Nur Überweisungen Familienkonto -> Einzelkonto erlaubt (Betrag = Gutschrift beim Einzelkonto).
        // Einzelkonten können nicht mehr auf das Familienkonto überweisen.
        checkAmount(tx.getAmountCents());
        long available = familyWalletBalance(familyWallet.getId());
        if (tx.getAmountCents() > available) {
            throw insufficientFunds(available);
        }

        User currentUser = getCurrentUser();
        tx.setCreatedBy(currentUser.getId());

        tx.setWalletId(wallet.getId());
        tx.setFamilyWalletId(familyWallet.getId());
        tx.setFamilyId(familyWallet.getFamilyId());
        tx.setId(null);
        tx.setKind("transfer");

        Transaction savedTx = transactionRepository.save(tx);

        // Kontostand des Familienkontos reduzieren (Gutschrift beim Einzelkonto = Abfluss beim Familienkonto)
        familyWallet.setBalanceCents(available - savedTx.getAmountCents());
        familyWalletRepository.save(familyWallet);

        transferNotifications.familyTransferReceived(currentUser, wallet.getOwnerId(),
                savedTx.getAmountCents(), savedTx.getNote());
        return ResponseEntity.ok(savedTx);
    }

    @Transactional
    @PostMapping("/transactions/member-transfer")
    public ResponseEntity<List<Transaction>> createMemberTransfer(@RequestBody MemberTransferRequest req) {
        if (req.fromWalletId() == null || req.toWalletId() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender und Empfänger sind erforderlich.");
        if (req.fromWalletId().equals(req.toWalletId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender und Empfänger müssen verschieden sein.");
        checkAmount(req.amountCents());

        // Gesperrt laden, damit zwei parallele Überweisungen das Konto nicht ins Minus bringen
        var from = walletRepository.findByIdForUpdate(req.fromWalletId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Absender-Konto nicht gefunden."));
        var to = walletRepository.findById(req.toWalletId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Empfänger-Konto nicht gefunden."));
        if (!from.getFamilyId().equals(to.getFamilyId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Beide Konten müssen zur selben Familie gehören.");
        verifyUserBelongsToFamily(from.getFamilyId());

        User user = getCurrentUser();
        if (!user.getId().equals(from.getOwnerId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Du kannst nur von deinem eigenen Konto überweisen.");

        long balance = walletRepository.getBalanceByWalletId(from.getId());
        if (balance < req.amountCents())
            throw insufficientFunds(balance);

        var familyWallet = familyWalletRepository.findByFamilyId(from.getFamilyId()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Die Familie hat noch kein Familienkonto."));

        String note = req.note() != null && !req.note().isBlank() ? req.note() : "Überweisung";

        Transaction debit = new Transaction();
        debit.setWalletId(from.getId());
        debit.setFamilyWalletId(familyWallet.getId());
        debit.setFamilyId(from.getFamilyId());
        debit.setAmountCents(-req.amountCents());
        debit.setKind("member_transfer");
        debit.setNote(note);
        debit.setCreatedBy(user.getId());

        Transaction credit = new Transaction();
        credit.setWalletId(to.getId());
        credit.setFamilyWalletId(familyWallet.getId());
        credit.setFamilyId(to.getFamilyId());
        credit.setAmountCents(req.amountCents());
        credit.setKind("member_transfer");
        credit.setNote(note);
        credit.setCreatedBy(user.getId());

        List<Transaction> saved = transactionRepository.saveAll(List.of(debit, credit));
        transferNotifications.memberTransferReceived(user, to.getOwnerId(), req.amountCents(), note);
        return ResponseEntity.ok(saved);
    }

    // Simulierte Ein-/Auszahlungen zwischen Familienkonto und externer Bank
    @GetMapping("/external-transfers/family-wallet/{familyWalletId}")
    public List<ExternalTransfer> getExternalTransfers(@PathVariable UUID familyWalletId) {
        var familyWallet = familyWalletRepository.findById(familyWalletId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Family wallet not found"));
        verifyUserBelongsToFamily(familyWallet.getFamilyId());
        return externalTransferRepository.findByFamilyWalletId(familyWalletId);
    }

    @Transactional
    @PostMapping("/family-wallets/{familyWalletId}/external-transfer")
    public ResponseEntity<ExternalTransfer> createExternalTransfer(@PathVariable UUID familyWalletId,
                                                                   @RequestBody ExternalTransferRequest req) {
        var familyWallet = familyWalletRepository.findByIdForUpdate(familyWalletId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Family wallet not found"));
        verifyUserBelongsToFamily(familyWallet.getFamilyId());

        checkAmount(req.amountCents());
        if (req.bankName() == null || req.bankName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bankName is required");
        }
        boolean deposit;
        if ("deposit".equalsIgnoreCase(req.direction())) {
            deposit = true;
        } else if ("withdrawal".equalsIgnoreCase(req.direction())) {
            deposit = false;
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "direction must be 'deposit' or 'withdrawal'");
        }

        long currentBalance = familyWalletBalance(familyWallet.getId());
        if (!deposit && req.amountCents() > currentBalance) {
            throw insufficientFunds(currentBalance);
        }

        ExternalTransfer transfer = new ExternalTransfer();
        transfer.setFamilyWalletId(familyWallet.getId());
        transfer.setFamilyId(familyWallet.getFamilyId());
        transfer.setAmountCents(deposit ? req.amountCents() : -req.amountCents());
        transfer.setBankName(req.bankName().trim());
        transfer.setNote(req.note());
        transfer.setCreatedBy(getCurrentUser().getId());
        ExternalTransfer saved = externalTransferRepository.save(transfer);

        familyWallet.setBalanceCents(currentBalance + saved.getAmountCents());
        familyWalletRepository.save(familyWallet);

        return ResponseEntity.ok(saved);
    }

    @GetMapping("/goals/family/{familyId}")
    public List<GoalProgress> getGoalsByFamily(@PathVariable UUID familyId) {
        verifyUserBelongsToFamily(familyId);
        // Abgelaufene Ziele vorher zurückzahlen, damit die Anzeige aktuell ist
        goalSettlementService.refundExpiredGoals(familyId);

        // payoutStatus: open / collected (Geld abgeholt) / refunded (zurückgezahlt)
        Set<UUID> collected = goalSettlementService.collectedGoalIds(familyId);
        Map<UUID, String> payoutById = new HashMap<>();
        goalRepository.findByFamilyId(familyId).forEach(g ->
                payoutById.put(g.getId(), GoalSettlementService.payoutStatus(g, collected)));
        List<GoalProgress> goals = goalProgressRepository.findByFamilyId(familyId);
        goals.forEach(g -> g.setPayoutStatus(
                payoutById.getOrDefault(g.getGoalId(), GoalSettlementService.PAYOUT_OPEN)));
        return goals;
    }

    /** Gesammeltes Geld eines erreichten Ziels auf das Familienkonto buchen. */
    @PostMapping("/goals/{goalId}/collect")
    public ResponseEntity<ExternalTransfer> collectGoal(@PathVariable UUID goalId) {
        return ResponseEntity.ok(goalSettlementService.collect(goalId, getCurrentUser()));
    }

    @PostMapping("/goals")
    public ResponseEntity<Goal> createGoal(@RequestBody Goal goal) {
        verifyUserBelongsToFamily(goal.getFamilyId());
        if (goal.getGoalName() == null || goal.getGoalName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "goalName is required");
        }
        checkAmount(goal.getTargetCents());
        // Teilnehmer müssen Mitglieder derselben Familie sein
        var familyMemberIds = userRepository.findByFamilyId(goal.getFamilyId()).stream()
                .map(User::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (!familyMemberIds.containsAll(goal.getParticipantIds())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "All participants must belong to the family");
        }
        User creator = getCurrentUser();
        goal.setId(null);
        goal.setGoalName(goal.getGoalName().trim());
        goal.setOwnerId(creator.getId());
        // Neue Ziele sind immer offen; abgeschlossen werden sie nur über Abholen/Rückzahlung
        goal.setStatus(GoalSettlementService.STATUS_ACTIVE);
        Goal saved = goalRepository.save(goal);
        goalNotifications.created(saved, creator);
        return ResponseEntity.ok(saved);
    }

    // Goal contributions endpoints
    @GetMapping("/goal-contributions/goal/{goalId}")
    public List<GoalContribution> getContributionsByGoal(@PathVariable UUID goalId) {
        return goalContributionRepository.findByGoalId(goalId);
    }

    @Transactional
    @PostMapping("/goal-contributions")
    public ResponseEntity<GoalContribution> createContribution(@RequestBody GoalContribution contribution) {
        User user = getCurrentUser();
        Long amount = contribution.getAmountCents();
        checkAmount(amount);

        if (contribution.getGoalId() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kein Ziel angegeben.");

        // Gesperrt laden, damit parallele Einzahlungen das Ziel nicht überschreiten
        Goal goal = goalRepository.findByIdForUpdate(contribution.getGoalId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dieses Ziel existiert nicht mehr."));

        if (!goal.getFamilyId().equals(user.getFamilyId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Dieses Ziel gehört nicht zu deiner Familie.");

        // Zurückgezahlte oder abgeholte Ziele sind abgeschlossen
        // (erreichte Ziele fängt die Prüfung auf den Restbetrag weiter unten ab)
        if (GoalSettlementService.STATUS_REFUNDED.equals(goal.getStatus())
                || goalSettlementService.isCollected(goal.getId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dieses Ziel ist bereits abgeschlossen.");

        // Abgelaufene Ziele nehmen keine Einzahlungen mehr an (Enddatum selbst zählt noch)
        if (GoalSettlementService.isPastDeadline(goal))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Der Einzahlungszeitraum für dieses Ziel ist abgelaufen.");

        // Nicht mehr einzahlen, als bis zum Zielbetrag noch fehlt
        Long savedSum = goalContributionRepository.sumAmountByGoalId(goal.getId());
        long remaining = Math.max(0L, goal.getTargetCents() - (savedSum != null ? savedSum : 0L));
        if (remaining == 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dieses Ziel ist bereits erreicht.");
        if (amount > remaining)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    String.format(java.util.Locale.GERMANY,
                            "Der Betrag übersteigt das Ziel.\nEs fehlen nur noch %.2f €.", remaining / 100.0));

        Wallet wallet = walletRepository.findByUserIdForUpdate(user.getId())
                .orElseGet(() -> walletRepository.saveAndFlush(
                        Wallet.newMemberWallet(user.getFamilyId(), user.getId())));

        long balance = walletRepository.getBalanceByWalletId(wallet.getId());
        if (balance < amount)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    String.format(java.util.Locale.GERMANY,
                            "Nicht genügend Guthaben.\nVerfügbar: %.2f €", balance / 100.0));

        var familyWallet = familyWalletRepository.findByFamilyId(goal.getFamilyId()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Die Familie hat noch kein Familienkonto."));

        Transaction tx = new Transaction();
        tx.setWalletId(wallet.getId());
        tx.setFamilyWalletId(familyWallet.getId());
        tx.setFamilyId(goal.getFamilyId());
        tx.setAmountCents(-amount);
        tx.setKind("goal_contribution");
        tx.setNote("Einzahlung in Ziel: " + goal.getGoalName());
        tx.setCreatedBy(user.getId());
        tx = transactionRepository.save(tx);

        contribution.setId(null);
        contribution.setUserId(user.getId());
        contribution.setTransactionId(tx.getId());
        GoalContribution saved = goalContributionRepository.save(contribution);

        // Alle Familienmitglieder (auch der Einzahler) über die Einzahlung informieren
        goalNotifications.contribution(user, goal, amount, savedSum != null ? savedSum : 0L);

        return ResponseEntity.ok(saved);
    }

    // Recurring transfers endpoints
    @GetMapping("/recurring-transfers/family/{familyId}")
    public List<RecurringTransfer> getRecurringTransfersByFamily(@PathVariable UUID familyId) {
        verifyUserBelongsToFamily(familyId);
        return recurringTransferRepository.findByFamilyId(familyId);
    }

    @PostMapping("/recurring-transfers")
    public ResponseEntity<RecurringTransfer> createRecurringTransfer(@RequestBody RecurringTransfer transfer) {
        verifyUserBelongsToFamily(transfer.getFamilyId());
        transfer.setId(null);
        transfer.setActive(transfer.getActive() != null ? transfer.getActive() : true);
        return ResponseEntity.ok(recurringTransferRepository.save(transfer));
    }

    // Payout requests endpoints
    @GetMapping("/payout-requests/family-wallet/{familyWalletId}")
    public List<PayoutRequest> getPayoutRequestsByFamilyWallet(@PathVariable UUID familyWalletId) {
        return payoutRequestRepository.findByFamilyWalletId(familyWalletId);
    }

    @PostMapping("/payout-requests")
    public ResponseEntity<PayoutRequest> createPayoutRequest(@RequestBody PayoutRequest request) {
        request.setId(null);
        request.setStatus(request.getStatus() != null ? request.getStatus() : "requested");
        PayoutRequest saved = payoutRequestRepository.save(request);
        if ("requested".equals(saved.getStatus()) && saved.getFamilyWalletId() != null) {
            familyWalletRepository.findById(saved.getFamilyWalletId()).ifPresent(fw ->
                    transferNotifications.payoutRequested(saved, fw.getFamilyId()));
        }
        return ResponseEntity.ok(saved);
    }

    // Family wallets endpoints
    @GetMapping("/family-wallets/family/{familyId}")
    @Transactional
    public List<FamilyWallet> getFamilyWalletsByFamily(@PathVariable UUID familyId) {
        verifyUserBelongsToFamily(familyId);
        List<FamilyWallet> wallets = familyWalletRepository.findByFamilyId(familyId);
        // Gespeicherte Spalte mit dem echten Saldo aus den Buchungen abgleichen,
        // damit Home-Anzeige und Kontodetails immer denselben Stand zeigen.
        for (FamilyWallet wallet : wallets) {
            long actual = familyWalletBalance(wallet.getId());
            if (wallet.getBalanceCents() == null || wallet.getBalanceCents() != actual) {
                wallet.setBalanceCents(actual);
                familyWalletRepository.save(wallet);
            }
        }
        return wallets;
    }

    @PostMapping("/family-wallets")
    public ResponseEntity<FamilyWallet> createFamilyWallet(@RequestBody FamilyWallet familyWallet) {
        verifyUserBelongsToFamily(familyWallet.getFamilyId());
        familyWallet.setId(null);
        // Saldo ergibt sich nur aus Buchungen – kein frei wählbarer Startbetrag
        familyWallet.setBalanceCents(0L);
        return ResponseEntity.ok(familyWalletRepository.save(familyWallet));
    }
}