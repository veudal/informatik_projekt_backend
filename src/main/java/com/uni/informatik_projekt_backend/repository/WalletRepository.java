package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.Wallet;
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
public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    List<Wallet> findByFamilyId(UUID familyId);

    List<Wallet> findByOwnerId(UUID ownerId);

    @Query(value = "SELECT COALESCE(SUM(amount_cents), 0) FROM transactions WHERE wallet_id = ?1", nativeQuery = true)
    Long getBalanceByWalletId(UUID walletId);

    /** Sperrt das Konto bis zum Ende der Transaktion (verhindert parallele Abbuchungen). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.id = :id")
    Optional<Wallet> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.ownerId = :userId and w.kind = 'member'")
    Optional<Wallet> findByUserIdForUpdate(@Param("userId") UUID userId);
}