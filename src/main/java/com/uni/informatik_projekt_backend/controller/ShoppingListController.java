package com.uni.informatik_projekt_backend.controller;

import com.uni.informatik_projekt_backend.model.ShoppingList;
import com.uni.informatik_projekt_backend.model.ShoppingListEntry;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.ShoppingListEntryRepository;
import com.uni.informatik_projekt_backend.repository.ShoppingListRepository;
import com.uni.informatik_projekt_backend.repository.UserRepository;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/family/shopping-list")
public class ShoppingListController {
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ShoppingListRepository shoppingListRepository;
    @Autowired
    private ShoppingListEntryRepository shoppingListEntryRepository;

    private <T> ResponseEntity<T> withAuthorizedUser(Function<User, ResponseEntity<T>> function) {
        try {
            String email = SecurityContextHolder.getContext().getAuthentication().getName();
            return userRepository.findByEmail(email).map(function).orElseThrow();
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    @GetMapping("/get-previews")
    public ResponseEntity<?> getPreviews() {
        return this.withAuthorizedUser((user) -> {
            UUID familyId = user.getFamilyId();
            List<Map<?, ?>> previews = new ArrayList<>();

            List<ShoppingList> lists = this.shoppingListRepository.findByFamilyId(familyId).stream().sorted(Comparator.comparing(ShoppingList::getCreatedAt)).toList();

            for (ShoppingList list : lists) {
                long entryCount = this.shoppingListEntryRepository.countByShoppingListId(list.getId());

                Map<?, ?> preview = Map.of(
                        "id", list.getId(),
                        "name", list.getName(),
                        "entry_count", entryCount
                );

                previews.add(preview);
            }

            return ResponseEntity.ok(Map.of(
                    "previews", previews
            ));
        });
    }

    @GetMapping("/get/{id}")
    public ResponseEntity<?> getEntries(@PathVariable UUID id) {
        return this.withAuthorizedUser((user) -> {
            UUID familyId = user.getFamilyId();

            Optional<ShoppingList> maybeList = this.shoppingListRepository.findById(id);

            if (maybeList.isEmpty() || !maybeList.get().getFamilyId().equals(familyId)) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
            }

            List<Map<?, ?>> entries = this.shoppingListEntryRepository.findByShoppingListId(id)
                    .stream()
                    .sorted(Comparator.comparing(ShoppingListEntry::getCreatedAt))
                    .map((entry) -> Map.of(
                            "id", entry.getId(),
                            "name", entry.getName(),
                            "price_cents", entry.getPriceCents(),
                            "amount", entry.getAmount()
                    ))
                    .collect(Collectors.toList());

            return ResponseEntity.ok(Map.of(
                    "name", maybeList.get().getName(),
                    "entries", entries
            ));
        });
    }

    public record AddBody(String name) {}

    @PostMapping("/add")
    public ResponseEntity<?> add(@RequestBody AddBody body) {
        return this.withAuthorizedUser((user) -> {
            ShoppingList shoppingList = new ShoppingList();
            shoppingList.setCreatedBy(user.getId());
            shoppingList.setFamilyId(user.getFamilyId());
            shoppingList.setName(body.name);

            shoppingList = this.shoppingListRepository.save(shoppingList);

            return ResponseEntity.ok().build();
        });
    }

    public record ChangeNameBody(UUID id, String name) {}

    @PostMapping("/change-name")
    public ResponseEntity<?> changeName(@RequestBody ChangeNameBody body) {
        return this.withAuthorizedUser((user) -> {
            Optional<ShoppingList> maybeShoppingList = this.shoppingListRepository.findById(body.id);

            if (maybeShoppingList.isEmpty() || !maybeShoppingList.get().getFamilyId().equals(user.getFamilyId())) {
                return ResponseEntity.badRequest().build();
            }

            ShoppingList shoppingList = maybeShoppingList.get();
            shoppingList.setName(body.name);
            this.shoppingListRepository.save(shoppingList);

            return ResponseEntity.ok().build();
        });
    }

    public record DeleteBody(UUID id) {}

    @PostMapping("/delete")
    public ResponseEntity<?> delete(@RequestBody DeleteBody body) {
        return this.withAuthorizedUser((user) -> {
            if (!this.shoppingListRepository.existsById(body.id)) {
                return ResponseEntity.badRequest().build();
            }

            // Implemented via delete cascade
            //for (ShoppingListEntry entry : this.shoppingListEntryRepository.findByShoppingListId(id)) {
            //    this.shoppingListEntryRepository.deleteById(entry.getId());
            //}
            this.shoppingListRepository.deleteById(body.id);

            return ResponseEntity.ok().build();
        });
    }

    public record AddEntryBody(UUID shoppingListId, String name, int priceCents, int amount) {}

    @PostMapping("/entry/add")
    public ResponseEntity<?> addEntry(@RequestBody AddEntryBody body) {
        return this.withAuthorizedUser((user) -> {
            Optional<ShoppingList> maybeShoppingList = this.shoppingListRepository.findById(body.shoppingListId);

            if (maybeShoppingList.isEmpty() || !maybeShoppingList.get().getId().equals(body.shoppingListId)) {
                return ResponseEntity.badRequest().build();
            }

            ShoppingListEntry entry = new ShoppingListEntry();
            entry.setShoppingListId(body.shoppingListId);
            entry.setName(body.name);
            entry.setAmount(body.amount);
            entry.setPriceCents(body.priceCents);
            entry.setCreatedBy(user.getId());
            entry = this.shoppingListEntryRepository.save(entry);

            return ResponseEntity.ok().build();
        });
    }

    public record EditEntryBody(UUID id, String name, int priceCents, int amount) {}

    @PostMapping("/entry/edit")
    public ResponseEntity<?> editEntry(@RequestBody EditEntryBody body) {
        return this.withAuthorizedUser((user) -> {
            Optional<ShoppingListEntry> maybeEntry = this.shoppingListEntryRepository.findById(body.id);

            if (maybeEntry.isEmpty()) {
                return ResponseEntity.badRequest().build();
            }

            Optional<ShoppingList> maybeList = this.shoppingListRepository.findById(maybeEntry.get().getShoppingListId());

            if (maybeList.isEmpty() || !maybeList.get().getFamilyId().equals(user.getFamilyId())) {
                return ResponseEntity.badRequest().build();
            }

            ShoppingListEntry entry = maybeEntry.get();
            entry.setName(body.name);
            entry.setAmount(body.amount);
            entry.setPriceCents(body.priceCents);
            entry = this.shoppingListEntryRepository.save(entry);



            return ResponseEntity.ok().build();
        });
    }

    public record DeleteEntryBody(UUID id) {}

    @PostMapping("/entry/delete")
    public ResponseEntity<?> deleteEntry(@RequestBody DeleteEntryBody body) {
        return this.withAuthorizedUser((user) -> {
            Optional<ShoppingListEntry> entry = this.shoppingListEntryRepository.findById(body.id);

            if (entry.isEmpty()) {
                return ResponseEntity.badRequest().build();
            }

            Optional<ShoppingList> shoppingList = this.shoppingListRepository.findById(entry.get().getShoppingListId());

            if (shoppingList.isEmpty() || !shoppingList.get().getFamilyId().equals(user.getFamilyId())) {
                return ResponseEntity.badRequest().build();
            }

            this.shoppingListEntryRepository.deleteById(body.id);

            return ResponseEntity.ok().build();
        });
    }
}
