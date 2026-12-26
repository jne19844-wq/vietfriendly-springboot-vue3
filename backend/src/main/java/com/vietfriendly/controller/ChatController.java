package com.vietfriendly.controller;

import com.vietfriendly.dto.ChatDtos;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.ChatService;
import com.vietfriendly.service.TranslationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;
    private final TranslationService translationService;
    private final UserProfileRepository profileRepository;
    private final boolean demoEndpointsEnabled;

    public ChatController(
            ChatService chatService,
            TranslationService translationService,
            UserProfileRepository profileRepository,
            @Value("${app.security.demo-endpoints-enabled:true}") boolean demoEndpointsEnabled) {
        this.chatService = chatService;
        this.translationService = translationService;
        this.profileRepository = profileRepository;
        this.demoEndpointsEnabled = demoEndpointsEnabled;
    }

    @GetMapping("/conversations")
    public List<ChatDtos.ConversationItemDto> listInbox(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return chatService.listInbox(principal.userId(), limit, offset);
    }

    @GetMapping("/messages/{partnerId}")
    public List<ChatDtos.MessageDto> getMessages(
            @PathVariable Long partnerId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "50") int limit,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return chatService.getConversationMessages(principal.userId(), partnerId, beforeId, limit);
    }

    @GetMapping("/send-status/{receiverId}")
    public ChatDtos.SendStatus getSendStatus(
            @PathVariable Long receiverId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return chatService.getSendStatus(principal.userId(), receiverId);
    }

    @PostMapping("/messages")
    public ChatDtos.SendMessageResult sendMessage(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ChatDtos.SendMessageRequest request) {
        return chatService.sendMessage(principal.userId(), request);
    }

    @PostMapping("/translate")
    public ChatDtos.TranslateResponse translate(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ChatDtos.TranslateRequest request) {
        String hometown = request.hometownCity();
        if ((hometown == null || hometown.isBlank()) && principal != null) {
            UserProfile profile = profileRepository.findById(principal.userId()).orElse(null);
            if (profile != null) {
                hometown = (profile.getHometownCity() != null && !profile.getHometownCity().isBlank())
                        ? profile.getHometownCity()
                        : profile.getCity();
            }
        }
        return translationService.translate(request.text(), request.targetLang(), hometown);
    }

    @PostMapping("/demo-reset-cooldown")
    public Map<String, Object> resetCooldown(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(required = false) Long receiverId) {
        if (!demoEndpointsEnabled) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "DEMO_ENDPOINT_DISABLED", "生产环境已禁用冷却重置接口");
        }
        chatService.resetMyCooldownForDemo(principal.userId(), receiverId);
        return Map.of("cooldownRemainingSec", 0);
    }
}
