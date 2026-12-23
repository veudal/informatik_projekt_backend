package com.uni.informatik_projekt_backend.service;

import com.uni.informatik_projekt_backend.model.*;
import com.uni.informatik_projekt_backend.repository.*;
import com.uni.informatik_projekt_backend.service.notification.GoalNotifications;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoalSettlementServiceTests {
    @Mock private GoalRepository goalRepository;
    @Mock private GoalContributionRepository contributionRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private FamilyWalletRepository familyWalletRepository;
    @Mock private ExternalTransferRepository externalTransferRepository;
    @Mock private GoalNotifications goalNotifications;

    @InjectMocks private GoalSettlementService service;

    private UUID familyId;
    private Goal goal;
    private FamilyWallet familyWallet;

    @BeforeEach
    void setUp() {
        familyId = UUID.randomUUID();
        goal = new Goal();
        goal.setId(UUID.randomUUID());
        goal.setFamilyId(familyId);
        goal.setGoalName("Urlaub");
        goal.setTargetCents(1_000L);
        goal.setStatus("active");
        familyWallet = new FamilyWallet();
        familyWallet.setId(UUID.randomUUID());
        familyWallet.setFamilyId(familyId);
    }

    private User member() {
        User user = new User();
        user.setFamilyId(familyId);
        return user;
    }

    @Test
    void collectBooksSavedAmountOnFamilyWallet() {
        // Die Datenbank setzt 'reached' automatisch beim Erreichen – Abholen muss trotzdem gehen
        goal.setStatus("reached");
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));
        when(contributionRepository.sumAmountByGoalId(goal.getId())).thenReturn(1_000L);
        when(familyWalletRepository.findByFamilyId(familyId)).thenReturn(List.of(familyWallet));
        when(familyWalletRepository.findByIdForUpdate(familyWallet.getId())).thenReturn(Optional.of(familyWallet));
        when(familyWalletRepository.getComputedBalance(familyWallet.getId())).thenReturn(500L);
        when(externalTransferRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        User collector = member();
        ExternalTransfer payout = service.collect(goal.getId(), collector);
        verify(goalNotifications).collected(goal, collector, 1_000L);

        assertEquals(1_000L, payout.getAmountCents());
        assertEquals(GoalSettlementService.PAYOUT_SOURCE, payout.getBankName());
        assertEquals(familyWallet.getId(), payout.getFamilyWalletId());
        assertEquals(1_500L, familyWallet.getBalanceCents());
        assertEquals(goal.getId() + "|Urlaub", payout.getNote());
    }

    @Test
    void collectedGoalIdsAreReadFromPayoutNotes() {
        ExternalTransfer payout = new ExternalTransfer();
        payout.setNote(goal.getId() + "|Urlaub");
        ExternalTransfer foreign = new ExternalTransfer();
        foreign.setNote("irgendwas");
        when(externalTransferRepository.findByFamilyIdAndBankName(familyId, "Sparziel"))
                .thenReturn(List.of(payout, foreign));

        var ids = service.collectedGoalIds(familyId);

        assertEquals(java.util.Set.of(goal.getId()), ids);
        assertEquals("collected", GoalSettlementService.payoutStatus(goal, ids));
        goal.setStatus("reached");
        assertEquals("open", GoalSettlementService.payoutStatus(goal, java.util.Set.of()));
    }

    @Test
    void collectRejectsGoalThatIsNotReached() {
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));
        when(contributionRepository.sumAmountByGoalId(goal.getId())).thenReturn(999L);

        var ex = assertThrows(ResponseStatusException.class, () -> service.collect(goal.getId(), member()));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(externalTransferRepository, never()).save(any());
    }

    @Test
    void collectRejectsSecondCollection() {
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));
        when(externalTransferRepository.existsByBankNameAndNoteStartingWith("Sparziel", goal.getId() + "|"))
                .thenReturn(true);

        var ex = assertThrows(ResponseStatusException.class, () -> service.collect(goal.getId(), member()));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(externalTransferRepository, never()).save(any());
    }

    @Test
    void expiredGoalRefundsEachContributorAndClosesGoal() {
        goal.setDeadline(GoalSettlementService.today().minusDays(1));
        UUID walletA = UUID.randomUUID();
        UUID walletB = UUID.randomUUID();
        Transaction txA1 = contributionTx(walletA);
        Transaction txA2 = contributionTx(walletA);
        Transaction txB = contributionTx(walletB);
        when(goalRepository.findByFamilyIdAndStatus(familyId, "active")).thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));
        when(contributionRepository.sumAmountByGoalId(goal.getId())).thenReturn(600L);
        when(contributionRepository.findByGoalId(goal.getId())).thenReturn(List.of(
                contribution(txA1, 200L), contribution(txA2, 100L), contribution(txB, 300L)));
        when(transactionRepository.findAllById(anyList())).thenReturn(List.of(txA1, txA2, txB));

        service.refundExpiredGoals(familyId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Transaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(transactionRepository).saveAll(captor.capture());
        List<Transaction> refunds = captor.getValue();
        assertEquals(2, refunds.size());
        assertEquals(300L, refunds.stream().filter(t -> t.getWalletId().equals(walletA)).findFirst().orElseThrow().getAmountCents());
        assertEquals(300L, refunds.stream().filter(t -> t.getWalletId().equals(walletB)).findFirst().orElseThrow().getAmountCents());
        assertTrue(refunds.stream().allMatch(t -> GoalSettlementService.REFUND_KIND.equals(t.getKind())));
        assertEquals(GoalSettlementService.STATUS_REFUNDED, goal.getStatus());
        // Familie wird einmal benachrichtigt, jeder Einzahler mit seinem Betrag
        verify(goalNotifications).refunded(eq(goal), eq(600L),
                argThat(perUser -> perUser.size() == 2 && perUser.values().stream().allMatch(v -> v == 300L)));
    }

    @Test
    void reachedGoalIsNotRefundedAfterDeadline() {
        goal.setDeadline(GoalSettlementService.today().minusDays(1));
        when(goalRepository.findByFamilyIdAndStatus(familyId, "active")).thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));
        when(contributionRepository.sumAmountByGoalId(goal.getId())).thenReturn(1_000L);

        service.refundExpiredGoals(familyId);

        verify(transactionRepository, never()).saveAll(anyList());
        assertEquals("active", goal.getStatus());
    }

    @Test
    void goalIsStillOpenOnDeadlineDay() {
        goal.setDeadline(GoalSettlementService.today());
        when(goalRepository.findByFamilyIdAndStatus(familyId, "active")).thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(goal.getId())).thenReturn(Optional.of(goal));

        service.refundExpiredGoals(familyId);

        verify(transactionRepository, never()).saveAll(anyList());
        assertEquals("active", goal.getStatus());
    }

    private Transaction contributionTx(UUID walletId) {
        Transaction tx = new Transaction();
        tx.setId(UUID.randomUUID());
        tx.setWalletId(walletId);
        tx.setFamilyWalletId(familyWallet.getId());
        return tx;
    }

    private GoalContribution contribution(Transaction tx, long amount) {
        GoalContribution c = new GoalContribution();
        c.setId(UUID.randomUUID());
        c.setGoalId(goal.getId());
        c.setUserId(UUID.randomUUID());
        c.setTransactionId(tx.getId());
        c.setAmountCents(amount);
        return c;
    }
}
