package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.FamilyWallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FamilyWalletRepository extends JpaRepository<FamilyWallet, UUID> {
    List<FamilyWallet> findByFamilyId(UUID familyId);

    /** Sperrt das Familienkonto bis zum Ende der Transaktion (verhindert parallele Abbuchungen). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select fw from FamilyWallet fw where fw.id = :id")
    Optional<FamilyWallet> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Tatsächlicher Kontostand des Familienkontos, berechnet aus den Buchungen:
     * Bank-Ein-/Auszahlungen (vorzeichenbehaftet) minus Überweisungen an Einzelkonten
     * (kind = 'transfer', dort positiv als Gutschrift beim Einzelkonto gespeichert).
     */
    @Query(value = """
            SELECT COALESCE((SELECT SUM(amount_cents) FROM external_transfers WHERE family_wallet_id = :id), 0)
                 - COALESCE((SELECT SUM(amount_cents) FROM transactions
                             WHERE family_wallet_id = :id AND kind = 'transfer'), 0)
            """, nativeQuery = true)
    Long getComputedBalance(@Param("id") UUID id);
}
