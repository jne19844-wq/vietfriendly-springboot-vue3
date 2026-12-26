package com.vietfriendly.repository;

import com.vietfriendly.entity.SocialIdentity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SocialIdentityRepository extends JpaRepository<SocialIdentity, Long> {
    Optional<SocialIdentity> findByProviderAndSubjectHash(String provider, String subjectHash);
    boolean existsByProviderAndUserId(String provider, Long userId);
}
