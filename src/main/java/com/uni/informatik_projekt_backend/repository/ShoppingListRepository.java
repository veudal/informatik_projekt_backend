package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.FamilyWallet;
import com.uni.informatik_projekt_backend.model.ShoppingList;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ShoppingListRepository extends JpaRepository<ShoppingList, UUID> {
    List<ShoppingList> findByFamilyId(UUID familyId);
}
