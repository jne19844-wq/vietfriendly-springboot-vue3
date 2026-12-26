package com.vietfriendly.service;

import com.vietfriendly.entity.Message;
import com.vietfriendly.service.chat.ChatMessageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class MediaCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(MediaCleanupScheduler.class);

    private final ChatMessageStore messageStore;
    private final MediaStorageService mediaStorageService;

    public MediaCleanupScheduler(ChatMessageStore messageStore, MediaStorageService mediaStorageService) {
        this.messageStore = messageStore;
        this.mediaStorageService = mediaStorageService;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void purgeExpiredChatMediaAndArchivedMessages() {
        LocalDateTime now = LocalDateTime.now();
        List<Message> expiredMediaMsgs = messageStore.findExpiredMedia(now);
        int deletedFiles = 0;

        for (Message msg : expiredMediaMsgs) {
            if (mediaStorageService.deleteLocalMediaIfManaged(msg.getMediaUrl())) {
                deletedFiles++;
            }
            msg.setMediaUrl(null);
            messageStore.save(msg);
        }

        long archivedOldMsgs = messageStore.deleteCreatedBefore(now.minusDays(365));
        if (!expiredMediaMsgs.isEmpty() || archivedOldMsgs > 0) {
            log.info("[LifecycleCleanup][{}] Purged {} expired 7-day chat images and archived {} >365d messages.",
                    messageStore.driverName(), deletedFiles, archivedOldMsgs);
        }
    }
}
