package com.vietfriendly.repository;

import com.vietfriendly.entity.PrivateNote;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PrivateNoteRepository extends JpaRepository<PrivateNote, Long> {
    List<PrivateNote> findByActorIdAndTargetIdIn(Long actorId, List<Long> targetIds);
    Optional<PrivateNote> findByActorIdAndTargetId(Long actorId, Long targetId);
    List<PrivateNote> findByActorIdOrderByUpdatedAtDesc(Long actorId);
}
