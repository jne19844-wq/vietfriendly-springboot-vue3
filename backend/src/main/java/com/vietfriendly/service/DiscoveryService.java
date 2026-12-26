package com.vietfriendly.service;

import com.vietfriendly.dto.BrowseCursorResponseDto;
import com.vietfriendly.dto.MemberCardDto;
import com.vietfriendly.dto.PagedResponseDto;
import com.vietfriendly.entity.NearbyLocation;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserInteraction;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.UserInteractionRepository;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class DiscoveryService {

    private static final int MAX_PREVTIMES_DEPTH = 100;

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserInteractionRepository interactionRepository;
    private final DtoMapperService dtoMapper;
    private final RedisCooldownAndPresenceService redisService;

    public DiscoveryService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserInteractionRepository interactionRepository,
            DtoMapperService dtoMapper) {
        this(userRepository, profileRepository, interactionRepository, dtoMapper, null);
    }

    @Autowired
    public DiscoveryService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserInteractionRepository interactionRepository,
            DtoMapperService dtoMapper,
            RedisCooldownAndPresenceService redisService) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.interactionRepository = interactionRepository;
        this.dtoMapper = dtoMapper;
        this.redisService = redisService;
    }

    /**
     * A one-based page selects a direct jump. Without it, scrolling clients continue
     * with the time and ID cursor under the same filters and ordering.
     */
    @Transactional(readOnly = true)
    public BrowseCursorResponseDto browseMembersCursor(
            Long viewerId,
            String tab,
            Long starttime,
            String prevtimesRaw,
            Long startId,
            Integer page,
            Integer maxDistanceKm,
            String city,
            String gender,
            String identityTag,
            Integer minAge,
            Integer maxAge,
            Boolean hasChildren,
            Integer minHeight,
            Integer maxHeight,
            Integer minWeight,
            Integer maxWeight,
            String education,
            boolean onlineOnly,
            boolean verifiedOnly,
            boolean voiceOnly,
            String language,
            String keyword,
            int size) {

        User viewer = viewerId != null ? userRepository.findById(viewerId).orElse(null) : null;
        boolean viewerIsVip = viewer != null && viewer.isActiveVip();

        boolean usesVipFilter = verifiedOnly
                || voiceOnly
                || (language != null && !language.isBlank() && !"ALL".equalsIgnoreCase(language))
                || (education != null && !education.isBlank() && !"ALL".equalsIgnoreCase(education))
                || minHeight != null || maxHeight != null
                || minWeight != null || maxWeight != null;

        if (!viewerIsVip && usesVipFilter) {
            throw new BusinessException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "VIP_FILTER_REQUIRED",
                    "高级筛选（身高体重 / 学历 / 真人蓝标 / 语音名片 / 外语能力）为 VIP 会员专属特权。");
        }

        String normalizedTab = normalizeTab(tab);
        int pageSize = Math.min(48, Math.max(1, size));
        boolean numbered = page != null;
        if (numbered && (page < 1 || (long) (page - 1) * pageSize > Integer.MAX_VALUE)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "页码无效");
        }
        List<Long> prevtimes = numbered ? List.of() : parsePrevtimes(prevtimesRaw);
        int pageIndex = prevtimes.size();
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime now = LocalDateTime.now();

        long effectiveStart = !numbered && starttime != null && starttime > 0
                ? starttime
                : now.atZone(zone).toEpochSecond();
        long anchorEpoch = !prevtimes.isEmpty() ? prevtimes.get(0) : effectiveStart;

        if ("nearby".equals(normalizedTab)) {
            if (viewer == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED", "请先登录再查看附近的会员");
            }
            long nowMillis = System.currentTimeMillis();
            NearbyLocation origin = viewer.activeLocation(nowMillis);
            if (origin == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "NEARBY_DISABLED", "请先开启附近功能");
            }
            if (maxDistanceKm != null && !List.of(5, 10, 25, 50, 100).contains(maxDistanceKm)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_DISTANCE", "距离范围无效");
            }
            Specification<UserProfile> nearbySpec = (root, query, cb) -> {
                Join<UserProfile, User> userJoin = root.join("user");
                List<Predicate> predicates = buildFilterPredicates(
                        root, userJoin, query, cb, viewer, city, gender, identityTag, minAge, maxAge, hasChildren,
                        minHeight, maxHeight, minWeight, maxWeight, education,
                        onlineOnly, verifiedOnly, voiceOnly, language, keyword, false, now);
                var blockedBy = query.subquery(Integer.class);
                var block = blockedBy.from(UserInteraction.class);
                blockedBy.select(cb.literal(1)).where(cb.equal(block.get("actorId"), root.get("userId")),
                        cb.equal(block.get("targetId"), viewerId), cb.equal(block.get("interactionType"), "BLOCK"));
                predicates.add(cb.not(cb.exists(blockedBy)));

                Path<NearbyLocation> location = userJoin.get("nearby");
                predicates.add(cb.greaterThan(location.get("expiresAt"), nowMillis));
                predicates.add(cb.isNotNull(location.get("latitudeCell")));
                predicates.add(cb.isNotNull(location.get("longitudeCell")));
                if (maxDistanceKm != null && origin.latitudeCell() != null && origin.longitudeCell() != null) {
                    // Indexed bounding-box pre-filter before exact spherical cosine calculation
                    double radDist = maxDistanceKm / NearbyLocation.EARTH_KM;
                    int latDelta = (int) Math.ceil(radDist / NearbyLocation.RADIANS_PER_CELL) + 1;
                    int minLat = Math.max(-4500, origin.latitudeCell() - latDelta);
                    int maxLat = Math.min(4500, origin.latitudeCell() + latDelta);
                    predicates.add(cb.between(location.get("latitudeCell"), minLat, maxLat));

                    double cosLat = Math.cos(origin.latitudeRadians());
                    if (cosLat > 0.05) {
                        int lonDelta = (int) Math.ceil((radDist / cosLat) / NearbyLocation.RADIANS_PER_CELL) + 1;
                        if (origin.longitudeCell() - lonDelta >= -9000 && origin.longitudeCell() + lonDelta <= 9000) {
                            predicates.add(cb.between(
                                    location.get("longitudeCell"),
                                    origin.longitudeCell() - lonDelta,
                                    origin.longitudeCell() + lonDelta));
                        }
                    }
                }
                Expression<Double> cosine = distanceCosine(location, origin, cb);
                if (maxDistanceKm != null) {
                    predicates.add(cb.ge(cosine, Math.cos(maxDistanceKm / NearbyLocation.EARTH_KM)));
                }
                if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                    // Use a common rank for the closest distance band, then a stable ID tie-breaker.
                    var rank = cb.<Double>selectCase()
                            .when(cb.ge(cosine, Math.cos(3.0 / NearbyLocation.EARTH_KM)), 1.0).otherwise(cosine);
                    query.orderBy(cb.desc(rank), cb.asc(root.get("userId")));
                }
                return cb.and(predicates.toArray(new Predicate[0]));
            };
            return numberedPage(nearbySpec, normalizedTab, effectiveStart, page == null ? 1 : page, pageSize, viewer);
        }

        if ("popular".equals(normalizedTab)) {
            LocalDateTime anchorExclusive = LocalDateTime.ofInstant(Instant.ofEpochSecond(anchorEpoch + 1), zone);
            Specification<UserProfile> popularSpec = (root, query, cb) -> {
                Join<UserProfile, User> userJoin = root.join("user");
                List<Predicate> predicates = buildFilterPredicates(
                        root, userJoin, query, cb, viewer, city, gender, identityTag, minAge, maxAge, hasChildren,
                        minHeight, maxHeight, minWeight, maxWeight, education,
                        onlineOnly, verifiedOnly, voiceOnly, language, keyword, false, now);
                predicates.add(cb.lessThan(userJoin.get("createdAt"), anchorExclusive));

                if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                    Predicate vip = activeVipPredicate(userJoin, cb, now);
                    Predicate online = onlinePredicate(userJoin, vip, cb, now);
                    Predicate boosted = cb.greaterThan(userJoin.get("boostExpiresAt"), now);
                    query.orderBy(
                            cb.desc(cb.selectCase().when(boosted, 1).otherwise(0)),
                            cb.desc(cb.selectCase().when(vip, 1).otherwise(0)),
                            cb.desc(root.get("faceVerified")),
                            cb.desc(cb.selectCase().when(online, 1).otherwise(0)),
                            cb.desc(userJoin.get("lastOnlineAt")),
                            cb.asc(root.get("userId")));
                }
                return cb.and(predicates.toArray(new Predicate[0]));
            };

            if (numbered) {
                return numberedPage(popularSpec, normalizedTab, effectiveStart, page, pageSize, viewer);
            }
            Page<UserProfile> popularPage = profileRepository.findAll(popularSpec, PageRequest.of(pageIndex, pageSize));
            List<UserProfile> items = popularPage.getContent();
            List<MemberCardDto> cards = dtoMapper.toMemberCards(items, viewer);
            boolean hasNext = popularPage.hasNext();
            Long nextStarttime = null;
            if (hasNext) {
                long candidate = items.isEmpty()
                        ? effectiveStart - 1
                        : toEpochSecond(items.get(items.size() - 1).getUser().getLastOnlineAt(), zone);
                nextStarttime = candidate < effectiveStart ? candidate : effectiveStart - 1;
            }
            return new BrowseCursorResponseDto(
                    cards,
                    normalizedTab,
                    effectiveStart,
                    nextStarttime,
                    null,
                    prevtimes,
                    pageIndex + 1,
                    pageSize,
                    popularPage.getTotalElements(),
                    hasNext,
                    !prevtimes.isEmpty()
            );
        }

        // Keyset cursor pagination for "online" (lastOnlineAt) and "new" (createdAt)
        String timeField = "new".equals(normalizedTab) ? "createdAt" : "lastOnlineAt";
        Specification<UserProfile> countSpec = (root, query, cb) -> {
            Join<UserProfile, User> userJoin = root.join("user");
            List<Predicate> predicates = buildFilterPredicates(
                    root, userJoin, query, cb, viewer, city, gender, identityTag, minAge, maxAge, hasChildren,
                    minHeight, maxHeight, minWeight, maxWeight, education,
                    onlineOnly, verifiedOnly, voiceOnly, language, keyword, false, now);
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        LocalDateTime cursorFloor = LocalDateTime.ofInstant(Instant.ofEpochSecond(effectiveStart), zone);
        LocalDateTime cursorExclusive = LocalDateTime.ofInstant(Instant.ofEpochSecond(effectiveStart + 1), zone);
        boolean applyCursor = !numbered && starttime != null && starttime > 0;

        Specification<UserProfile> cursorSpec = (root, query, cb) -> {
            Join<UserProfile, User> userJoin = root.join("user");
            List<Predicate> predicates = buildFilterPredicates(
                    root, userJoin, query, cb, viewer, city, gender, identityTag, minAge, maxAge, hasChildren,
                    minHeight, maxHeight, minWeight, maxWeight, education,
                    onlineOnly, verifiedOnly, voiceOnly, language, keyword, false, now);
            Path<LocalDateTime> timePath = userJoin.get(timeField);

            if (applyCursor) {
                if (startId != null && startId > 0) {
                    Predicate strictlyEarlier = cb.lessThan(timePath, cursorFloor);
                    Predicate sameSecondAfterId = cb.and(
                            cb.greaterThanOrEqualTo(timePath, cursorFloor),
                            cb.lessThan(timePath, cursorExclusive),
                            cb.greaterThan(root.get("userId"), startId)
                    );
                    predicates.add(cb.or(strictlyEarlier, sameSecondAfterId));
                } else {
                    predicates.add(cb.lessThan(timePath, cursorExclusive));
                }
            }

            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                query.orderBy(cb.desc(timePath), cb.asc(root.get("userId")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (numbered) {
            return numberedPage(cursorSpec, normalizedTab, effectiveStart, page, pageSize, viewer);
        }
        String countCacheKey = (viewerId == null ? "guest" : viewerId) + ":" + normalizedTab + ":"
                + city + ":" + gender + ":" + identityTag + ":" + minAge + ":" + maxAge + ":"
                + hasChildren + ":" + minHeight + ":" + maxHeight + ":" + minWeight + ":" + maxWeight + ":"
                + education + ":" + onlineOnly + ":" + verifiedOnly + ":" + voiceOnly + ":"
                + language + ":" + (keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT));
        long totalElements = redisService != null
                ? redisService.getOrLoadBrowseCount(countCacheKey, () -> profileRepository.count(countSpec))
                : profileRepository.count(countSpec);
        // Fetch pageSize + 1 to deterministically detect next page and compute exact nextStarttime cursor
        List<UserProfile> fetched = profileRepository.findAll(cursorSpec, PageRequest.of(0, pageSize + 1)).getContent();
        boolean hasNext = fetched.size() > pageSize;
        List<UserProfile> pageProfiles = hasNext ? fetched.subList(0, pageSize) : fetched;

        Long pageStarttime = effectiveStart;
        if (!applyCursor && !pageProfiles.isEmpty()) {
            User firstUser = pageProfiles.get(0).getUser();
            pageStarttime = toEpochSecond("new".equals(normalizedTab) ? firstUser.getCreatedAt() : firstUser.getLastOnlineAt(), zone);
        }

        Long nextStarttime = null;
        Long nextStartId = null;
        if (hasNext) {
            User lastOnPage = pageProfiles.get(pageProfiles.size() - 1).getUser();
            User firstOnNext = fetched.get(pageSize).getUser();
            long lastEpoch = toEpochSecond("new".equals(normalizedTab) ? lastOnPage.getCreatedAt() : lastOnPage.getLastOnlineAt(), zone);
            long nextEpoch = toEpochSecond("new".equals(normalizedTab) ? firstOnNext.getCreatedAt() : firstOnNext.getLastOnlineAt(), zone);
            nextStarttime = nextEpoch;
            if (nextEpoch == lastEpoch) {
                nextStartId = lastOnPage.getId();
            }
        }

        List<MemberCardDto> cards = dtoMapper.toMemberCards(pageProfiles, viewer);
        return new BrowseCursorResponseDto(
                cards,
                normalizedTab,
                pageStarttime,
                nextStarttime,
                nextStartId,
                prevtimes,
                pageIndex + 1,
                pageSize,
                totalElements,
                hasNext,
                !prevtimes.isEmpty()
        );
    }

    // The cosine decreases with great-circle distance, so SQL can filter and order before paging.
    private Expression<Double> distanceCosine(Path<NearbyLocation> location, NearbyLocation origin, CriteriaBuilder cb) {
        Expression<Double> lat = cb.prod(cb.toDouble(location.get("latitudeCell")), NearbyLocation.RADIANS_PER_CELL);
        Expression<Double> lon = cb.prod(cb.toDouble(location.get("longitudeCell")), NearbyLocation.RADIANS_PER_CELL);
        Expression<Double> latTerm = cb.prod(cb.function("sin", Double.class, lat), Math.sin(origin.latitudeRadians()));
        Expression<Double> lonTerm = cb.prod(cb.function("cos", Double.class, lat), Math.cos(origin.latitudeRadians()));
        return cb.sum(latTerm, cb.prod(lonTerm,
                cb.function("cos", Double.class, cb.diff(lon, origin.longitudeRadians()))));
    }

    private BrowseCursorResponseDto numberedPage(Specification<UserProfile> spec, String tab,
                                                  long starttime, int page, int size, User viewer) {
        Page<UserProfile> result = profileRepository.findAll(spec, PageRequest.of(page - 1, size));
        // The last page can disappear between visits as the filtered list changes.
        if (page > 1 && result.isEmpty() && result.getTotalPages() > 0) {
            result = profileRepository.findAll(spec, PageRequest.of(result.getTotalPages() - 1, size));
        }
        int current = result.isEmpty() ? 1 : result.getNumber() + 1;
        return new BrowseCursorResponseDto(
                dtoMapper.toMemberCards(result.getContent(), viewer), tab, starttime, null, null, List.of(),
                current, size, result.getTotalElements(), result.hasNext(), current > 1);
    }

    /**
     * Production SQL-level Paginated Search via JPA Specification + Pageable (scales to 100k+ profiles in MySQL)
     */
    @Transactional(readOnly = true)
    public PagedResponseDto<MemberCardDto> searchMembersPaged(
            Long viewerId,
            String city,
            String gender,
            String identityTag,
            Integer minAge,
            Integer maxAge,
            boolean onlineOnly,
            boolean verifiedOnly,
            boolean voiceOnly,
            String language,
            String keyword,
            int page,
            int size) {

        User viewer = viewerId != null ? userRepository.findById(viewerId).orElse(null) : null;
        boolean viewerIsVip = viewer != null && viewer.isActiveVip();

        if (!viewerIsVip && (verifiedOnly || voiceOnly || (language != null && !language.isBlank() && !"ALL".equalsIgnoreCase(language)))) {
            throw new BusinessException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "VIP_FILTER_REQUIRED",
                    "高级筛选（仅看真人蓝标 / 语音名片 / 指定外语能力）为 VIP 会员专属特权。");
        }

        return findMembers(viewer, city, gender, identityTag, minAge, maxAge, onlineOnly, verifiedOnly,
                voiceOnly, language, keyword, false, PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size))));
    }

    private PagedResponseDto<MemberCardDto> findMembers(
            User viewer, String city, String gender, String identityTag, Integer minAge, Integer maxAge,
            boolean onlineOnly, boolean verifiedOnly, boolean voiceOnly, String language, String keyword,
            boolean play, Pageable pageable) {
        LocalDateTime now = LocalDateTime.now();
        Specification<UserProfile> spec = (root, query, cb) -> {
            Join<UserProfile, User> userJoin = root.join("user");
            List<Predicate> predicates = buildFilterPredicates(
                    root, userJoin, query, cb, viewer, city, gender, identityTag, minAge, maxAge, null,
                    null, null, null, null, null,
                    onlineOnly, verifiedOnly, voiceOnly, language, keyword, play, now);
            // Rank the complete result before LIMIT. The primary key breaks ties across pages.
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                Predicate vip = activeVipPredicate(userJoin, cb, now);
                Predicate online = onlinePredicate(userJoin, vip, cb, now);
                Predicate boosted = cb.greaterThan(userJoin.get("boostExpiresAt"), now);
                query.orderBy(
                        cb.desc(cb.selectCase().when(boosted, 1).otherwise(0)),
                        cb.desc(cb.selectCase().when(vip, 1).otherwise(0)),
                        cb.desc(cb.selectCase().when(online, 1).otherwise(0)),
                        cb.desc(root.get("faceVerified")),
                        cb.desc(userJoin.get("lastOnlineAt")),
                        cb.asc(root.get("userId")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<UserProfile> profilePage = profileRepository.findAll(spec, pageable);
        List<MemberCardDto> cards = dtoMapper.toMemberCards(profilePage.getContent(), viewer);
        return new PagedResponseDto<>(
                cards,
                profilePage.getNumber(),
                profilePage.getSize(),
                profilePage.getTotalElements(),
                profilePage.getTotalPages(),
                profilePage.hasNext()
        );
    }

    private List<Predicate> buildFilterPredicates(
            Root<UserProfile> root,
            Join<UserProfile, User> userJoin,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            User viewer,
            String city,
            String gender,
            String identityTag,
            Integer minAge,
            Integer maxAge,
            Boolean hasChildren,
            Integer minHeight,
            Integer maxHeight,
            Integer minWeight,
            Integer maxWeight,
            String education,
            boolean onlineOnly,
            boolean verifiedOnly,
            boolean voiceOnly,
            String language,
            String keyword,
            boolean play,
            LocalDateTime now) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(userJoin.get("status"), "ACTIVE"));
        predicates.add(cb.notEqual(userJoin.get("role"), "ADMIN"));

        if (viewer != null) {
            predicates.add(cb.notEqual(root.get("userId"), viewer.getId()));
            var excluded = query.subquery(Integer.class);
            var action = excluded.from(UserInteraction.class);
            excluded.select(cb.literal(1)).where(
                    cb.equal(action.get("actorId"), viewer.getId()),
                    cb.equal(action.get("targetId"), root.get("userId")),
                    action.get("interactionType").in(play ? List.of("BLOCK", "HIDE_PLAY") : List.of("BLOCK")));
            predicates.add(cb.not(cb.exists(excluded)));
        }

        Predicate vip = activeVipPredicate(userJoin, cb, now);
        Predicate online = onlinePredicate(userJoin, vip, cb, now);
        if (onlineOnly) {
            predicates.add(online);
        }
        if (city != null && !city.isBlank() && !"ALL".equalsIgnoreCase(city)) {
            predicates.add(cb.equal(root.get("city"), city.trim()));
        }
        if (gender != null && !gender.isBlank() && !"ALL".equalsIgnoreCase(gender)) {
            predicates.add(cb.equal(root.get("gender"), gender.trim().toUpperCase(Locale.ROOT)));
        }
        if (identityTag != null && !identityTag.isBlank() && !"ALL".equalsIgnoreCase(identityTag)) {
            predicates.add(cb.equal(root.get("identityTag"), identityTag.trim().toUpperCase(Locale.ROOT)));
        }
        if (minAge != null && minAge > 0) {
            LocalDate latestBirth = LocalDate.now().minusYears(minAge);
            predicates.add(cb.lessThanOrEqualTo(root.get("birthDate"), latestBirth));
        }
        if (maxAge != null && maxAge > 0) {
            LocalDate earliestBirth = LocalDate.now().minusYears(maxAge + 1).plusDays(1);
            predicates.add(cb.greaterThanOrEqualTo(root.get("birthDate"), earliestBirth));
        }
        if (hasChildren != null) {
            predicates.add(cb.equal(root.get("hasChildren"), hasChildren));
        }
        if (minHeight != null && minHeight > 0) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("heightCm"), minHeight));
        }
        if (maxHeight != null && maxHeight > 0) {
            predicates.add(cb.lessThanOrEqualTo(root.get("heightCm"), maxHeight));
        }
        if (minWeight != null && minWeight > 0) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("weightKg"), minWeight));
        }
        if (maxWeight != null && maxWeight > 0) {
            predicates.add(cb.lessThanOrEqualTo(root.get("weightKg"), maxWeight));
        }
        if (education != null && !education.isBlank() && !"ALL".equalsIgnoreCase(education)) {
            predicates.add(cb.equal(cb.lower(root.get("education")), education.trim().toLowerCase(Locale.ROOT)));
        }
        if (verifiedOnly) {
            predicates.add(cb.isTrue(root.get("faceVerified")));
        }
        if (voiceOnly) {
            Predicate hasUrl = cb.and(cb.isNotNull(root.get("voiceIntroUrl")), cb.notEqual(root.get("voiceIntroUrl"), ""));
            Predicate hasTxt = cb.and(cb.isNotNull(root.get("voiceIntroText")), cb.notEqual(root.get("voiceIntroText"), ""));
            predicates.add(cb.or(hasUrl, hasTxt));
        }
        if (language != null && !language.isBlank() && !"ALL".equalsIgnoreCase(language)) {
            predicates.add(cb.like(cb.lower(root.get("languages")), "%" + language.trim().toLowerCase(Locale.ROOT) + "%"));
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
            predicates.add(cb.or(
                    cb.like(cb.lower(root.get("nickname")), kw),
                    cb.like(cb.lower(root.get("username")), kw),
                    cb.like(cb.lower(root.get("district")), kw),
                    cb.like(cb.lower(root.get("occupation")), kw)
            ));
        }
        return predicates;
    }

    private Predicate activeVipPredicate(Join<UserProfile, User> userJoin, jakarta.persistence.criteria.CriteriaBuilder cb, LocalDateTime now) {
        return cb.and(
                userJoin.get("tier").in("VIP", "TRIAL"),
                cb.or(cb.isNull(userJoin.get("vipExpiresAt")), cb.greaterThan(userJoin.get("vipExpiresAt"), now))
        );
    }

    private Predicate onlinePredicate(Join<UserProfile, User> userJoin, Predicate vip, jakarta.persistence.criteria.CriteriaBuilder cb, LocalDateTime now) {
        return cb.and(
                cb.greaterThan(userJoin.get("lastOnlineAt"), now.minusMinutes(15)),
                cb.not(cb.and(vip, cb.isTrue(userJoin.get("stealthOnline"))))
        );
    }

    private String normalizeTab(String tab) {
        if (tab == null) return "online";
        return switch (tab.trim().toLowerCase(Locale.ROOT)) {
            case "new" -> "new";
            case "popular" -> "popular";
            case "nearby" -> "nearby";
            default -> "online";
        };
    }

    private List<Long> parsePrevtimes(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<Long> result = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) continue;
            try {
                long ts = Long.parseLong(trimmed);
                if (ts > 0) {
                    result.add(ts);
                    if (result.size() >= MAX_PREVTIMES_DEPTH) break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    private long toEpochSecond(LocalDateTime time, ZoneId zone) {
        LocalDateTime safe = time != null ? time : LocalDateTime.now();
        return safe.atZone(zone).toEpochSecond();
    }

    @Transactional(readOnly = true)
    public List<MemberCardDto> searchMembers(
            Long viewerId, String city, String gender, String identityTag,
            Integer minAge, Integer maxAge, boolean onlineOnly, boolean verifiedOnly,
            boolean voiceOnly, String language, String keyword) {
        return searchMembersPaged(
                viewerId, city, gender, identityTag, minAge, maxAge,
                onlineOnly, verifiedOnly, voiceOnly, language, keyword, 0, 40
        ).content();
    }

    @Transactional(readOnly = true)
    public List<MemberCardDto> getPlayDeck(Long viewerId, String city) {
        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请先登录"));

        String seeking = profileRepository.findById(viewerId).map(UserProfile::getSeeking).orElse("FEMALE");
        return findMembers(viewer, city, seeking, null, null, null, false, false, false,
                null, null, true, Pageable.unpaged()).content();
    }

    @Transactional
    public MemberCardDto getMemberDetailAndRecordVisit(Long targetUserId, Long viewerId) {
        UserProfile targetProfile = profileRepository.findById(targetUserId)
                .filter(profile -> "ACTIVE".equals(profile.getUser().getStatus()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "档案不存在"));

        User viewer = viewerId != null ? userRepository.findById(viewerId).orElse(null) : null;

        if (viewer != null && !viewer.getId().equals(targetUserId)) {
            boolean stealthVisit = viewer.isActiveVip() && viewer.isStealthFootprint();
            if (!stealthVisit) {
                UserInteraction visit = interactionRepository
                        .findByActorIdAndTargetIdAndInteractionType(viewer.getId(), targetUserId, "VISIT")
                        .orElseGet(() -> {
                            UserInteraction ui = new UserInteraction();
                            ui.setActorId(viewer.getId());
                            ui.setTargetId(targetUserId);
                            ui.setInteractionType("VISIT");
                            return ui;
                        });
                visit.setCreatedAt(LocalDateTime.now());
                interactionRepository.save(visit);
            }
        }

        return dtoMapper.toMemberCards(List.of(targetProfile), viewer).get(0);
    }
}
