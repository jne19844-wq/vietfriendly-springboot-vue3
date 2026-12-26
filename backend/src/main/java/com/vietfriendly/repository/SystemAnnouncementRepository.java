package com.vietfriendly.repository;

import com.vietfriendly.entity.SystemAnnouncement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SystemAnnouncementRepository extends JpaRepository<SystemAnnouncement, Long> {
    List<SystemAnnouncement> findAllByOrderByCreatedAtDesc();
    List<SystemAnnouncement> findByActiveTrueOrderByCreatedAtDesc();
}
