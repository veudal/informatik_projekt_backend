package com.uni.informatik_projekt_backend.repository;

import com.uni.informatik_projekt_backend.model.PayoutRequest;
import com.uni.informatik_projekt_backend.model.ShoppingList;
import com.uni.informatik_projekt_backend.model.ShoppingListEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ShoppingListEntryRepository extends JpaRepository<ShoppingListEntry, UUID> {
    List<ShoppingListEntry> findByShoppingListId(UUID familyId);

    long countByShoppingListId(UUID shoppingListId);
}
