package com.vietfriendly.service;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.SocialDtos;
import com.vietfriendly.entity.SocialIdentity;
import com.vietfriendly.entity.User;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.SocialIdentityRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.service.SocialProviderClient.Identity;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class SocialAccountService {
    private final SocialIdentityRepository identities;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AuthService auth;

    public SocialAccountService(SocialIdentityRepository identities, UserRepository users,
                                PasswordEncoder passwords, AuthService auth) {
        this.identities = identities;
        this.users = users;
        this.passwords = passwords;
        this.auth = auth;
    }

    @Transactional
    public Optional<AuthDtos.AuthResponse> login(Identity identity) {
        return identities.findByProviderAndSubjectHash(identity.provider(), identity.subjectHash()).map(binding -> {
            User user = users.findById(binding.getUserId()).orElseThrow(SocialAccountService::unavailable);
            checkAccount(user);
            return auth.issueSession(user);
        });
    }

    public boolean needsLink(Identity identity) {
        String email = identity.email();
        if (email == null || email.length() > 190 || !email.matches("[^@\\s]+@[^@\\s]+")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SOCIAL_EMAIL_REQUIRED",
                    "首次登录需要平台已验证的邮箱，请重新授权或使用邮箱登录。");
        }
        return users.existsByEmailIgnoreCase(email);
    }

    @Transactional
    public AuthDtos.AuthResponse register(Identity identity, SocialDtos.Register req) {
        if (needsLink(identity)) throw unavailable();
        // No local password is supplied by the browser. Reuse the age, profile and risk checks.
        var response = auth.register(new AuthDtos.RegisterRequest(identity.email(), UUID.randomUUID().toString(),
                req.username(), req.nickname(), req.birthDate(), req.gender(), req.seeking(), req.seekingCity(),
                req.identityTag(), req.city(), req.hometownCity(), req.bio()));
        bind(identity, response.user().id());
        return response;
    }

    @Transactional
    public AuthDtos.AuthResponse link(Identity identity, String password) {
        User user = users.findByEmailIgnoreCase(identity.email()).orElseThrow(SocialAccountService::unavailable);
        checkAccount(user);
        if (!passwords.matches(password, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "原账号密码不正确，请重试。");
        }
        bind(identity, user.getId());
        return auth.issueSession(user);
    }

    private void bind(Identity identity, Long userId) {
        if (identities.existsByProviderAndUserId(identity.provider(), userId)
                || identities.findByProviderAndSubjectHash(identity.provider(), identity.subjectHash()).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT, "SOCIAL_ALREADY_LINKED", "该登录方式已绑定，请重新登录。");
        }
        identities.saveAndFlush(new SocialIdentity(identity.provider(), identity.subjectHash(), userId));
    }

    private static void checkAccount(User user) {
        if (!"ACTIVE".equals(user.getStatus()) || !"USER".equals(user.getRole())) throw unavailable();
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.FORBIDDEN, "SOCIAL_ACCOUNT_UNAVAILABLE", "该账号无法使用此登录方式。");
    }
}
