package com.vietfriendly.controller;

import com.vietfriendly.dto.BrowseCursorResponseDto;
import com.vietfriendly.dto.MemberCardDto;
import com.vietfriendly.dto.PagedResponseDto;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.DiscoveryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/members")
public class DiscoveryController {

    private final DiscoveryService discoveryService;

    public DiscoveryController(DiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    @GetMapping("/browse")
    public BrowseCursorResponseDto browseMembers(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(defaultValue = "online") String tab,
            @RequestParam(required = false) Long starttime,
            @RequestParam(required = false) String prevtimes,
            @RequestParam(required = false) Long startid,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer maxDistanceKm,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) String identityTag,
            @RequestParam(required = false) Integer minAge,
            @RequestParam(required = false) Integer maxAge,
            @RequestParam(required = false) Boolean hasChildren,
            @RequestParam(required = false) Integer minHeight,
            @RequestParam(required = false) Integer maxHeight,
            @RequestParam(required = false) Integer minWeight,
            @RequestParam(required = false) Integer maxWeight,
            @RequestParam(required = false) String education,
            @RequestParam(defaultValue = "false") boolean onlineOnly,
            @RequestParam(defaultValue = "false") boolean verifiedOnly,
            @RequestParam(defaultValue = "false") boolean voiceOnly,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "20") int size) {
        Long viewerId = principal != null ? principal.userId() : null;
        return discoveryService.browseMembersCursor(
                viewerId, tab, starttime, prevtimes, startid, page, maxDistanceKm,
                city, gender, identityTag, minAge, maxAge, hasChildren,
                minHeight, maxHeight, minWeight, maxWeight, education,
                onlineOnly, verifiedOnly, voiceOnly, language, keyword, size);
    }

    @GetMapping
    public List<MemberCardDto> searchMembers(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) String identityTag,
            @RequestParam(required = false) Integer minAge,
            @RequestParam(required = false) Integer maxAge,
            @RequestParam(defaultValue = "false") boolean onlineOnly,
            @RequestParam(defaultValue = "false") boolean verifiedOnly,
            @RequestParam(defaultValue = "false") boolean voiceOnly,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String keyword) {
        Long viewerId = principal != null ? principal.userId() : null;
        return discoveryService.searchMembers(
                viewerId, city, gender, identityTag, minAge, maxAge,
                onlineOnly, verifiedOnly, voiceOnly, language, keyword);
    }

    @GetMapping("/paged")
    public PagedResponseDto<MemberCardDto> searchMembersPaged(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) String identityTag,
            @RequestParam(required = false) Integer minAge,
            @RequestParam(required = false) Integer maxAge,
            @RequestParam(defaultValue = "false") boolean onlineOnly,
            @RequestParam(defaultValue = "false") boolean verifiedOnly,
            @RequestParam(defaultValue = "false") boolean voiceOnly,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        Long viewerId = principal != null ? principal.userId() : null;
        return discoveryService.searchMembersPaged(
                viewerId, city, gender, identityTag, minAge, maxAge,
                onlineOnly, verifiedOnly, voiceOnly, language, keyword, page, size);
    }

    @GetMapping("/play-deck")
    public List<MemberCardDto> getPlayDeck(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam(required = false) String city) {
        return discoveryService.getPlayDeck(principal.userId(), city);
    }

    @GetMapping("/{id}")
    public MemberCardDto getMemberDetail(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        Long viewerId = principal != null ? principal.userId() : null;
        return discoveryService.getMemberDetailAndRecordVisit(id, viewerId);
    }
}
