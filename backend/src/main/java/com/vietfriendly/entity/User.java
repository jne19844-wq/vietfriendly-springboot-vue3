package com.vietfriendly.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;
import java.time.LocalDateTime;

@Entity
@DynamicUpdate
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 190)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "phone_vn", length = 32)
    private String phoneVn;

    @Column(name = "phone_verified", nullable = false)
    private boolean phoneVerified = false;

    @Column(nullable = false, length = 20)
    private String role = "USER"; // USER, ADMIN

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE"; // ACTIVE, BANNED

    @Column(nullable = false, length = 20)
    private String tier = "FREE"; // FREE, VIP, TRIAL

    @Column(name = "vip_expires_at")
    private LocalDateTime vipExpiresAt;

    @Column(name = "boost_expires_at")
    private LocalDateTime boostExpiresAt;

    @Column(name = "stealth_online", nullable = false)
    private boolean stealthOnline = false;

    @Column(name = "stealth_reg_date", nullable = false)
    private boolean stealthRegDate = false;

    @Column(name = "stealth_footprint", nullable = false)
    private boolean stealthFootprint = false;

    @Column(name = "message_alerts", nullable = false)
    private boolean messageAlerts;

    @Column(name = "show_unread_badge", nullable = false)
    private boolean showUnreadBadge = true;

    @Column(name = "show_message_preview", nullable = false)
    private boolean showMessagePreview = true;

    @Column(name = "app_rating")
    private Integer appRating;

    public boolean isMessageAlerts() { return messageAlerts; }
    public void setMessageAlerts(boolean value) { messageAlerts = value; }
    public boolean isShowUnreadBadge() { return showUnreadBadge; }
    public void setShowUnreadBadge(boolean value) { showUnreadBadge = value; }
    public boolean isShowMessagePreview() { return showMessagePreview; }
    public void setShowMessagePreview(boolean value) { showMessagePreview = value; }
    public Integer getAppRating() { return appRating; }
    public void setAppRating(Integer value) { appRating = value; }

    @Embedded
    @JsonIgnore
    private NearbyLocation nearby;

    public NearbyLocation activeLocation(long now) {
        return nearby != null && nearby.activeAt(now) ? nearby : null;
    }

    public void setNearby(NearbyLocation nearby) { this.nearby = nearby; }

    @Column(name = "last_online_at", nullable = false)
    private LocalDateTime lastOnlineAt = LocalDateTime.now();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 0;

    public boolean isActiveVip() {
        if ("ADMIN".equalsIgnoreCase(this.role)) return true;
        if (!"VIP".equalsIgnoreCase(this.tier) && !"TRIAL".equalsIgnoreCase(this.tier)) return false;
        return this.vipExpiresAt == null || this.vipExpiresAt.isAfter(LocalDateTime.now());
    }

    public boolean isActiveBoosted() {
        return this.boostExpiresAt != null && this.boostExpiresAt.isAfter(LocalDateTime.now());
    }

    // Getters & Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getPhoneVn() { return phoneVn; }
    public void setPhoneVn(String phoneVn) { this.phoneVn = phoneVn; }
    public boolean isPhoneVerified() { return phoneVerified; }
    public void setPhoneVerified(boolean phoneVerified) { this.phoneVerified = phoneVerified; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTier() { return tier; }
    public void setTier(String tier) { this.tier = tier; }
    public LocalDateTime getVipExpiresAt() { return vipExpiresAt; }
    public void setVipExpiresAt(LocalDateTime vipExpiresAt) { this.vipExpiresAt = vipExpiresAt; }
    public LocalDateTime getBoostExpiresAt() { return boostExpiresAt; }
    public void setBoostExpiresAt(LocalDateTime boostExpiresAt) { this.boostExpiresAt = boostExpiresAt; }
    public boolean isStealthOnline() { return stealthOnline; }
    public void setStealthOnline(boolean stealthOnline) { this.stealthOnline = stealthOnline; }
    public boolean isStealthRegDate() { return stealthRegDate; }
    public void setStealthRegDate(boolean stealthRegDate) { this.stealthRegDate = stealthRegDate; }
    public boolean isStealthFootprint() { return stealthFootprint; }
    public void setStealthFootprint(boolean stealthFootprint) { this.stealthFootprint = stealthFootprint; }
    public LocalDateTime getLastOnlineAt() { return lastOnlineAt; }
    public void setLastOnlineAt(LocalDateTime lastOnlineAt) { this.lastOnlineAt = lastOnlineAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public int getTokenVersion() { return tokenVersion; }
    public void setTokenVersion(int tokenVersion) { this.tokenVersion = tokenVersion; }
    public void bumpTokenVersion() { this.tokenVersion = this.tokenVersion + 1; }
}
