package com.vietfriendly.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;

@Entity
@Table(name = "user_profiles")
public class UserProfile {
    @Id
    @Column(name = "user_id")
    private Long userId;

    @OneToOne(fetch = FetchType.EAGER)
    @MapsId
    @JoinColumn(name = "user_id")
    private User user;

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @Column(nullable = false, length = 64)
    private String nickname;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    @Column(nullable = false, length = 24)
    private String gender = "FEMALE"; // FEMALE, MALE, TRANS_FEMALE

    @Column(nullable = false, length = 64)
    private String seeking = "FEMALE";

    @Column(name = "seeking_city", nullable = false, length = 64)
    private String seekingCity = "ALL";

    @Column(name = "identity_tag", nullable = false, length = 24)
    private String identityTag = "LOCAL"; // LOCAL, EXPAT, VIET_KIEU, TRAVELER

    @Column(nullable = false, length = 64)
    private String city = "Ho Chi Minh City";

    @Column(length = 64)
    private String district;

    @Column(name = "hometown_city", length = 64)
    private String hometownCity;

    @Column(name = "height_cm")
    private Integer heightCm;

    @Column(name = "weight_kg")
    private Integer weightKg;

    @Column(length = 64)
    private String education;

    @Column(name = "has_children", nullable = false)
    private boolean hasChildren = false;

    @Column(nullable = false, length = 128)
    private String languages = "vi,en";

    @Column(length = 128)
    private String occupation;

    @Column(nullable = false, length = 1000)
    private String bio = "";

    @Column(name = "is_face_verified", nullable = false)
    private boolean faceVerified = false;

    @Column(name = "voice_intro_url", length = 500)
    private String voiceIntroUrl;

    @Column(name = "voice_intro_text", length = 500)
    private String voiceIntroText;

    @Column(name = "voice_duration_sec", nullable = false)
    private int voiceDurationSec = 0;

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public int calculateAge() {
        if (this.birthDate == null) return 22;
        return Period.between(this.birthDate, LocalDate.now()).getYears();
    }

    // Getters & Setters
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getSeeking() { return seeking; }
    public void setSeeking(String seeking) { this.seeking = seeking; }
    public String getSeekingCity() { return seekingCity; }
    public void setSeekingCity(String seekingCity) { this.seekingCity = seekingCity; }
    public String getIdentityTag() { return identityTag; }
    public void setIdentityTag(String identityTag) { this.identityTag = identityTag; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getHometownCity() { return hometownCity; }
    public void setHometownCity(String hometownCity) { this.hometownCity = hometownCity; }
    public Integer getHeightCm() { return heightCm; }
    public void setHeightCm(Integer heightCm) { this.heightCm = heightCm; }
    public Integer getWeightKg() { return weightKg; }
    public void setWeightKg(Integer weightKg) { this.weightKg = weightKg; }
    public String getEducation() { return education; }
    public void setEducation(String education) { this.education = education; }
    public boolean isHasChildren() { return hasChildren; }
    public void setHasChildren(boolean hasChildren) { this.hasChildren = hasChildren; }
    public String getLanguages() { return languages; }
    public void setLanguages(String languages) { this.languages = languages; }
    public String getOccupation() { return occupation; }
    public void setOccupation(String occupation) { this.occupation = occupation; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public boolean isFaceVerified() { return faceVerified; }
    public void setFaceVerified(boolean faceVerified) { this.faceVerified = faceVerified; }
    public String getVoiceIntroUrl() { return voiceIntroUrl; }
    public void setVoiceIntroUrl(String voiceIntroUrl) { this.voiceIntroUrl = voiceIntroUrl; }
    public String getVoiceIntroText() { return voiceIntroText; }
    public void setVoiceIntroText(String voiceIntroText) { this.voiceIntroText = voiceIntroText; }
    public int getVoiceDurationSec() { return voiceDurationSec; }
    public void setVoiceDurationSec(int voiceDurationSec) { this.voiceDurationSec = voiceDurationSec; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
