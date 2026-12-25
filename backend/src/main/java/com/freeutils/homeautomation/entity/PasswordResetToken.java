package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "hae_password_reset_tokens", indexes = {
        @Index(name = "idx_prt_token_hash", columnList = "prt_token_hash", unique = true),
        @Index(name = "idx_prt_user_expires", columnList = "prt_user_id, prt_expires_at")
})
public class PasswordResetToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "prt_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prt_user_id", nullable = false)
    private User user;

    /** SHA-256 hash of the raw reset token. Raw token is never stored. */
    @Column(name = "prt_token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "prt_expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "prt_used_at")
    private Instant usedAt;

    @Column(name = "prt_created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "prt_request_ip", length = 45)
    private String requestIp;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getUsedAt() { return usedAt; }
    public void setUsedAt(Instant usedAt) { this.usedAt = usedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public String getRequestIp() { return requestIp; }
    public void setRequestIp(String requestIp) { this.requestIp = requestIp; }

    public boolean isUsed() { return usedAt != null; }
    public boolean isExpired(Instant now) { return expiresAt.isBefore(now); }
}
