package com.vietfriendly.repository;

import com.vietfriendly.entity.UserProfile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long>, JpaSpecificationExecutor<UserProfile> {
    @Override
    @EntityGraph(attributePaths = "user")
    Page<UserProfile> findAll(Specification<UserProfile> spec, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    List<UserProfile> findByUserIdIn(Collection<Long> ids);

    long countByFaceVerifiedTrue();

    Optional<UserProfile> findByUsernameIgnoreCase(String username);
    boolean existsByUsernameIgnoreCase(String username);
}
