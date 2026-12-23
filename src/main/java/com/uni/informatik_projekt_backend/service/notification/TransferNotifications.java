package com.uni.informatik_projekt_backend.service.notification;

import com.uni.informatik_projekt_backend.model.PayoutRequest;
import com.uni.informatik_projekt_backend.model.RecurringTransfer;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.model.Wallet;
import com.uni.informatik_projekt_backend.repository.WalletRepository;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

import static com.uni.informatik_projekt_backend.service.notification.NotificationService.*;

/** Texte der Benachrichtigungen zu Überweisungen, Auszahlungen und Daueraufträgen. */
@Service
public class TransferNotifications {

    private final NotificationService notifications;
    private final WalletRepository walletRepository;

    public TransferNotifications(NotificationService notifications, WalletRepository walletRepository) {
        this.notifications = notifications;
        this.walletRepository = walletRepository;
    }

    /** Überweisung von einem Einzelkonto auf ein anderes → Empfänger. */
    public void memberTransferReceived(User sender, UUID recipientId, long amountCents, String note) {
        if (recipientId == null || recipientId.equals(sender.getId())) return;
        notifications.notifyUser(recipientId, "Geld erhalten",
                name(sender) + " hat dir " + euro(amountCents) + " überwiesen." + noteSuffix(note));
    }

    /** Überweisung vom Familienkonto auf ein Einzelkonto → Empfänger. */
    public void familyTransferReceived(User sender, UUID recipientId, long amountCents, String note) {
        if (recipientId == null || recipientId.equals(sender.getId())) return;
        notifications.notifyUser(recipientId, "Geld erhalten",
                name(sender) + " hat dir " + euro(amountCents) + " vom Familienkonto überwiesen." + noteSuffix(note));
    }

    /** Kind stellt eine Auszahlungsanfrage → Eltern. */
    public void payoutRequested(PayoutRequest request, UUID familyId) {
        User requester = notifications.user(request.getRequestedBy());
        String how = "cash".equals(request.getMethod()) ? " in bar" : "";
        notifications.parentIdsOf(familyId).stream()
                .filter(parentId -> !parentId.equals(request.getRequestedBy()))
                .forEach(parentId -> notifications.notifyUser(parentId, "Neue Auszahlungsanfrage",
                        name(requester) + " möchte " + euro(request.getAmountCents()) + how
                                + " ausgezahlt bekommen. Bitte annehmen oder ablehnen."));
    }

    /**
     * Eltern nehmen eine Auszahlungsanfrage an oder lehnen sie ab → Kind.
     * Noch ohne Aufrufer: Es gibt bisher keinen Endpunkt, der über Anfragen entscheidet.
     */
    public void payoutDecided(PayoutRequest request, User parent) {
        boolean rejected = "rejected".equals(request.getStatus());
        notifications.notifyUser(request.getRequestedBy(),
                rejected ? "Auszahlung abgelehnt" : "Auszahlung angenommen",
                name(parent) + " hat deine Auszahlungsanfrage über " + euro(request.getAmountCents())
                        + (rejected ? " abgelehnt." : " angenommen."));
    }

    /**
     * Ein Dauerauftrag wurde ausgeführt → Empfänger und (falls anderer) Absender.
     * Noch ohne Aufrufer: Daueraufträge werden bisher nur gespeichert, nicht ausgeführt.
     */
    public void recurringExecuted(RecurringTransfer transfer) {
        UUID senderId = ownerOf(transfer.getFromWalletId());
        UUID recipientId = ownerOf(transfer.getToWalletId());
        String amount = euro(transfer.getAmountCents());
        notifications.notifyUser(recipientId, "Dauerauftrag ausgeführt",
                "Du hast per Dauerauftrag " + amount + " erhalten.");
        if (senderId != null && !Objects.equals(senderId, recipientId))
            notifications.notifyUser(senderId, "Dauerauftrag ausgeführt",
                    "Per Dauerauftrag wurden " + amount + " von deinem Konto abgebucht.");
    }

    private UUID ownerOf(UUID walletId) {
        return walletId == null ? null : walletRepository.findById(walletId).map(Wallet::getOwnerId).orElse(null);
    }

    private static String noteSuffix(String note) {
        return note == null || note.isBlank() || "Überweisung".equals(note) ? "" : "\n\nVerwendungszweck: " + note.trim();
    }
}
