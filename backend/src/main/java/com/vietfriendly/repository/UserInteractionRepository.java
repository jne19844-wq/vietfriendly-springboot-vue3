package com.vietfriendly.repository;

import com.vietfriendly.entity.UserInteraction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.Set;
import java.util.List;
import java.util.Optional;

public interface UserInteractionRepository extends JpaRepository<UserInteraction, Long> {
    @Query("""
            select case when a.actorId = :viewer then a.targetId else a.actorId end
            from UserInteraction a where a.interactionType = 'BLOCK' and
            ((a.actorId = :viewer and a.targetId in :ids) or (a.targetId = :viewer and a.actorId in :ids))
            """)
    Set<Long> blockedBetween(Long viewer, List<Long> ids);

    List<UserInteraction> findByActorIdAndTargetIdInAndInteractionTypeIn(Long actorId, List<Long> targetIds, List<String> types);
    Optional<UserInteraction> findByActorIdAndTargetIdAndInteractionType(Long actorId, Long targetId, String interactionType);
    List<UserInteraction> findByActorIdAndInteractionTypeOrderByCreatedAtDesc(Long actorId, String interactionType);
    List<UserInteraction> findByTargetIdAndInteractionTypeOrderByCreatedAtDesc(Long targetId, String interactionType);
    boolean existsByActorIdAndTargetIdAndInteractionType(Long actorId, Long targetId, String interactionType);
}
