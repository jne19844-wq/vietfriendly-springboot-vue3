package com.vietfriendly.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "social_identities", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"provider", "subject_hash"}),
        @UniqueConstraint(columnNames = {"provider", "user_id"})
})
public class SocialIdentity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 12)
    private String provider;
    @Column(name = "subject_hash", nullable = false, length = 64)
    private String subjectHash;
    @Column(name = "user_id", nullable = false)
    private Long userId;

    protected SocialIdentity() {}

    public SocialIdentity(String provider, String subjectHash, Long userId) {
        this.provider = provider;
        this.subjectHash = subjectHash;
        this.userId = userId;
    }

    public Long getUserId() { return userId; }
}
