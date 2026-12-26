package com.vietfriendly.controller;

import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.InteractionAndListService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class InteractionController {

    private final InteractionAndListService interactionService;

    public InteractionController(InteractionAndListService interactionService) {
        this.interactionService = interactionService;
    }

    @GetMapping("/lists")
    public Map<String, Object> getLists(@AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.getRelationshipLists(principal.userId());
    }

    @PostMapping("/interactions/{targetId}/favorite")
    public Map<String, Object> toggleFavorite(
            @PathVariable Long targetId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.toggleFavorite(principal.userId(), targetId);
    }

    @PostMapping("/interactions/{targetId}/interest")
    public Map<String, Object> sendInterest(
            @PathVariable Long targetId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.sendInterest(principal.userId(), targetId);
    }

    @PostMapping("/interactions/{targetId}/hide-play")
    public Map<String, Object> hideFromPlay(
            @PathVariable Long targetId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        interactionService.hideFromPlay(principal.userId(), targetId);
        return Map.of("hidden", true);
    }

    @PutMapping("/interactions/{targetId}/note")
    public Map<String, Object> saveNote(
            @PathVariable Long targetId,
            @RequestBody ProfileAndBillingDtos.NoteRequest req,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.savePrivateNote(principal.userId(), targetId, req.noteText());
    }

    @PostMapping("/interactions/report")
    public Map<String, Object> reportAndBlock(
            @Valid @RequestBody ProfileAndBillingDtos.ReportRequest req,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.blockAndReport(principal.userId(), req);
    }

    @DeleteMapping("/interactions/{targetId}/block")
    public Map<String, Object> unblock(
            @PathVariable Long targetId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return interactionService.unblockUser(principal.userId(), targetId);
    }
}
