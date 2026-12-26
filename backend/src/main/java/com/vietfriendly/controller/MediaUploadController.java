package com.vietfriendly.controller;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.BillingAndProfileService;
import com.vietfriendly.service.BiometricFaceVerifyService;
import com.vietfriendly.service.DtoMapperService;
import com.vietfriendly.service.MediaStorageService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/media")
public class MediaUploadController {

    private final MediaStorageService storageService;
    private final BillingAndProfileService billingAndProfileService;
    private final BiometricFaceVerifyService faceVerifyService;
    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final DtoMapperService dtoMapper;

    public MediaUploadController(
            MediaStorageService storageService,
            BillingAndProfileService billingAndProfileService,
            BiometricFaceVerifyService faceVerifyService,
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            DtoMapperService dtoMapper) {
        this.storageService = storageService;
        this.billingAndProfileService = billingAndProfileService;
        this.faceVerifyService = faceVerifyService;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.dtoMapper = dtoMapper;
    }

    @PostMapping(value = "/upload-photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AuthDtos.OwnUserDto uploadProfilePhoto(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "makePrimary", defaultValue = "false") boolean makePrimary) {
        if (storageService.isLikelyVideoUpload(file)) {
            MediaStorageService.StoredMediaResult stored = storageService.storeVideo(file, "videos");
            return billingAndProfileService.addPhoto(
                    principal.userId(),
                    new ProfileAndBillingDtos.AddPhotoRequest(stored.publicUrl(), makePrimary, "VIDEO", null)
            );
        }
        MediaStorageService.StoredMediaResult stored = storageService.storeImage(file, "photos");
        return billingAndProfileService.addPhoto(
                principal.userId(),
                new ProfileAndBillingDtos.AddPhotoRequest(stored.publicUrl(), makePrimary, "IMAGE", null)
        );
    }

    @PostMapping(value = "/upload-video", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AuthDtos.OwnUserDto uploadProfileVideo(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "makePrimary", defaultValue = "false") boolean makePrimary) {
        MediaStorageService.StoredMediaResult stored = storageService.storeVideo(file, "videos");
        return billingAndProfileService.addPhoto(
                principal.userId(),
                new ProfileAndBillingDtos.AddPhotoRequest(stored.publicUrl(), makePrimary, "VIDEO", null)
        );
    }

    @PostMapping(value = "/upload-voice", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public AuthDtos.OwnUserDto uploadVoiceIntro(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "durationSec", defaultValue = "10") int durationSec,
            @RequestParam(value = "transcript", required = false) String transcript) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        UserProfile profile = profileRepository.findById(principal.userId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "档案不存在"));

        MediaStorageService.StoredMediaResult stored = storageService.storeVoiceAudio(file, durationSec);
        if (profile.getVoiceIntroUrl() != null) {
            storageService.deleteLocalMediaIfManaged(profile.getVoiceIntroUrl());
        }

        profile.setVoiceIntroUrl(stored.publicUrl());
        profile.setVoiceDurationSec(durationSec);
        if (transcript != null && !transcript.isBlank()) {
            profile.setVoiceIntroText(transcript.trim());
        } else if (profile.getVoiceIntroText() == null || profile.getVoiceIntroText().isBlank()) {
            profile.setVoiceIntroText("真人麦克风原声语音名片 (" + durationSec + "s)");
        }
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);

        return dtoMapper.toOwnUserDto(user, profile);
    }

    @PostMapping(value = "/verify-face-selfie", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfileAndBillingDtos.FaceVerifyResponse verifyCameraSelfie(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam("selfie") MultipartFile selfie) {
        return faceVerifyService.verifyUploadedSelfie(principal.userId(), selfie);
    }

    @PostMapping(value = "/upload-chat-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadChatAttachment(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestParam("file") MultipartFile file) {
        MediaStorageService.StoredMediaResult stored = storageService.storeImage(file, "chat");
        return Map.of(
                "mediaUrl", stored.publicUrl(),
                "byteSize", stored.byteSize(),
                "expiresInDays", 7
        );
    }
}
