package com.vietfriendly.controller;

import com.vietfriendly.entity.SystemAnnouncement;
import com.vietfriendly.repository.SystemAnnouncementRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/announcements")
public class AnnouncementController {

    private final SystemAnnouncementRepository announcementRepository;

    public AnnouncementController(SystemAnnouncementRepository announcementRepository) {
        this.announcementRepository = announcementRepository;
    }

    @GetMapping("/active")
    public List<Map<String, Object>> listActive() {
        return announcementRepository.findByActiveTrueOrderByCreatedAtDesc().stream()
                .limit(3)
                .map(a -> Map.<String, Object>of(
                        "id", a.getId(),
                        "title", a.getTitle(),
                        "content", a.getContent(),
                        "level", a.getLevel(),
                        "createdAt", a.getCreatedAt()
                ))
                .toList();
    }
}
