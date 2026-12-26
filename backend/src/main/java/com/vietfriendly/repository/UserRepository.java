package com.vietfriendly.repository;

import com.vietfriendly.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    // Serialize changes which depend on a previous read.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForUpdate(Long id);

    @Transactional
    @Modifying
    @Query("update User u set u.lastOnlineAt = :now where u.id = :id and u.lastOnlineAt < :cutoff")
    void updateLastOnline(Long id, LocalDateTime now, LocalDateTime cutoff);

    @Transactional
    @Modifying
    @Query("""
            update User u set u.nearby.latitudeCell = null, u.nearby.longitudeCell = null, u.nearby.expiresAt = null
            where u.nearby.expiresAt <= :now
            """)
    int clearExpiredLocations(long now);

    long countByRoleNot(String role);
    long countByRoleNotAndStatus(String role, String status);
    long countByRoleNotAndCreatedAtAfter(String role, LocalDateTime cutoff);
    long countByRoleNotAndLastOnlineAtAfter(String role, LocalDateTime cutoff);
    List<User> findByRoleOrderByCreatedAtDesc(String role);

    @Query("""
            select count(u) from User u where u.role <> 'ADMIN' and u.tier in ('VIP', 'TRIAL')
            and (u.vipExpiresAt is null or u.vipExpiresAt > :now)
            """)
    long countActiveMembersWithVip(LocalDateTime now);

    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
}
