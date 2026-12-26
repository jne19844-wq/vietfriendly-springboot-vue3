package com.vietfriendly.repository;

import com.vietfriendly.entity.FaceVerificationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FaceVerificationLogRepository extends JpaRepository<FaceVerificationLog, Long> {
    List<FaceVerificationLog> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<FaceVerificationLog> findTop100ByOrderByCreatedAtDesc();
}
