package com.vietfriendly.repository;

import com.vietfriendly.entity.ModerationReport;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ModerationReportRepository extends JpaRepository<ModerationReport, Long> {
    List<ModerationReport> findAllByOrderByCreatedAtDesc();
    List<ModerationReport> findTop50ByOrderByCreatedAtDesc();
    long countByStatus(String status);
}
