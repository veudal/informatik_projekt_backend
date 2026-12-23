package com.uni.informatik_projekt_backend.controller;

import com.uni.informatik_projekt_backend.model.Task;
import com.uni.informatik_projekt_backend.model.TaskTemplate;
import com.uni.informatik_projekt_backend.model.User;
import com.uni.informatik_projekt_backend.repository.UserRepository;
import com.uni.informatik_projekt_backend.service.TaskService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Aufgaben und Vorlagen; die Regeln stehen im {@link TaskService}. */
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api")
public class TaskController {

    private final TaskService taskService;
    private final UserRepository userRepository;

    public TaskController(TaskService taskService, UserRepository userRepository) {
        this.taskService = taskService;
        this.userRepository = userRepository;
    }

    @GetMapping("/tasks/family/{familyId}")
    public List<Task> list(@PathVariable UUID familyId) {
        return taskService.list(familyId, currentUser());
    }

    @PostMapping("/tasks")
    public Task create(@RequestBody TaskService.TaskRequest req) {
        return taskService.create(req, currentUser());
    }

    @PutMapping("/tasks/{id}")
    public Task update(@PathVariable UUID id, @RequestBody TaskService.TaskRequest req) {
        return taskService.update(id, req, currentUser());
    }

    @DeleteMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        taskService.delete(id, currentUser());
    }

    @PostMapping("/tasks/{id}/restore")
    public Task restore(@PathVariable UUID id) {
        return taskService.restore(id, currentUser());
    }

    @PostMapping("/tasks/{id}/accept")
    public Task accept(@PathVariable UUID id) {
        return taskService.accept(id, currentUser());
    }

    @PostMapping("/tasks/{id}/done")
    public Task markDone(@PathVariable UUID id) {
        return taskService.markDone(id, currentUser());
    }

    @PostMapping("/tasks/{id}/approve")
    public Task approve(@PathVariable UUID id) {
        return taskService.approve(id, currentUser());
    }

    @PostMapping("/tasks/{id}/end")
    public Task end(@PathVariable UUID id) {
        return taskService.end(id, currentUser());
    }

    @PostMapping("/tasks/{id}/reopen")
    public Task reopen(@PathVariable UUID id) {
        return taskService.reopen(id, currentUser());
    }

    @GetMapping("/task-templates/family/{familyId}")
    public List<TaskTemplate> listTemplates(@PathVariable UUID familyId) {
        return taskService.listTemplates(familyId, currentUser());
    }

    @PostMapping("/task-templates")
    public TaskTemplate createTemplate(@RequestBody TaskService.TemplateRequest req) {
        return taskService.createTemplate(req, currentUser());
    }

    @DeleteMapping("/task-templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTemplate(@PathVariable UUID id) {
        taskService.deleteTemplate(id, currentUser());
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
    }
}
