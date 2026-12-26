package com.vietfriendly.service;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserPhoto;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.UserPhotoRepository;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserPhotoRepository photoRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final DtoMapperService dtoMapper;
    private final RedisCooldownAndPresenceService redisService;
    private final VietnamRiskEngineService riskEngine;
    private final RateLimitService rateLimitService;

    public AuthService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserPhotoRepository photoRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            DtoMapperService dtoMapper,
            RedisCooldownAndPresenceService redisService,
            VietnamRiskEngineService riskEngine) {
        this(userRepository, profileRepository, photoRepository, passwordEncoder, jwtTokenProvider,
                dtoMapper, redisService, riskEngine, null);
    }

    @Autowired
    public AuthService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserPhotoRepository photoRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            DtoMapperService dtoMapper,
            RedisCooldownAndPresenceService redisService,
            VietnamRiskEngineService riskEngine,
            @Nullable RateLimitService rateLimitService) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.photoRepository = photoRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.dtoMapper = dtoMapper;
        this.redisService = redisService;
        this.riskEngine = riskEngine;
        this.rateLimitService = rateLimitService;
    }

    @Transactional
    public AuthDtos.AuthResponse register(AuthDtos.RegisterRequest req) {
        LocalDate dob;
        try {
            dob = LocalDate.parse(req.birthDate());
        } catch (Exception e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_DOB", "出生日期格式错误（需为 YYYY-MM-DD）");
        }
        if (Period.between(dob, LocalDate.now()).getYears() < 18) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "UNDERAGE_BLOCKED", "未满 18 周岁禁止注册使用本平台（Decree 147 & 合规硬性校验）。");
        }
        if (userRepository.existsByEmailIgnoreCase(req.email())) {
            throw new BusinessException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "该邮箱已注册，请直接登录。");
        }
        if (profileRepository.existsByUsernameIgnoreCase(req.username())) {
            throw new BusinessException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "该用户名已被占用，请更换一个。");
        }

        User user = new User();
        user.setEmail(req.email().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setTier("FREE");
        user.setLastOnlineAt(LocalDateTime.now());
        user = userRepository.save(user);

        String seeking = (req.seeking() != null && !req.seeking().isBlank())
                ? req.seeking().trim().toUpperCase()
                : ("MALE".equalsIgnoreCase(req.gender()) ? "FEMALE" : "MALE");
        String seekingCity = (req.seekingCity() != null && !req.seekingCity().isBlank())
                ? req.seekingCity().trim()
                : "ALL";
        String cleanBio = (req.bio() != null && !req.bio().isBlank())
                ? riskEngine.validateAndSanitizeBio(req.bio())
                : "New to VietFriendly! Looking forward to genuine coffee chats.";

        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setUsername(req.username().trim());
        profile.setNickname(req.nickname().trim());
        profile.setBirthDate(dob);
        profile.setGender(req.gender().toUpperCase());
        profile.setSeeking(seeking);
        profile.setSeekingCity(seekingCity);
        profile.setIdentityTag(req.identityTag() != null && !req.identityTag().isBlank() ? req.identityTag().toUpperCase() : "TRAVELER");
        profile.setCity(req.city() != null && !req.city().isBlank() ? req.city() : "Ho Chi Minh City");
        profile.setDistrict("District 1");
        if (req.hometownCity() != null && !req.hometownCity().isBlank()) {
            profile.setHometownCity(req.hometownCity().trim());
        } else {
            profile.setHometownCity("LOCAL".equals(profile.getIdentityTag()) ? "越南" : "中国");
        }
        profile.setLanguages("en,vi");
        profile.setBio(cleanBio);
        profile.setAvatarUrl(null);
        profile = profileRepository.save(profile);

        redisService.markUserOnline(user.getId());
        String token = jwtTokenProvider.generateToken(user.getId(), user.getEmail(), user.getRole(), user.getTokenVersion());
        return new AuthDtos.AuthResponse(token, dtoMapper.toOwnUserDto(user, profile));
    }

    @Transactional
    public AuthDtos.AuthResponse login(AuthDtos.LoginRequest req) {
        String normalizedEmail = req.email().trim().toLowerCase();
        if (rateLimitService != null) {
            rateLimitService.assertLoginNotLocked(normalizedEmail);
        }
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            if (rateLimitService != null) {
                rateLimitService.recordLoginFailure(normalizedEmail);
            }
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "邮箱或密码不正确");
        }
        if (rateLimitService != null) {
            rateLimitService.clearLoginFailures(normalizedEmail);
        }
        return issueSession(user);
    }

    AuthDtos.AuthResponse issueSession(User user) {
        if ("BANNED".equalsIgnoreCase(user.getStatus())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "ACCOUNT_BANNED", "该账号因违反反诈骗/社区安全准则已被封禁。");
        }

        user.setLastOnlineAt(LocalDateTime.now());
        userRepository.save(user);
        redisService.markUserOnline(user.getId());

        UserProfile profile = profileRepository.findById(user.getId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_MISSING", "用户档案不存在"));

        String token = jwtTokenProvider.generateToken(user.getId(), user.getEmail(), user.getRole(), user.getTokenVersion());
        return new AuthDtos.AuthResponse(token, dtoMapper.toOwnUserDto(user, profile));
    }

    @Transactional
    public void logout(Long userId) {
        if (userId == null) return;
        userRepository.findForUpdate(userId).ifPresent(user -> {
            user.bumpTokenVersion();
            userRepository.save(user);
        });
        redisService.evictAuthUser(userId);
    }

    @Transactional
    public void changePassword(Long userId, AuthDtos.PasswordChangeRequest request) {
        User user = userRepository.findForUpdate(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "PASSWORD_MISMATCH", "当前密码不正确");
        }
        if (request.currentPassword().equals(request.newPassword())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED", "请设置不同的新密码");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.bumpTokenVersion();
        redisService.evictAuthUser(userId);
    }

    @Transactional(readOnly = true)
    public AuthDtos.OwnUserDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        UserProfile profile = profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_MISSING", "用户档案不存在"));
        return dtoMapper.toOwnUserDto(user, profile);
    }
}
