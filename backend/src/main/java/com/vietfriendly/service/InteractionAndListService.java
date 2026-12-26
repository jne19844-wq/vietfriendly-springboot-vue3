package com.vietfriendly.service;

import com.vietfriendly.dto.MemberCardDto;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.entity.*;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.List;
import java.util.Map;

@Service
public class InteractionAndListService {

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserInteractionRepository interactionRepository;
    private final PrivateNoteRepository noteRepository;
    private final ModerationReportRepository reportRepository;
    private final DtoMapperService dtoMapper;

    public InteractionAndListService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserInteractionRepository interactionRepository,
            PrivateNoteRepository noteRepository,
            ModerationReportRepository reportRepository,
            DtoMapperService dtoMapper) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.interactionRepository = interactionRepository;
        this.noteRepository = noteRepository;
        this.reportRepository = reportRepository;
        this.dtoMapper = dtoMapper;
    }

    @Transactional
    public Map<String, Object> toggleFavorite(Long actorId, Long targetId) {
        var existing = interactionRepository.findByActorIdAndTargetIdAndInteractionType(actorId, targetId, "FAVORITE");
        if (existing.isPresent()) {
            interactionRepository.delete(existing.get());
            return Map.of("favorited", false);
        }
        UserInteraction fav = new UserInteraction();
        fav.setActorId(actorId);
        fav.setTargetId(targetId);
        fav.setInteractionType("FAVORITE");
        interactionRepository.save(fav);
        return Map.of("favorited", true);
    }

    @Transactional
    public Map<String, Object> sendInterest(Long actorId, Long targetId) {
        UserInteraction interest = interactionRepository
                .findByActorIdAndTargetIdAndInteractionType(actorId, targetId, "INTEREST")
                .orElseGet(() -> {
                    UserInteraction ui = new UserInteraction();
                    ui.setActorId(actorId);
                    ui.setTargetId(targetId);
                    ui.setInteractionType("INTEREST");
                    return ui;
                });
        interest.setCreatedAt(LocalDateTime.now());
        interest.setExpiresAt(LocalDateTime.now().plusDays(14)); // PRD FR-4.4: 14-day fresh expiry
        interactionRepository.save(interest);
        return Map.of("interested", true);
    }

    @Transactional
    public void hideFromPlay(Long actorId, Long targetId) {
        if (!interactionRepository.existsByActorIdAndTargetIdAndInteractionType(actorId, targetId, "HIDE_PLAY")) {
            UserInteraction hide = new UserInteraction();
            hide.setActorId(actorId);
            hide.setTargetId(targetId);
            hide.setInteractionType("HIDE_PLAY");
            interactionRepository.save(hide);
        }
    }

    @Transactional
    public Map<String, Object> savePrivateNote(Long actorId, Long targetId, String noteText) {
        String clean = noteText == null ? "" : noteText.trim();
        if (clean.isEmpty()) {
            noteRepository.findByActorIdAndTargetId(actorId, targetId).ifPresent(noteRepository::delete);
            return Map.of("noteText", "");
        }
        if (clean.length() > 500) {
            clean = clean.substring(0, 500);
        }
        PrivateNote note = noteRepository.findByActorIdAndTargetId(actorId, targetId)
                .orElseGet(() -> {
                    PrivateNote pn = new PrivateNote();
                    pn.setActorId(actorId);
                    pn.setTargetId(targetId);
                    return pn;
                });
        note.setNoteText(clean);
        note.setUpdatedAt(LocalDateTime.now());
        noteRepository.save(note);
        return Map.of("noteText", clean);
    }

    @Transactional
    public Map<String, Object> blockAndReport(Long actorId, ProfileAndBillingDtos.ReportRequest req) {
        if (req.reportedUserId() == null || req.reportedUserId().equals(actorId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "无效的举报对象");
        }
        if (!interactionRepository.existsByActorIdAndTargetIdAndInteractionType(actorId, req.reportedUserId(), "BLOCK")) {
            UserInteraction block = new UserInteraction();
            block.setActorId(actorId);
            block.setTargetId(req.reportedUserId());
            block.setInteractionType("BLOCK");
            interactionRepository.save(block);
        }

        ModerationReport report = new ModerationReport();
        report.setReporterId(actorId);
        report.setReportedUserId(req.reportedUserId());
        report.setCategory(req.category().toUpperCase());
        report.setDetails(req.details());
        report.setEvidenceMessageId(req.evidenceMessageId());
        report.setStatus("OPEN");
        reportRepository.save(report);

        return Map.of("blocked", true, "reportId", report.getId());
    }

    @Transactional
    public Map<String, Object> unblockUser(Long actorId, Long targetId) {
        var existing = interactionRepository.findByActorIdAndTargetIdAndInteractionType(actorId, targetId, "BLOCK");
        existing.ifPresent(interactionRepository::delete);
        return Map.of("unblocked", true, "targetId", targetId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRelationshipLists(Long viewerId) {
        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "未登录"));
        boolean isVip = viewer.isActiveVip();

        LocalDateTime now = LocalDateTime.now();
        List<Long> visitors = interactionRepository.findByTargetIdAndInteractionTypeOrderByCreatedAtDesc(viewerId, "VISIT")
                .stream().map(UserInteraction::getActorId).toList();
        List<Long> interests = interactionRepository.findByTargetIdAndInteractionTypeOrderByCreatedAtDesc(viewerId, "INTEREST")
                .stream().filter(i -> i.getExpiresAt() == null || i.getExpiresAt().isAfter(now))
                .map(UserInteraction::getActorId).toList();
        List<Long> favorites = interactionRepository.findByActorIdAndInteractionTypeOrderByCreatedAtDesc(viewerId, "FAVORITE")
                .stream().map(UserInteraction::getTargetId).toList();
        List<Long> notes = noteRepository.findByActorIdOrderByUpdatedAtDesc(viewerId)
                .stream().map(PrivateNote::getTargetId).toList();
        List<Long> blocked = interactionRepository.findByActorIdAndInteractionTypeOrderByCreatedAtDesc(viewerId, "BLOCK")
                .stream().map(UserInteraction::getTargetId).toList();

        var ids = Stream.of(visitors, interests, favorites, notes, blocked).flatMap(List::stream).collect(Collectors.toSet());
        List<UserProfile> profiles = ids.isEmpty() ? List.of() : profileRepository.findByUserIdIn(ids).stream()
                .filter(p -> "ACTIVE".equalsIgnoreCase(p.getUser().getStatus()) || blocked.contains(p.getUserId())).toList();
        var cards = dtoMapper.toMemberCards(profiles, viewer).stream()
                .collect(Collectors.toMap(MemberCardDto::id, Function.identity()));
        return Map.of(
                "isVipUnlocked", isVip,
                "visitors", orderedCards(visitors, cards, !isVip),
                "receivedInterests", orderedCards(interests, cards, !isVip),
                "favorites", orderedCards(favorites, cards, false),
                "myNotes", orderedCards(notes, cards, false),
                "blocked", orderedCards(blocked, cards, false)
        );
    }

    private List<MemberCardDto> orderedCards(List<Long> ids, Map<Long, MemberCardDto> cards, boolean locked) {
        return ids.stream().filter(cards::containsKey).map(cards::get)
                .map(card -> locked ? dtoMapper.maskedCard(card) : card).toList();
    }
}
