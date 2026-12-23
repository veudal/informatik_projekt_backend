package com.uni.informatik_projekt_backend.service;

import com.uni.informatik_projekt_backend.model.*;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.notification.GoalNotifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Abschluss von Sparzielen:
 * <ul>
 *   <li>Erreichtes Ziel: gesammeltes Geld auf das Familienkonto abholen. Erkennbar an einer
 *       Buchung in external_transfers mit Absender {@link #PAYOUT_SOURCE} und Notiz "&lt;Ziel-ID&gt;|&lt;Name&gt;".</li>
 *   <li>Abgelaufenes, nicht erreichtes Ziel: Einzahlungen an die Einzahler zurück (Status {@code cancelled}).</li>
 * </ul>
 * Achtung: Den Status {@code reached} setzt die Datenbank selbst, sobald der Zielbetrag erreicht ist –
 * er bedeutet "erreicht", NICHT "abgeholt".
 */
@Service
public class GoalSettlementService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoalSettlementService.class);

    public static final String STATUS_ACTIVE = "active";
    /** Ziel abgelaufen, Einzahlungen wurden zurückgezahlt. */
    public static final String STATUS_REFUNDED = "cancelled";

    /** Abschluss-Status für die App (Feld payoutStatus). */
    public static final String PAYOUT_OPEN = "open";
    public static final String PAYOUT_COLLECTED = "collected";
    public static final String PAYOUT_REFUNDED = "refunded";

    /** Absender der Gutschrift auf dem Familienkonto (Tabelle external_transfers). */
    public static final String PAYOUT_SOURCE = "Sparziel";
    /** Trennt Ziel-ID und Zielname in der Notiz der Abhol-Buchung. */
    public static final String NOTE_SEPARATOR = "|";
    public static final String REFUND_KIND = "goal_refund";

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final GoalRepository goalRepository;
    private final GoalContributionRepository contributionRepository;
    private final TransactionRepository transactionRepository;
    private final WalletRepository walletRepository;
    private final FamilyWalletRepository familyWalletRepository;
    private final ExternalTransferRepository externalTransferRepository;
    private final GoalNotifications goalNotifications;

    public GoalSettlementService(GoalRepository goalRepository,
                                 GoalContributionRepository contributionRepository,
                                 TransactionRepository transactionRepository,
                                 WalletRepository walletRepository,
                                 FamilyWalletRepository familyWalletRepository,
                                 ExternalTransferRepository externalTransferRepository,
                                 GoalNotifications goalNotifications) {
        this.goalRepository = goalRepository;
        this.contributionRepository = contributionRepository;
        this.transactionRepository = transactionRepository;
        this.walletRepository = walletRepository;
        this.familyWalletRepository = familyWalletRepository;
        this.externalTransferRepository = externalTransferRepository;
        this.goalNotifications = goalNotifications;
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** Einzahlungszeitraum vorbei (das Enddatum selbst zählt noch dazu). */
    public static boolean isPastDeadline(Goal goal) {
        return goal.getDeadline() != null && today().isAfter(goal.getDeadline());
    }

    private long savedCents(UUID goalId) {
        Long sum = contributionRepository.sumAmountByGoalId(goalId);
        return sum != null ? sum : 0L;
    }

    private static String payoutNotePrefix(UUID goalId) {
        return goalId + NOTE_SEPARATOR;
    }

    /** Wurde das Geld dieses Ziels bereits auf das Familienkonto abgeholt? */
    public boolean isCollected(UUID goalId) {
        return externalTransferRepository.existsByBankNameAndNoteStartingWith(PAYOUT_SOURCE, payoutNotePrefix(goalId));
    }

    /** IDs aller abgeholten Ziele einer Familie (eine Abfrage für die ganze Zielliste). */
    public Set<UUID> collectedGoalIds(UUID familyId) {
        Set<UUID> ids = new HashSet<>();
        for (ExternalTransfer t : externalTransferRepository.findByFamilyIdAndBankName(familyId, PAYOUT_SOURCE)) {
            String note = t.getNote();
            if (note == null) continue;
            int sep = note.indexOf(NOTE_SEPARATOR);
            if (sep <= 0) continue;
            try {
                ids.add(UUID.fromString(note.substring(0, sep)));
            } catch (IllegalArgumentException ignored) {
                // Keine Abhol-Buchung im erwarteten Format
            }
        }
        return ids;
    }

    /** Abschluss-Status für die App: open, collected oder refunded. */
    public static String payoutStatus(Goal goal, Set<UUID> collectedIds) {
        if (collectedIds.contains(goal.getId())) return PAYOUT_COLLECTED;
        if (STATUS_REFUNDED.equals(goal.getStatus())) return PAYOUT_REFUNDED;
        return PAYOUT_OPEN;
    }

    // -------------------------------------------------------------------------
    // Geld abholen
    // -------------------------------------------------------------------------

    /** Bucht das gesammelte Geld eines erreichten Ziels auf das Familienkonto. */
    @Transactional
    public ExternalTransfer collect(UUID goalId, User user) {
        Goal goal = goalRepository.findByIdForUpdate(goalId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dieses Ziel existiert nicht mehr."));
        if (user.getFamilyId() == null || !goal.getFamilyId().equals(user.getFamilyId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Dieses Ziel gehört nicht zu deiner Familie.");
        // Ziel ist gesperrt -> diese Prüfung ist sicher gegen doppeltes Abholen
        if (isCollected(goal.getId()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Das Geld wurde bereits abgeholt.");
        if (STATUS_REFUNDED.equals(goal.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Dieses Ziel ist abgelaufen, das Geld wurde zurückgezahlt.");

        long saved = savedCents(goal.getId());
        if (saved <= 0 || saved < goal.getTargetCents())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Das Ziel ist noch nicht erreicht.");

        FamilyWallet familyWallet = familyWalletRepository.findByFamilyId(goal.getFamilyId()).stream().findFirst()
                .flatMap(fw -> familyWalletRepository.findByIdForUpdate(fw.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Die Familie hat noch kein Familienkonto."));
        Long before = familyWalletRepository.getComputedBalance(familyWallet.getId());

        ExternalTransfer payout = new ExternalTransfer();
        payout.setFamilyWalletId(familyWallet.getId());
        payout.setFamilyId(goal.getFamilyId());
        payout.setAmountCents(saved);
        payout.setBankName(PAYOUT_SOURCE);
        // Ziel-ID in der Notiz markiert die Buchung als "abgeholt"; die App zeigt nur den Namen
        payout.setNote(payoutNotePrefix(goal.getId()) + goal.getGoalName());
        payout.setCreatedBy(user.getId());
        payout = externalTransferRepository.save(payout);

        familyWallet.setBalanceCents((before != null ? before : 0L) + saved);
        familyWalletRepository.save(familyWallet);
        goalNotifications.collected(goal, user, saved);
        return payout;
    }

    // -------------------------------------------------------------------------
    // Rückzahlung abgelaufener Ziele
    // -------------------------------------------------------------------------

    /** Zahlt alle abgelaufenen, nicht erreichten Ziele einer Familie zurück. */
    @Transactional
    public void refundExpiredGoals(UUID familyId) {
        for (Goal goal : goalRepository.findByFamilyIdAndStatus(familyId, STATUS_ACTIVE)) {
            refundIfExpired(goal.getId());
        }
    }

    /** Läuft stündlich, damit auch ohne App-Aufruf zurückgezahlt wird. */
    @Scheduled(fixedRate = 1, timeUnit = TimeUnit.HOURS)
    @Transactional
    public void refundAllExpiredGoals() {
        try {
            for (Goal goal : goalRepository.findByStatusAndDeadlineBefore(STATUS_ACTIVE, today())) {
                refundIfExpired(goal.getId());
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Rückzahlung abgelaufener Sparziele fehlgeschlagen", e);
            throw e;
        }
    }

    private void refundIfExpired(UUID goalId) {
        // Gesperrt neu laden, damit nicht doppelt zurückgezahlt wird
        Goal goal = goalRepository.findByIdForUpdate(goalId).orElse(null);
        if (goal == null || !STATUS_ACTIVE.equals(goal.getStatus()) || !isPastDeadline(goal)) return;
        // Rechtzeitig erreichte Ziele werden nicht zurückgezahlt, sondern abgeholt
        long saved = savedCents(goal.getId());
        if (saved >= goal.getTargetCents()) return;

        List<GoalContribution> contributions = contributionRepository.findByGoalId(goal.getId());
        Map<UUID, Transaction> originals = transactionRepository.findAllById(
                        contributions.stream().map(GoalContribution::getTransactionId)
                                .filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(Transaction::getId, Function.identity()));
        UUID fallbackFamilyWalletId = familyWalletRepository.findByFamilyId(goal.getFamilyId()).stream()
                .findFirst().map(FamilyWallet::getId).orElse(null);

        // Pro Einzelkonto zusammenfassen: eine Rückbuchung je Einzahler
        Map<UUID, Long> amountPerWallet = new LinkedHashMap<>();
        Map<UUID, UUID> userPerWallet = new HashMap<>();
        Map<UUID, UUID> familyWalletPerWallet = new HashMap<>();
        for (GoalContribution c : contributions) {
            Transaction original = c.getTransactionId() != null ? originals.get(c.getTransactionId()) : null;
            UUID walletId = original != null ? original.getWalletId() : memberWalletOf(c.getUserId());
            if (walletId == null) {
                LOGGER.warn("Kein Konto für Rückzahlung von Beitrag {} gefunden", c.getId());
                continue;
            }
            amountPerWallet.merge(walletId, c.getAmountCents(), Long::sum);
            userPerWallet.putIfAbsent(walletId, c.getUserId());
            familyWalletPerWallet.putIfAbsent(walletId,
                    original != null ? original.getFamilyWalletId() : fallbackFamilyWalletId);
        }

        List<Transaction> refunds = new ArrayList<>();
        Map<UUID, Long> refundPerUser = new HashMap<>();
        for (var entry : amountPerWallet.entrySet()) {
            UUID familyWalletId = familyWalletPerWallet.get(entry.getKey());
            if (entry.getValue() <= 0 || familyWalletId == null) continue;
            Transaction refund = new Transaction();
            refund.setWalletId(entry.getKey());
            refund.setFamilyWalletId(familyWalletId);
            refund.setFamilyId(goal.getFamilyId());
            refund.setAmountCents(entry.getValue());
            refund.setKind(REFUND_KIND);
            refund.setNote("Rückzahlung Sparziel: " + goal.getGoalName());
            refund.setCreatedBy(userPerWallet.get(entry.getKey()));
            refunds.add(refund);
            if (refund.getCreatedBy() != null) refundPerUser.merge(refund.getCreatedBy(), entry.getValue(), Long::sum);
        }
        transactionRepository.saveAll(refunds);

        goal.setStatus(STATUS_REFUNDED);
        goalRepository.save(goal);
        goalNotifications.refunded(goal, saved, refundPerUser);
        LOGGER.info("Sparziel {} abgelaufen: {} Rückzahlung(en) gebucht", goal.getId(), refunds.size());
    }

    private UUID memberWalletOf(UUID userId) {
        if (userId == null) return null;
        return walletRepository.findByOwnerId(userId).stream()
                .filter(w -> "member".equals(w.getKind()))
                .findFirst().map(Wallet::getId).orElse(null);
    }
}
