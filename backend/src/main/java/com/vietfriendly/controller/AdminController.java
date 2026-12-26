package com.vietfriendly.controller;

import com.vietfriendly.entity.AdminAuditLog;
import com.vietfriendly.entity.Conversation;
import com.vietfriendly.entity.FaceVerificationLog;
import com.vietfriendly.entity.Message;
import com.vietfriendly.entity.ModerationReport;
import com.vietfriendly.entity.PaymentTransaction;
import com.vietfriendly.entity.Subscription;
import com.vietfriendly.entity.SystemAnnouncement;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserPhoto;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.AdminAuditLogRepository;
import com.vietfriendly.repository.ConversationRepository;
import com.vietfriendly.repository.FaceVerificationLogRepository;
import com.vietfriendly.repository.MessageRepository;
import com.vietfriendly.repository.ModerationReportRepository;
import com.vietfriendly.repository.PaymentTransactionRepository;
import com.vietfriendly.repository.SubscriptionRepository;
import com.vietfriendly.repository.SystemAnnouncementRepository;
import com.vietfriendly.repository.UserPhotoRepository;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.MediaStorageService;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.SystemRuleService;
import com.vietfriendly.service.chat.ChatMessageStore;
import com.vietfriendly.service.chat.MongoChatMessageStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserPhotoRepository photoRepository;
    private final ModerationReportRepository reportRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final FaceVerificationLogRepository faceLogRepository;
    private final MessageRepository messageRepository;
    private final ChatMessageStore messageStore;
    private final ConversationRepository conversationRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final SystemAnnouncementRepository announcementRepository;
    private final RedisCooldownAndPresenceService redisService;
    private final SystemRuleService ruleService;
    private final MediaStorageService mediaStorageService;
    private final PasswordEncoder passwordEncoder;

    @PersistenceContext
    private EntityManager entityManager;

    public AdminController(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserPhotoRepository photoRepository,
            ModerationReportRepository reportRepository,
            SubscriptionRepository subscriptionRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            FaceVerificationLogRepository faceLogRepository,
            MessageRepository messageRepository,
            ChatMessageStore messageStore,
            ConversationRepository conversationRepository,
            AdminAuditLogRepository auditLogRepository,
            SystemAnnouncementRepository announcementRepository,
            RedisCooldownAndPresenceService redisService,
            SystemRuleService ruleService,
            MediaStorageService mediaStorageService,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.photoRepository = photoRepository;
        this.reportRepository = reportRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.faceLogRepository = faceLogRepository;
        this.messageRepository = messageRepository;
        this.messageStore = messageStore;
        this.conversationRepository = conversationRepository;
        this.auditLogRepository = auditLogRepository;
        this.announcementRepository = announcementRepository;
        this.redisService = redisService;
        this.ruleService = ruleService;
        this.mediaStorageService = mediaStorageService;
        this.passwordEncoder = passwordEncoder;
    }

    private void recordAudit(AuthUserPrincipal principal, String actionType, String targetType, Object targetId, String summary) {
        if (principal == null) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthUserPrincipal p) {
                principal = p;
            }
        }
        AdminAuditLog log = new AdminAuditLog();
        log.setAdminId(principal != null ? principal.userId() : null);
        log.setAdminEmail(principal != null && principal.email() != null ? principal.email() : "system");
        log.setActionType(actionType);
        log.setTargetType(targetType);
        log.setTargetId(targetId != null ? String.valueOf(targetId) : null);
        log.setSummary(summary.length() > 495 ? summary.substring(0, 495) : summary);
        auditLogRepository.save(log);
        redisService.evictAdminDashboard();
    }

    @GetMapping("/dashboard")
    @Transactional(readOnly = true)
    public Map<String, Object> getDashboard() {
        Map<String, Object> cachedDashboard = redisService.getCachedAdminDashboard();
        if (cachedDashboard != null && !cachedDashboard.isEmpty()) {
            return cachedDashboard;
        }
        LocalDateTime now = LocalDateTime.now();
        long totalMembers = userRepository.countByRoleNot("ADMIN");
        long vipMembers = userRepository.countActiveMembersWithVip(now);
        long bannedMembers = userRepository.countByRoleNotAndStatus("ADMIN", "BANNED");
        long newToday = userRepository.countByRoleNotAndCreatedAtAfter("ADMIN", now.minusHours(24));
        long onlineNow = userRepository.countByRoleNotAndLastOnlineAtAfter("ADMIN", now.minusMinutes(15));
        long verifiedProfiles = profileRepository.countByFaceVerifiedTrue();
        long totalPhotos = photoRepository.count();
        long riskMessages = messageStore.countRisky();
        long totalMessages = messageStore.countAll();
        long activeAnnouncements = announcementRepository.findByActiveTrueOrderByCreatedAtDesc().size();

        BigDecimal totalRevenueUsd = subscriptionRepository.sumTotalRevenueUsd();
        if (totalRevenueUsd == null) totalRevenueUsd = BigDecimal.ZERO;
        long totalSubscriptions = subscriptionRepository.count();

        long openReports = reportRepository.countByStatus("OPEN");
        var reports = reportRepository.findTop50ByOrderByCreatedAtDesc();
        var reportedIds = reports.stream().map(ModerationReport::getReportedUserId).collect(Collectors.toSet());
        Map<Long, UserProfile> profiles = reportedIds.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(reportedIds).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));
        List<Map<String, Object>> reportList = reports.stream().map(r -> {
            UserProfile rp = profiles.get(r.getReportedUserId());
            User reported = rp != null ? rp.getUser() : null;
            Map<String, Object> item = new HashMap<>();
            item.put("id", r.getId());
            item.put("category", r.getCategory());
            item.put("details", r.getDetails());
            item.put("status", r.getStatus());
            item.put("createdAt", r.getCreatedAt());
            item.put("reportedUserId", r.getReportedUserId());
            item.put("reportedUsername", rp != null ? rp.getUsername() : "unknown");
            item.put("reportedNickname", rp != null ? rp.getNickname() : "Unknown");
            item.put("reportedUserStatus", reported != null ? reported.getStatus() : "UNKNOWN");
            return item;
        }).toList();

        List<Map<String, Object>> cityBreakdown = queryTopDistribution(
                "SELECT p.city, COUNT(p) FROM UserProfile p JOIN p.user u WHERE u.role <> 'ADMIN' GROUP BY p.city ORDER BY COUNT(p) DESC",
                6, "Unknown");
        List<Map<String, Object>> genderBreakdown = queryTopDistribution(
                "SELECT p.gender, COUNT(p) FROM UserProfile p JOIN p.user u WHERE u.role <> 'ADMIN' GROUP BY p.gender ORDER BY COUNT(p) DESC",
                4, "Unknown");
        List<Map<String, Object>> countryBreakdown = queryTopDistribution(
                "SELECT p.hometownCity, COUNT(p) FROM UserProfile p JOIN p.user u WHERE u.role <> 'ADMIN' GROUP BY p.hometownCity ORDER BY COUNT(p) DESC",
                6, "未填写");

        // Real 7-day trend (registrations via bounded date query + recent messages)
        LocalDate today = LocalDate.now();
        Map<LocalDate, Long> regByDay = new LinkedHashMap<>();
        Map<LocalDate, Long> msgByDay = new LinkedHashMap<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            regByDay.put(d, 0L);
            msgByDay.put(d, 0L);
        }
        LocalDateTime sevenDaysAgo = today.minusDays(6).atStartOfDay();
        List<LocalDateTime> recentRegTimestamps = entityManager.createQuery(
                        "SELECT u.createdAt FROM User u WHERE u.role <> 'ADMIN' AND u.createdAt >= :since",
                        LocalDateTime.class)
                .setParameter("since", sevenDaysAgo)
                .getResultList();
        for (LocalDateTime createdAt : recentRegTimestamps) {
            if (createdAt != null) {
                regByDay.computeIfPresent(createdAt.toLocalDate(), (k, v) -> v + 1);
            }
        }
        for (Message m : messageStore.findTop100Recent()) {
            LocalDate created = m.getCreatedAt() != null ? m.getCreatedAt().toLocalDate() : null;
            if (created != null && msgByDay.containsKey(created)) {
                msgByDay.computeIfPresent(created, (k, v) -> v + 1);
            }
        }
        List<Map<String, Object>> trend7d = new ArrayList<>();
        for (LocalDate d : regByDay.keySet()) {
            trend7d.add(Map.of(
                    "date", d.toString().substring(5),
                    "registrations", regByDay.get(d),
                    "messages", msgByDay.get(d)
            ));
        }

        // System health metrics
        Runtime rt = Runtime.getRuntime();
        long heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long heapMaxMb = rt.maxMemory() / (1024 * 1024);
        long uptimeMin = ManagementFactory.getRuntimeMXBean().getUptime() / 60000;

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("totalMembers", totalMembers);
        metrics.put("newToday", newToday);
        metrics.put("onlineNow", onlineNow);
        metrics.put("vipMembers", vipMembers);
        metrics.put("bannedMembers", bannedMembers);
        metrics.put("verifiedProfiles", verifiedProfiles);
        metrics.put("totalPhotos", totalPhotos);
        metrics.put("totalMessages", totalMessages);
        metrics.put("riskMessages", riskMessages);
        metrics.put("openReports", openReports);
        metrics.put("activeAnnouncements", activeAnnouncements);
        metrics.put("totalSubscriptions", totalSubscriptions);
        metrics.put("totalRevenueUsd", totalRevenueUsd);
        metrics.put("cooldownHits", redisService.getMetric("cooldown_hits", 42));
        metrics.put("zaloInterceptions", redisService.getMetric("zalo_interceptions", 19));
        metrics.put("scamWarnings", redisService.getMetric("scam_warnings", 7));
        metrics.put("paywallConversions", redisService.getMetric("paywall_conversions", 15));

        Map<String, Object> rules = currentRules();

        Map<String, Object> systemHealth = Map.of(
                "heapUsedMb", heapUsedMb,
                "heapMaxMb", heapMaxMb,
                "cpuCores", rt.availableProcessors(),
                "uptimeMinutes", uptimeMin,
                "conversations", conversationRepository.count(),
                "auditLogs", auditLogRepository.count()
        );

        Map<String, Object> payload = Map.of(
                "metrics", metrics,
                "rules", rules,
                "distributions", Map.of(
                        "cities", cityBreakdown,
                        "genders", genderBreakdown,
                        "countries", countryBreakdown
                ),
                "trend7d", trend7d,
                "systemHealth", systemHealth,
                "reports", reportList
        );
        redisService.cacheAdminDashboard(payload);
        return payload;
    }

    private List<Map<String, Object>> queryTopDistribution(String jpql, int limit, String fallbackLabel) {
        List<Object[]> rows = entityManager.createQuery(jpql, Object[].class)
                .setMaxResults(limit)
                .getResultList();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] row : rows) {
            String label = row[0] == null || String.valueOf(row[0]).isBlank()
                    ? fallbackLabel
                    : String.valueOf(row[0]).trim();
            long count = row[1] instanceof Number n ? n.longValue() : 0L;
            out.add(Map.of("label", label, "count", count));
        }
        return out;
    }

    private List<Map<String, Object>> aggregateTop(List<String> values, int limit) {
        Map<String, Long> counts = new HashMap<>();
        for (String v : values) {
            String key = (v == null || v.isBlank()) ? "未知" : v.trim();
            counts.merge(key, 1L, Long::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
                .limit(limit)
                .map(e -> Map.<String, Object>of("label", e.getKey(), "count", e.getValue()))
                .toList();
    }

    // ==================== MEMBER CRM ====================

    @GetMapping("/users")
    @Transactional(readOnly = true)
    public Map<String, Object> listUsers(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "ALL") String tier,
            @RequestParam(defaultValue = "ALL") String verified,
            @RequestParam(defaultValue = "ALL") String gender,
            @RequestParam(defaultValue = "ALL") String city,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        LocalDateTime now = LocalDateTime.now();

        Specification<UserProfile> spec = (root, query, cb) -> {
            Join<UserProfile, User> userJoin = root.join("user");
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.notEqual(userJoin.get("role"), "ADMIN"));

            if (keyword != null && !keyword.isBlank()) {
                String kw = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(userJoin.get("email")), kw),
                        cb.like(cb.lower(root.get("username")), kw),
                        cb.like(cb.lower(root.get("nickname")), kw),
                        cb.like(cb.lower(root.get("city")), kw),
                        cb.like(cb.lower(root.get("hometownCity")), kw)
                ));
            }
            if ("ACTIVE".equalsIgnoreCase(status) || "BANNED".equalsIgnoreCase(status)) {
                predicates.add(cb.equal(userJoin.get("status"), status.toUpperCase(Locale.ROOT)));
            }
            if ("MALE".equalsIgnoreCase(gender) || "FEMALE".equalsIgnoreCase(gender)) {
                predicates.add(cb.equal(root.get("gender"), gender.toUpperCase(Locale.ROOT)));
            }
            if (city != null && !city.isBlank() && !"ALL".equalsIgnoreCase(city)) {
                predicates.add(cb.equal(root.get("city"), city.trim()));
            }
            if ("VIP".equalsIgnoreCase(tier)) {
                predicates.add(cb.and(
                        userJoin.get("tier").in("VIP", "TRIAL"),
                        cb.or(cb.isNull(userJoin.get("vipExpiresAt")), cb.greaterThan(userJoin.get("vipExpiresAt"), now))
                ));
            } else if ("FREE".equalsIgnoreCase(tier)) {
                predicates.add(cb.or(
                        cb.equal(userJoin.get("tier"), "FREE"),
                        cb.and(cb.isNotNull(userJoin.get("vipExpiresAt")), cb.lessThanOrEqualTo(userJoin.get("vipExpiresAt"), now))
                ));
            }
            if ("VERIFIED".equalsIgnoreCase(verified)) {
                predicates.add(cb.isTrue(root.get("faceVerified")));
            } else if ("UNVERIFIED".equalsIgnoreCase(verified)) {
                predicates.add(cb.isFalse(root.get("faceVerified")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<UserProfile> result = profileRepository.findAll(
                spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "userId")));

        List<Map<String, Object>> rows = result.getContent().stream().map(this::toUserSummaryMap).toList();

        return Map.of(
                "content", rows,
                "page", result.getNumber(),
                "size", result.getSize(),
                "totalElements", result.getTotalElements(),
                "totalPages", result.getTotalPages()
        );
    }

    @PostMapping("/users")
    @Transactional
    public Map<String, Object> createMember(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        String email = stringVal(body.get("email")).toLowerCase(Locale.ROOT);
        String username = stringVal(body.get("username"));
        String nickname = stringVal(body.get("nickname"));
        String password = stringVal(body.get("password"));
        if (email.isBlank() || !email.contains("@")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "请输入有效邮箱");
        }
        if (username.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", "请输入唯一用户名");
        }
        if (password.length() < 6) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", "密码长度至少 6 位");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "该邮箱已被注册");
        }
        if (profileRepository.existsByUsernameIgnoreCase(username)) {
            throw new BusinessException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "该用户名已被占用");
        }

        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole("USER");
        user.setStatus("ACTIVE");
        boolean grantVip = Boolean.TRUE.equals(body.get("isVip"));
        user.setTier(grantVip ? "VIP" : "FREE");
        if (grantVip) user.setVipExpiresAt(LocalDateTime.now().plusDays(30));
        user = userRepository.save(user);

        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setUsername(username);
        profile.setNickname(nickname.isBlank() ? username : nickname);
        LocalDate dob = LocalDate.of(1996, 5, 20);
        String birthStr = stringVal(body.get("birthDate"));
        if (!birthStr.isBlank()) {
            try { dob = LocalDate.parse(birthStr); } catch (Exception ignored) {}
        }
        profile.setBirthDate(dob);
        String gender = stringVal(body.get("gender")).toUpperCase(Locale.ROOT);
        profile.setGender("FEMALE".equals(gender) ? "FEMALE" : "MALE");
        profile.setSeeking("FEMALE".equals(profile.getGender()) ? "MALE" : "FEMALE");
        profile.setSeekingCity("ALL");
        String identityTag = stringVal(body.get("identityTag")).toUpperCase(Locale.ROOT);
        profile.setIdentityTag(identityTag.isBlank() ? "LOCAL" : identityTag);
        String city = stringVal(body.get("city"));
        profile.setCity(city.isBlank() ? "Ho Chi Minh City" : city);
        profile.setDistrict("District 1");
        String hometown = stringVal(body.get("hometownCity"));
        profile.setHometownCity(hometown.isBlank() ? ("LOCAL".equals(profile.getIdentityTag()) ? "越南" : "中国") : hometown);
        profile.setBio(stringVal(body.get("bio")));
        profile.setLanguages("vi,en");
        profile.setFaceVerified(Boolean.TRUE.equals(body.get("faceVerified")));
        profileRepository.save(profile);

        recordAudit(principal, "CREATE_USER", "USER", user.getId(), "后台手动新建会员 " + profile.getNickname() + " (" + email + ")");
        return toUserSummaryMap(profile);
    }

    @PutMapping("/users/{userId}")
    @Transactional
    public Map<String, Object> editMemberProfile(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId,
            @RequestBody Map<String, Object> body) {
        UserProfile profile = profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "会员不存在"));
        if ("ADMIN".equalsIgnoreCase(profile.getUser().getRole())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "管理员资料不可在此修改");
        }
        if (body.containsKey("nickname") && !stringVal(body.get("nickname")).isBlank()) {
            profile.setNickname(stringVal(body.get("nickname")));
        }
        if (body.containsKey("city") && !stringVal(body.get("city")).isBlank()) {
            profile.setCity(stringVal(body.get("city")));
        }
        if (body.containsKey("district")) profile.setDistrict(stringVal(body.get("district")));
        if (body.containsKey("hometownCity")) profile.setHometownCity(stringVal(body.get("hometownCity")));
        if (body.containsKey("gender")) {
            String g = stringVal(body.get("gender")).toUpperCase(Locale.ROOT);
            if ("MALE".equals(g) || "FEMALE".equals(g)) profile.setGender(g);
        }
        if (body.containsKey("seeking")) {
            String s = stringVal(body.get("seeking")).toUpperCase(Locale.ROOT);
            if (List.of("MALE", "FEMALE", "ALL").contains(s)) profile.setSeeking(s);
        }
        if (body.containsKey("identityTag") && !stringVal(body.get("identityTag")).isBlank()) {
            profile.setIdentityTag(stringVal(body.get("identityTag")).toUpperCase(Locale.ROOT));
        }
        if (body.containsKey("occupation")) profile.setOccupation(stringVal(body.get("occupation")));
        if (body.containsKey("bio")) profile.setBio(stringVal(body.get("bio")));
        profileRepository.save(profile);

        recordAudit(principal, "EDIT_USER_PROFILE", "USER", userId, "修改会员 #" + userId + " (" + profile.getNickname() + ") 的基础资料");
        return getUserDetail(userId);
    }

    @PostMapping("/users/batch")
    @Transactional
    public Map<String, Object> batchUserAction(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        String action = stringVal(body.get("action")).toUpperCase(Locale.ROOT);
        Object rawIds = body.get("userIds");
        if (!(rawIds instanceof List<?> idList) || idList.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_SELECTION", "请先勾选至少一个会员");
        }
        List<Long> ids = idList.stream()
                .map(o -> Long.valueOf(String.valueOf(o)))
                .distinct()
                .toList();
        int affected = 0;
        for (Long uid : ids) {
            User target = userRepository.findById(uid).orElse(null);
            if (target == null || "ADMIN".equalsIgnoreCase(target.getRole())) continue;
            switch (action) {
                case "BAN" -> {
                    target.setStatus("BANNED");
                    userRepository.save(target);
                    redisService.evictAuthUser(uid);
                    affected++;
                }
                case "UNBAN" -> {
                    target.setStatus("ACTIVE");
                    userRepository.save(target);
                    redisService.evictAuthUser(uid);
                    affected++;
                }
                case "GRANT_VIP_30" -> {
                    LocalDateTime base = target.isActiveVip() && target.getVipExpiresAt() != null
                            ? target.getVipExpiresAt() : LocalDateTime.now();
                    target.setTier("VIP");
                    target.setVipExpiresAt(base.plusDays(30));
                    userRepository.save(target);
                    affected++;
                }
                case "DELETE" -> {
                    cascadeDeleteUser(uid, target);
                    redisService.evictAuthUser(uid);
                    affected++;
                }
                default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ACTION", "不支持的批量操作");
            }
        }
        recordAudit(principal, "BATCH_" + action, "USER", ids.size() + " users", "批量执行 " + action + "，成功影响 " + affected + " 个会员");
        return Map.of("action", action, "affected", affected);
    }

    @GetMapping("/users/{userId}")
    @Transactional(readOnly = true)
    public Map<String, Object> getUserDetail(@PathVariable Long userId) {
        UserProfile profile = profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "会员不存在"));
        User u = profile.getUser();
        Map<String, Object> detail = toUserSummaryMap(profile);
        detail.put("bio", profile.getBio());
        detail.put("district", profile.getDistrict());
        detail.put("occupation", profile.getOccupation());
        detail.put("education", profile.getEducation());
        detail.put("heightCm", profile.getHeightCm());
        detail.put("weightKg", profile.getWeightKg());
        detail.put("seeking", profile.getSeeking());
        detail.put("seekingCity", profile.getSeekingCity());
        detail.put("languages", profile.getLanguages());
        detail.put("phoneVn", u.getPhoneVn());
        detail.put("isBoosted", isUserBoosted(u));
        detail.put("boostExpiresAt", u.getBoostExpiresAt());
        detail.put("sentMessagesCount", messageStore.countBySenderId(userId));

        List<Map<String, Object>> photos = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(userId)
                .stream()
                .map(ph -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", ph.getId());
                    m.put("url", ph.getUrl());
                    m.put("mediaType", ph.getMediaType());
                    m.put("primaryPhoto", ph.isPrimaryPhoto());
                    m.put("moderationStatus", ph.getModerationStatus());
                    m.put("createdAt", ph.getCreatedAt());
                    return m;
                }).toList();
        detail.put("photos", photos);

        List<Map<String, Object>> faceLogs = faceLogRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .limit(5)
                .map(l -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", l.getId());
                    m.put("selfieUrl", l.getSelfieUrl());
                    m.put("livenessScore", l.getLivenessScore());
                    m.put("similarityScore", l.getSimilarityScore());
                    m.put("passed", l.isPassed());
                    m.put("createdAt", l.getCreatedAt());
                    return m;
                }).toList();
        detail.put("faceLogs", faceLogs);
        return detail;
    }

    private Map<String, Object> toUserSummaryMap(UserProfile p) {
        User u = p.getUser();
        Map<String, Object> item = new HashMap<>();
        item.put("id", u.getId());
        item.put("email", u.getEmail());
        item.put("username", p.getUsername());
        item.put("nickname", p.getNickname());
        item.put("avatarUrl", p.getAvatarUrl());
        item.put("gender", p.getGender());
        item.put("identityTag", p.getIdentityTag());
        item.put("city", p.getCity());
        item.put("hometownCity", p.getHometownCity());
        item.put("tier", u.getTier());
        item.put("isVip", u.isActiveVip());
        item.put("isBoosted", isUserBoosted(u));
        item.put("vipExpiresAt", u.getVipExpiresAt());
        item.put("status", u.getStatus());
        item.put("faceVerified", p.isFaceVerified());
        item.put("phoneVerified", u.isPhoneVerified());
        item.put("createdAt", u.getCreatedAt());
        item.put("lastOnlineAt", u.getLastOnlineAt());
        return item;
    }

    // ==================== MEDIA & PHOTO/VIDEO MODERATION ====================

    @GetMapping("/media")
    @Transactional(readOnly = true)
    public Map<String, Object> listMedia(
            @RequestParam(defaultValue = "ALL") String mediaType,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(48, Math.max(1, size));

        List<UserPhoto> all = photoRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        List<UserPhoto> filtered = all.stream()
                .filter(p -> "ALL".equalsIgnoreCase(mediaType) || mediaType.equalsIgnoreCase(p.getMediaType()))
                .filter(p -> "ALL".equalsIgnoreCase(status) || status.equalsIgnoreCase(p.getModerationStatus()))
                .toList();

        int from = Math.min(safePage * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        List<UserPhoto> slice = filtered.subList(from, to);

        Set<Long> userIds = slice.stream().map(UserPhoto::getUserId).collect(Collectors.toSet());
        Map<Long, UserProfile> profiles = userIds.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(userIds).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));

        List<Map<String, Object>> items = slice.stream().map(ph -> {
            UserProfile up = profiles.get(ph.getUserId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", ph.getId());
            row.put("userId", ph.getUserId());
            row.put("nickname", up != null ? up.getNickname() : "未知用户");
            row.put("username", up != null ? up.getUsername() : "-");
            row.put("email", up != null && up.getUser() != null ? up.getUser().getEmail() : "-");
            row.put("url", ph.getUrl());
            row.put("mediaType", ph.getMediaType());
            row.put("posterUrl", ph.getPosterUrl());
            row.put("primaryPhoto", ph.isPrimaryPhoto());
            row.put("moderationStatus", ph.getModerationStatus());
            row.put("createdAt", ph.getCreatedAt());
            return row;
        }).toList();

        int totalPages = (int) Math.ceil((double) filtered.size() / safeSize);
        return Map.of(
                "content", items,
                "page", safePage,
                "size", safeSize,
                "totalElements", filtered.size(),
                "totalPages", totalPages
        );
    }

    @PostMapping("/media/{photoId}/moderate")
    @Transactional
    public Map<String, Object> moderateMedia(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long photoId,
            @RequestBody Map<String, String> body) {
        UserPhoto photo = photoRepository.findById(photoId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "媒体记录不存在"));
        String nextStatus = body != null && body.get("status") != null
                ? body.get("status").trim().toUpperCase(Locale.ROOT)
                : "APPROVED";
        if (!List.of("APPROVED", "REJECTED", "PENDING").contains(nextStatus)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "不支持的审核状态");
        }
        photo.setModerationStatus(nextStatus);
        photoRepository.save(photo);
        recordAudit(principal, "MODERATE_MEDIA", "PHOTO", photoId, "将媒体 #" + photoId + " 状态设为 " + nextStatus);
        return Map.of("photoId", photo.getId(), "moderationStatus", photo.getModerationStatus());
    }

    @DeleteMapping("/media/{photoId}")
    @Transactional
    public Map<String, Object> deleteMedia(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long photoId) {
        UserPhoto photo = photoRepository.findById(photoId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "媒体记录不存在"));
        Long ownerId = photo.getUserId();
        boolean wasPrimary = photo.isPrimaryPhoto();
        String oldUrl = photo.getUrl();
        photoRepository.delete(photo);
        photoRepository.flush();
        mediaStorageService.deleteManagedMedia(oldUrl);

        if (wasPrimary) {
            profileRepository.findById(ownerId).ifPresent(profile -> {
                List<UserPhoto> remaining = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(ownerId);
                if (!remaining.isEmpty()) {
                    UserPhoto nextPrimary = remaining.get(0);
                    nextPrimary.setPrimaryPhoto(true);
                    photoRepository.save(nextPrimary);
                    profile.setAvatarUrl(nextPrimary.getUrl());
                } else {
                    profile.setAvatarUrl(null);
                }
                profile.setFaceVerified(false);
                profileRepository.save(profile);
                redisService.evictFaceVerified(ownerId);
            });
        }
        recordAudit(principal, "DELETE_MEDIA", "PHOTO", photoId, "下架并删除用户 #" + ownerId + " 的媒体 #" + photoId);
        return Map.of("deletedPhotoId", photoId);
    }

    // ==================== BIOMETRIC VERIFICATION LOGS ====================

    @GetMapping("/verifications")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listVerificationLogs() {
        List<FaceVerificationLog> logs = faceLogRepository.findTop100ByOrderByCreatedAtDesc();
        Set<Long> userIds = logs.stream().map(FaceVerificationLog::getUserId).collect(Collectors.toSet());
        Map<Long, UserProfile> profiles = userIds.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(userIds).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));

        return logs.stream().map(log -> {
            UserProfile up = profiles.get(log.getUserId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", log.getId());
            row.put("userId", log.getUserId());
            row.put("nickname", up != null ? up.getNickname() : "未知用户");
            row.put("username", up != null ? up.getUsername() : "-");
            row.put("currentFaceVerified", up != null && up.isFaceVerified());
            row.put("selfieUrl", log.getSelfieUrl());
            row.put("primaryPhotoUrl", log.getPrimaryPhotoUrl());
            row.put("livenessScore", log.getLivenessScore());
            row.put("similarityScore", log.getSimilarityScore());
            row.put("passed", log.isPassed());
            row.put("provider", log.getProvider());
            row.put("createdAt", log.getCreatedAt());
            return row;
        }).toList();
    }

    // ==================== RISKY CHAT AUDIT & FULL CONVERSATION VIEWER ====================

    @GetMapping("/risk-messages")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRiskMessages(
            @RequestParam(defaultValue = "RISK_ONLY") String scope,
            @RequestParam(required = false) String keyword) {
        List<Message> source = "ALL".equalsIgnoreCase(scope)
                ? messageStore.findTop100Recent()
                : messageStore.findTop100Risky();

        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim().toLowerCase(Locale.ROOT);
            source = source.stream()
                    .filter(m -> (m.getContent() != null && m.getContent().toLowerCase(Locale.ROOT).contains(kw))
                            || (m.getRiskFlag() != null && m.getRiskFlag().toLowerCase(Locale.ROOT).contains(kw)))
                    .toList();
        }

        Set<Long> uids = new HashSet<>();
        for (Message m : source) {
            uids.add(m.getSenderId());
            uids.add(m.getReceiverId());
        }
        Map<Long, UserProfile> profiles = uids.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(uids).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));

        return source.stream().map(m -> {
            UserProfile sender = profiles.get(m.getSenderId());
            UserProfile receiver = profiles.get(m.getReceiverId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", m.getId());
            row.put("conversationId", m.getConversationId());
            row.put("senderId", m.getSenderId());
            row.put("senderNickname", sender != null ? sender.getNickname() : ("#" + m.getSenderId()));
            row.put("senderUsername", sender != null ? sender.getUsername() : "-");
            row.put("senderStatus", sender != null && sender.getUser() != null ? sender.getUser().getStatus() : "UNKNOWN");
            row.put("receiverId", m.getReceiverId());
            row.put("receiverNickname", receiver != null ? receiver.getNickname() : ("#" + m.getReceiverId()));
            row.put("content", m.getContent());
            row.put("mediaUrl", m.getMediaUrl());
            row.put("riskFlag", m.getRiskFlag());
            row.put("createdAt", m.getCreatedAt());
            return row;
        }).toList();
    }

    @GetMapping("/conversations/{conversationId}/messages")
    @Transactional(readOnly = true)
    public Map<String, Object> inspectConversation(@PathVariable Long conversationId) {
        Conversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "会话不存在"));
        List<Message> msgs = messageStore.findAllByConversationAsc(conversationId);
        Map<Long, UserProfile> profiles = profileRepository.findByUserIdIn(List.of(conv.getUserAId(), conv.getUserBId()))
                .stream().collect(Collectors.toMap(UserProfile::getUserId, p -> p));
        UserProfile pA = profiles.get(conv.getUserAId());
        UserProfile pB = profiles.get(conv.getUserBId());

        List<Map<String, Object>> msgList = msgs.stream().map(m -> {
            UserProfile s = profiles.get(m.getSenderId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", m.getId());
            row.put("senderId", m.getSenderId());
            row.put("senderNickname", s != null ? s.getNickname() : ("#" + m.getSenderId()));
            row.put("content", m.getContent());
            row.put("mediaUrl", m.getMediaUrl());
            row.put("riskFlag", m.getRiskFlag());
            row.put("createdAt", m.getCreatedAt());
            return row;
        }).toList();

        return Map.of(
                "conversationId", conv.getId(),
                "userA", pA != null ? pA.getNickname() : ("#" + conv.getUserAId()),
                "userB", pB != null ? pB.getNickname() : ("#" + conv.getUserBId()),
                "mutualRounds", conv.getMutualRounds(),
                "hasRiskWarning", conv.isHasRiskWarning(),
                "messages", msgList
        );
    }

    @DeleteMapping("/messages/{messageId}")
    @Transactional
    public Map<String, Object> deleteRiskMessage(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long messageId) {
        Message msg = messageStore.findById(messageId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "消息不存在"));
        messageStore.deleteById(messageId);
        recordAudit(principal, "DELETE_MESSAGE", "MESSAGE", messageId, "删除用户 #" + msg.getSenderId() + " 的违规消息 #" + messageId);
        return Map.of("deletedMessageId", messageId);
    }

    @PostMapping("/chat/migrate-to-mongo")
    @Transactional
    public Map<String, Object> migrateMysqlMessagesToMongo(@AuthenticationPrincipal AuthUserPrincipal principal) {
        if (!(messageStore instanceof MongoChatMessageStore mongoStore)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "MONGO_NOT_ACTIVE",
                    "当前消息存储驱动为 " + messageStore.driverName() + "，请先配置 app.chat.message-store=mongodb 后再执行迁移");
        }
        List<Message> mysqlMessages = messageRepository.findAll();
        long maxId = 0L;
        for (Message msg : mysqlMessages) {
            mongoStore.save(msg);
            if (msg.getId() != null && msg.getId() > maxId) maxId = msg.getId();
        }
        mongoStore.advanceSequenceAtLeast(maxId);
        recordAudit(principal, "MIGRATE_MESSAGES_MONGO", "SYSTEM", "chat_messages",
                "已从 MySQL 幂等迁移 " + mysqlMessages.size() + " 条历史消息到 MongoDB (maxId=" + maxId + ")");
        return Map.of("driver", mongoStore.driverName(), "migrated", mysqlMessages.size(), "maxId", maxId);
    }

    // ==================== ANNOUNCEMENTS & OFFICIAL BROADCAST ====================

    @GetMapping("/announcements")
    @Transactional(readOnly = true)
    public List<SystemAnnouncement> listAnnouncements() {
        return announcementRepository.findAllByOrderByCreatedAtDesc();
    }

    @PostMapping("/announcements")
    @Transactional
    public SystemAnnouncement createAnnouncement(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        String title = stringVal(body.get("title"));
        String content = stringVal(body.get("content"));
        String level = stringVal(body.get("level")).toUpperCase(Locale.ROOT);
        if (title.isBlank() || content.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ANNOUNCEMENT", "公告标题和内容不能为空");
        }
        SystemAnnouncement ann = new SystemAnnouncement();
        ann.setTitle(title);
        ann.setContent(content);
        ann.setLevel(List.of("INFO", "WARNING", "PROMO").contains(level) ? level : "INFO");
        ann.setActive(body.get("active") == null || Boolean.TRUE.equals(body.get("active")));
        ann.setCreatedBy(principal != null ? principal.email() : "admin");
        ann.setUpdatedAt(LocalDateTime.now());
        ann = announcementRepository.save(ann);
        recordAudit(principal, "CREATE_ANNOUNCEMENT", "ANNOUNCEMENT", ann.getId(), "发布全站公告：" + title);
        return ann;
    }

    @PutMapping("/announcements/{id}")
    @Transactional
    public SystemAnnouncement updateAnnouncement(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, Object> body) {
        SystemAnnouncement ann = announcementRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "ANNOUNCEMENT_NOT_FOUND", "公告不存在"));
        if (body.containsKey("title") && !stringVal(body.get("title")).isBlank()) ann.setTitle(stringVal(body.get("title")));
        if (body.containsKey("content") && !stringVal(body.get("content")).isBlank()) ann.setContent(stringVal(body.get("content")));
        if (body.containsKey("level")) {
            String lv = stringVal(body.get("level")).toUpperCase(Locale.ROOT);
            if (List.of("INFO", "WARNING", "PROMO").contains(lv)) ann.setLevel(lv);
        }
        if (body.containsKey("active")) ann.setActive(Boolean.TRUE.equals(body.get("active")));
        ann.setUpdatedAt(LocalDateTime.now());
        ann = announcementRepository.save(ann);
        recordAudit(principal, "UPDATE_ANNOUNCEMENT", "ANNOUNCEMENT", id, "更新公告 #" + id + "（状态 active=" + ann.isActive() + "）");
        return ann;
    }

    @DeleteMapping("/announcements/{id}")
    @Transactional
    public Map<String, Object> deleteAnnouncement(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long id) {
        SystemAnnouncement ann = announcementRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "ANNOUNCEMENT_NOT_FOUND", "公告不存在"));
        announcementRepository.delete(ann);
        recordAudit(principal, "DELETE_ANNOUNCEMENT", "ANNOUNCEMENT", id, "删除公告：" + ann.getTitle());
        return Map.of("deletedId", id);
    }

    @PostMapping("/broadcast-message")
    @Transactional
    public Map<String, Object> broadcastOfficialMessage(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        String content = stringVal(body.get("content"));
        String audience = stringVal(body.get("audience")).toUpperCase(Locale.ROOT);
        String cityFilter = stringVal(body.get("city"));
        Long singleUserId = body.get("targetUserId") != null && !String.valueOf(body.get("targetUserId")).isBlank()
                ? Long.valueOf(String.valueOf(body.get("targetUserId")))
                : null;
        if (content.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_CONTENT", "通知内容不能为空");
        }
        Long senderId = principal.userId();

        List<UserProfile> targets = profileRepository.findAll().stream()
                .filter(p -> p.getUser() != null
                        && !"ADMIN".equalsIgnoreCase(p.getUser().getRole())
                        && "ACTIVE".equalsIgnoreCase(p.getUser().getStatus()))
                .filter(p -> {
                    if ("SINGLE".equals(audience)) return singleUserId != null && singleUserId.equals(p.getUserId());
                    if ("VIP".equals(audience)) return p.getUser().isActiveVip();
                    if ("FREE".equals(audience)) return !p.getUser().isActiveVip();
                    if ("CITY".equals(audience)) return !cityFilter.isBlank() && cityFilter.equalsIgnoreCase(p.getCity());
                    return true;
                })
                .toList();

        int delivered = 0;
        LocalDateTime now = LocalDateTime.now();
        String prefixed = "【官方通知】" + content;
        for (UserProfile tp : targets) {
            Long receiverId = tp.getUserId();
            if (senderId.equals(receiverId)) continue;
            Long userA = Math.min(senderId, receiverId);
            Long userB = Math.max(senderId, receiverId);
            Conversation conv = conversationRepository.findByUserAIdAndUserBId(userA, userB)
                    .orElseGet(() -> {
                        Conversation c = new Conversation();
                        c.setUserAId(userA);
                        c.setUserBId(userB);
                        c.setMutualRounds(0);
                        return conversationRepository.save(c);
                    });
            Message msg = new Message();
            msg.setConversationId(conv.getId());
            msg.setSenderId(senderId);
            msg.setReceiverId(receiverId);
            msg.setContent(prefixed);
            msg.setSenderWasVip(true);
            msg.setCreatedAt(now);
            messageStore.save(msg);

            conv.setLastMessagePreview(prefixed.length() > 280 ? prefixed.substring(0, 280) : prefixed);
            conv.setLastSenderId(senderId);
            conv.setLastSenderVip(true);
            conv.setLastMessageAt(now);
            conv.incrementUnreadFor(receiverId);
            conversationRepository.save(conv);
            delivered++;
        }

        recordAudit(principal, "BROADCAST_MESSAGE", "MESSAGE", audience,
                "向 [" + audience + "] 群发官方私信，触达 " + delivered + " 人：" + content);
        return Map.of("delivered", delivered, "audience", audience);
    }

    // ==================== ORDERS & PAYMENT TRANSACTIONS ====================

    @GetMapping("/subscriptions")
    @Transactional(readOnly = true)
    public Map<String, Object> listSubscriptions() {
        var subs = subscriptionRepository.findAllByOrderByCreatedAtDesc();
        var txns = paymentTransactionRepository.findTop100ByOrderByCreatedAtDesc();

        Set<Long> userIds = new HashSet<>();
        subs.forEach(s -> userIds.add(s.getUserId()));
        txns.forEach(t -> userIds.add(t.getUserId()));

        Map<Long, UserProfile> profiles = userIds.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(userIds).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));

        BigDecimal totalRevenueUsd = subs.stream()
                .map(Subscription::getAmountUsd)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Map<String, Object>> items = subs.stream().map(s -> {
            UserProfile p = profiles.get(s.getUserId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", s.getId());
            row.put("userId", s.getUserId());
            row.put("nickname", p != null ? p.getNickname() : "已注销用户");
            row.put("username", p != null ? p.getUsername() : "-");
            row.put("email", p != null && p.getUser() != null ? p.getUser().getEmail() : "-");
            row.put("planId", s.getPlanId());
            row.put("channel", s.getChannel());
            row.put("amountUsd", s.getAmountUsd());
            row.put("status", s.getStatus());
            row.put("startsAt", s.getStartsAt());
            row.put("endsAt", s.getEndsAt());
            row.put("createdAt", s.getCreatedAt());
            return row;
        }).toList();

        List<Map<String, Object>> transactions = txns.stream().map(t -> {
            UserProfile p = profiles.get(t.getUserId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", t.getId());
            row.put("externalEventId", t.getExternalEventId());
            row.put("userId", t.getUserId());
            row.put("nickname", p != null ? p.getNickname() : ("#" + t.getUserId()));
            row.put("email", p != null && p.getUser() != null ? p.getUser().getEmail() : "-");
            row.put("planId", t.getPlanId());
            row.put("channel", t.getChannel());
            row.put("amountUsd", t.getAmountUsd());
            row.put("currency", t.getCurrency());
            row.put("status", t.getStatus());
            row.put("createdAt", t.getCreatedAt());
            return row;
        }).toList();

        return Map.of(
                "totalRevenueUsd", totalRevenueUsd,
                "count", items.size(),
                "items", items,
                "transactions", transactions
        );
    }

    // ==================== AUDIT LOGS ====================

    @GetMapping("/audit-logs")
    @Transactional(readOnly = true)
    public List<AdminAuditLog> listAuditLogs(@RequestParam(required = false) String keyword) {
        List<AdminAuditLog> logs = auditLogRepository.findTop150ByOrderByCreatedAtDesc();
        if (keyword == null || keyword.isBlank()) return logs;
        String kw = keyword.trim().toLowerCase(Locale.ROOT);
        return logs.stream()
                .filter(l -> (l.getAdminEmail() != null && l.getAdminEmail().toLowerCase(Locale.ROOT).contains(kw))
                        || (l.getActionType() != null && l.getActionType().toLowerCase(Locale.ROOT).contains(kw))
                        || (l.getSummary() != null && l.getSummary().toLowerCase(Locale.ROOT).contains(kw)))
                .toList();
    }

    // ==================== RULES & ADMIN ACCOUNTS ====================

    @PutMapping("/rules")
    @Transactional
    public Map<String, Object> updateRules(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Boolean requireFaceVerification = body.containsKey("requireFaceVerification")
                ? Boolean.valueOf(String.valueOf(body.get("requireFaceVerification")))
                : null;
        Integer faceVerificationGraceHours = ruleNumber(
                body, "faceVerificationGraceHours", SystemRuleService.MAX_FACE_VERIFICATION_GRACE_HOURS);
        ruleService.updateExtendedRules(
                ruleNumber(body, "cooldownSeconds", SystemRuleService.MAX_COOLDOWN_SECONDS),
                ruleNumber(body, "maleCooldownSeconds", SystemRuleService.MAX_COOLDOWN_SECONDS),
                ruleNumber(body, "femaleCooldownSeconds", SystemRuleService.MAX_COOLDOWN_SECONDS),
                intVal(body.get("freeSafeRounds")),
                ruleNumber(body, "freeMaleMessageLimit", SystemRuleService.MAX_FREE_MESSAGES),
                ruleNumber(body, "freeFemaleMessageLimit", SystemRuleService.MAX_FREE_MESSAGES),
                intVal(body.get("freePhotoLimit")),
                intVal(body.get("vipPhotoLimit")),
                body.containsKey("customRiskKeywords") ? stringVal(body.get("customRiskKeywords")) : null,
                requireFaceVerification,
                faceVerificationGraceHours
        );
        Map<String, Object> rules = currentRules();
        recordAudit(principal, "UPDATE_RULES", "CONFIG", "system_configs",
                "每位联系人免费发信上限和间隔，男 " + rules.get("freeMaleMessageLimit") + " 条 / "
                        + rules.get("maleCooldownSeconds") + " 秒，女 " + rules.get("freeFemaleMessageLimit")
                        + " 条 / " + rules.get("femaleCooldownSeconds") + " 秒，防导流轮数 " + rules.get("freeSafeRounds")
                        + "，强制真人认证 " + (Boolean.TRUE.equals(rules.get("requireFaceVerification")) ? "开启" : "关闭")
                        + "（限时 " + rules.get("faceVerificationGraceHours") + " 小时）");
        return rules;
    }

    private Map<String, Object> currentRules() {
        Map<String, Object> rules = new HashMap<>();
        rules.put("cooldownSeconds", ruleService.getCooldownSeconds());
        rules.put("maleCooldownSeconds", ruleService.getCooldownSeconds("MALE"));
        rules.put("femaleCooldownSeconds", ruleService.getCooldownSeconds("FEMALE"));
        rules.put("freeFemaleMessageLimit", ruleService.getFreeFemaleMessageLimit());
        rules.put("freeSafeRounds", ruleService.getFreeSafeRounds());
        rules.put("freeMaleMessageLimit", ruleService.getFreeMaleMessageLimit());
        rules.put("freePhotoLimit", ruleService.getFreePhotoLimit());
        rules.put("vipPhotoLimit", ruleService.getVipPhotoLimit());
        rules.put("customRiskKeywords", ruleService.getCustomRiskKeywordsRaw());
        rules.put("requireFaceVerification", ruleService.isFaceVerificationRequired());
        rules.put("faceVerificationGraceHours", ruleService.getFaceVerificationGraceHours());
        return rules;
    }

    private static Integer ruleNumber(Map<String, Object> body, String key, int max) {
        if (!body.containsKey(key)) return null;
        Integer value = intVal(body.get(key));
        if (value == null || value < 0 || value > max) {
            String label = "faceVerificationGraceHours".equals(key)
                    ? "真人认证限时（小时）"
                    : (key.endsWith("Limit") ? "免费发信上限" : "发信间隔");
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE_RULE",
                    label + "必须是 0 到 " + max + " 之间的整数");
        }
        return value;
    }

    @GetMapping("/admins")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAdmins() {
        List<User> admins = userRepository.findByRoleOrderByCreatedAtDesc("ADMIN");
        Set<Long> ids = admins.stream().map(User::getId).collect(Collectors.toSet());
        Map<Long, UserProfile> profiles = ids.isEmpty() ? Map.of()
                : profileRepository.findByUserIdIn(ids).stream()
                    .collect(Collectors.toMap(UserProfile::getUserId, p -> p));
        return admins.stream().map(a -> {
            UserProfile p = profiles.get(a.getId());
            Map<String, Object> row = new HashMap<>();
            row.put("id", a.getId());
            row.put("email", a.getEmail());
            row.put("nickname", p != null ? p.getNickname() : "Admin");
            row.put("username", p != null ? p.getUsername() : "admin");
            row.put("status", a.getStatus());
            row.put("createdAt", a.getCreatedAt());
            row.put("lastOnlineAt", a.getLastOnlineAt());
            return row;
        }).toList();
    }

    @PostMapping("/admins")
    @Transactional
    public Map<String, Object> createAdmin(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, String> body) {
        String email = body != null && body.get("email") != null ? body.get("email").trim().toLowerCase(Locale.ROOT) : "";
        String password = body != null && body.get("password") != null ? body.get("password") : "";
        String nickname = body != null && body.get("nickname") != null ? body.get("nickname").trim() : "Ops Admin";
        if (email.isBlank() || !email.contains("@")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "请输入有效的管理员邮箱");
        }
        if (password.length() < 6) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", "管理员密码长度至少 6 位");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "该邮箱已被注册");
        }

        User admin = new User();
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole("ADMIN");
        admin.setStatus("ACTIVE");
        admin.setTier("VIP");
        admin = userRepository.save(admin);

        UserProfile profile = new UserProfile();
        profile.setUser(admin);
        String baseUsername = ("admin_" + email.substring(0, email.indexOf('@'))).replaceAll("[^a-zA-Z0-9_]", "");
        profile.setUsername(baseUsername + "_" + admin.getId());
        profile.setNickname(nickname.isBlank() ? "Ops Admin" : nickname);
        profile.setBirthDate(LocalDate.of(1990, 1, 1));
        profile.setGender("MALE");
        profile.setSeeking("ALL");
        profile.setSeekingCity("ALL");
        profile.setIdentityTag("EXPAT");
        profile.setCity("Ho Chi Minh City");
        profile.setHometownCity("中国");
        profile.setLanguages("zh,en,vi");
        profile.setBio("Platform Operations Administrator");
        profile.setFaceVerified(true);
        profileRepository.save(profile);

        recordAudit(principal, "CREATE_ADMIN", "ADMIN", admin.getId(), "新增子管理员 " + email + " (" + profile.getNickname() + ")");
        return Map.of("id", admin.getId(), "email", admin.getEmail(), "nickname", profile.getNickname());
    }

    @PostMapping("/admins/{adminId}/toggle-status")
    @Transactional
    public Map<String, Object> toggleAdminStatus(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long adminId) {
        if (principal != null && principal.userId().equals(adminId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SELF_ACTION_FORBIDDEN", "不能停用当前正在登录的管理员账号");
        }
        User target = userRepository.findById(adminId)
                .filter(u -> "ADMIN".equalsIgnoreCase(u.getRole()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "ADMIN_NOT_FOUND", "管理员账号不存在"));
        String nextStatus = "ACTIVE".equalsIgnoreCase(target.getStatus()) ? "BANNED" : "ACTIVE";
        target.setStatus(nextStatus);
        target.bumpTokenVersion();
        userRepository.save(target);
        redisService.evictAuthUser(adminId);
        recordAudit(principal, "TOGGLE_ADMIN_STATUS", "ADMIN", adminId, "将管理员 " + target.getEmail() + " 状态切换为 " + nextStatus);
        return Map.of("id", target.getId(), "status", target.getStatus());
    }

    @DeleteMapping("/admins/{adminId}")
    @Transactional
    public Map<String, Object> deleteAdmin(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long adminId) {
        if (principal != null && principal.userId().equals(adminId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SELF_ACTION_FORBIDDEN", "不能删除当前正在登录的管理员账号");
        }
        User target = userRepository.findById(adminId)
                .filter(u -> "ADMIN".equalsIgnoreCase(u.getRole()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "ADMIN_NOT_FOUND", "管理员账号不存在"));
        String email = target.getEmail();
        cascadeDeleteUser(adminId, target);
        redisService.evictAuthUser(adminId);
        recordAudit(principal, "DELETE_ADMIN", "ADMIN", adminId, "删除子管理员 " + email);
        return Map.of("deletedAdminId", adminId);
    }

    @PostMapping("/change-password")
    @Transactional
    public Map<String, Object> changeOwnPassword(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, String> body) {
        String currentPassword = body != null && body.get("currentPassword") != null ? body.get("currentPassword") : "";
        String newPassword = body != null && body.get("newPassword") != null ? body.get("newPassword") : "";
        if (newPassword.length() < 6) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", "新密码长度至少 6 位");
        }
        User admin = userRepository.findById(principal.userId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "管理员账号不存在"));
        if (!passwordEncoder.matches(currentPassword, admin.getPasswordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD", "当前密码不正确");
        }
        admin.setPasswordHash(passwordEncoder.encode(newPassword));
        admin.bumpTokenVersion();
        userRepository.save(admin);
        redisService.evictAuthUser(admin.getId());
        recordAudit(principal, "CHANGE_OWN_PASSWORD", "ADMIN", admin.getId(), "管理员修改了自身登录密码");
        return Map.of("updated", true);
    }

    // ==================== REPORT & USER GOVERNANCE ACTIONS ====================

    @PostMapping("/reports/{reportId}/resolve")
    @Transactional
    public Map<String, Object> resolveReport(
            @PathVariable Long reportId,
            @RequestBody Map<String, String> body) {
        return resolveReportWithAudit(null, reportId, body);
    }

    private Map<String, Object> resolveReportWithAudit(AuthUserPrincipal principal, Long reportId, Map<String, String> body) {
        ModerationReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "举报工单不存在"));
        String action = body.get("action");
        if (!"BAN".equalsIgnoreCase(action) && !"DISMISS".equalsIgnoreCase(action)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ACTION", "请选择封禁或驳回");
        }
        if (!"OPEN".equals(report.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "ALREADY_RESOLVED", "该举报已经处理");
        }
        if ("BAN".equalsIgnoreCase(action)) {
            User target = userRepository.findById(report.getReportedUserId()).orElse(null);
            if (target == null || "ADMIN".equalsIgnoreCase(target.getRole())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "该账号无法封禁");
            }
            target.setStatus("BANNED");
            redisService.evictAuthUser(target.getId());
            report.setStatus("RESOLVED_BANNED");
        } else {
            report.setStatus("DISMISSED");
        }
        reportRepository.save(report);
        recordAudit(principal, "RESOLVE_REPORT", "REPORT", reportId, "处理举报工单 #" + reportId + " → " + report.getStatus());
        return Map.of("reportId", report.getId(), "status", report.getStatus());
    }

    @PostMapping("/users/{userId}/ban")
    @Transactional
    public Map<String, Object> banUser(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        if ("ADMIN".equalsIgnoreCase(target.getRole())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "管理员账号不可封禁");
        }
        target.setStatus("BANNED");
        userRepository.save(target);
        redisService.evictAuthUser(userId);
        recordAudit(principal, "BAN_USER", "USER", userId, "封禁会员 #" + userId + " (" + target.getEmail() + ")");
        return Map.of("userId", target.getId(), "status", target.getStatus());
    }

    @PostMapping("/users/{userId}/unban")
    @Transactional
    public Map<String, Object> unbanUser(@PathVariable Long userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        target.setStatus("ACTIVE");
        userRepository.save(target);
        redisService.evictAuthUser(userId);
        recordAudit(null, "UNBAN_USER", "USER", userId, "解封会员 #" + userId + " (" + target.getEmail() + ")");
        return Map.of("userId", target.getId(), "status", target.getStatus());
    }

    @PostMapping("/users/{userId}/vip")
    @Transactional
    public Map<String, Object> setUserVip(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId,
            @RequestBody Map<String, Integer> body) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        if ("ADMIN".equalsIgnoreCase(target.getRole())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "管理员账号无需调整会员等级");
        }
        int days = body != null && body.get("days") != null ? body.get("days") : 30;
        if (days <= 0) {
            target.setTier("FREE");
            target.setVipExpiresAt(null);
        } else {
            LocalDateTime base = target.isActiveVip() && target.getVipExpiresAt() != null
                    ? target.getVipExpiresAt()
                    : LocalDateTime.now();
            target.setTier("VIP");
            target.setVipExpiresAt(base.plusDays(Math.min(days, 3650)));
        }
        userRepository.save(target);
        recordAudit(principal, days <= 0 ? "REVOKE_VIP" : "GRANT_VIP", "USER", userId,
                days <= 0 ? ("取消会员 #" + userId + " 的 VIP") : ("为会员 #" + userId + " 发放 " + days + " 天 VIP"));
        Map<String, Object> resp = new HashMap<>();
        resp.put("userId", target.getId());
        resp.put("tier", target.getTier());
        resp.put("isVip", target.isActiveVip());
        resp.put("vipExpiresAt", target.getVipExpiresAt());
        return resp;
    }

    @PostMapping("/users/{userId}/boost")
    @Transactional
    public Map<String, Object> grantUserBoost(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId,
            @RequestBody(required = false) Map<String, Integer> body) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        int minutes = body != null && body.get("minutes") != null ? body.get("minutes") : 60;
        if (minutes <= 0) {
            target.setBoostExpiresAt(null);
        } else {
            LocalDateTime base = isUserBoosted(target)
                    ? target.getBoostExpiresAt()
                    : LocalDateTime.now();
            target.setBoostExpiresAt(base.plusMinutes(Math.min(minutes, 43200)));
        }
        userRepository.save(target);
        recordAudit(principal, "GRANT_BOOST", "USER", userId, "为会员 #" + userId + " 设置置顶曝光 " + minutes + " 分钟");
        Map<String, Object> resp = new HashMap<>();
        resp.put("userId", target.getId());
        resp.put("isBoosted", isUserBoosted(target));
        resp.put("boostExpiresAt", target.getBoostExpiresAt());
        return resp;
    }

    @PostMapping("/users/{userId}/verify")
    @Transactional
    public Map<String, Object> setUserVerified(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId,
            @RequestBody Map<String, Boolean> body) {
        UserProfile profile = profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户档案不存在"));
        boolean verified = body != null && Boolean.TRUE.equals(body.get("verified"));
        profile.setFaceVerified(verified);
        profileRepository.save(profile);
        redisService.evictFaceVerified(userId);
        recordAudit(principal, verified ? "GRANT_BLUE_TICK" : "REVOKE_BLUE_TICK", "USER", userId,
                (verified ? "点亮" : "撤销") + "会员 #" + userId + " 的蓝标实名认证");
        return Map.of("userId", userId, "faceVerified", profile.isFaceVerified());
    }

    @PostMapping("/users/{userId}/reset-password")
    @Transactional
    public Map<String, Object> resetUserPassword(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId,
            @RequestBody Map<String, String> body) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        if ("ADMIN".equalsIgnoreCase(target.getRole())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "管理员密码请在「系统与安全」中修改");
        }
        String newPassword = body != null && body.get("newPassword") != null ? body.get("newPassword") : "";
        if (newPassword.length() < 6) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", "重置密码长度至少 6 位");
        }
        target.setPasswordHash(passwordEncoder.encode(newPassword));
        target.bumpTokenVersion();
        userRepository.save(target);
        redisService.evictAuthUser(userId);
        recordAudit(principal, "RESET_USER_PASSWORD", "USER", userId, "重置会员 #" + userId + " (" + target.getEmail() + ") 的登录密码");
        return Map.of("userId", target.getId(), "reset", true);
    }

    @DeleteMapping("/users/{userId}")
    @Transactional
    public Map<String, Object> deleteUser(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable Long userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        if ("ADMIN".equalsIgnoreCase(target.getRole())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TARGET", "管理员账号不可删除");
        }
        String email = target.getEmail();
        cascadeDeleteUser(userId, target);
        recordAudit(principal, "DELETE_USER", "USER", userId, "彻底删除会员 #" + userId + " (" + email + ")");
        return Map.of("deletedUserId", userId);
    }

    private void cascadeDeleteUser(Long userId, User target) {
        List<UserPhoto> userPhotos = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(userId);
        for (UserPhoto photo : userPhotos) {
            mediaStorageService.deleteManagedMedia(photo.getUrl());
        }
        profileRepository.findById(userId).ifPresent(p -> {
            if (p.getVoiceIntroUrl() != null) {
                mediaStorageService.deleteManagedMedia(p.getVoiceIntroUrl());
            }
        });
        entityManager.createQuery("delete from UserInteraction i where i.actorId = :uid or i.targetId = :uid")
                .setParameter("uid", userId).executeUpdate();
        entityManager.createQuery("delete from PrivateNote n where n.actorId = :uid or n.targetId = :uid")
                .setParameter("uid", userId).executeUpdate();
        entityManager.createQuery("delete from ModerationReport r where r.reporterId = :uid or r.reportedUserId = :uid")
                .setParameter("uid", userId).executeUpdate();
        entityManager.createQuery("delete from Message m where m.senderId = :uid or m.receiverId = :uid")
                .setParameter("uid", userId).executeUpdate();
        entityManager.createQuery("delete from Conversation c where c.userAId = :uid or c.userBId = :uid")
                .setParameter("uid", userId).executeUpdate();
        userRepository.delete(target);
        redisService.evictAuthUser(userId);
        redisService.evictFaceVerified(userId);
    }

    private boolean isUserBoosted(User u) {
        return u != null && u.getBoostExpiresAt() != null && u.getBoostExpiresAt().isAfter(LocalDateTime.now());
    }

    private static String stringVal(Object val) {
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static Integer intVal(Object val) {
        if (val == null || String.valueOf(val).isBlank()) return null;
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
