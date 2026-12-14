package com.askpath.session.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 访客会话实体，对应 guest_session 表。
 */
@TableName("guest_session")
public class GuestSession {
    @TableId(type = IdType.AUTO)
    private Long id; // 访客会话主键，后续用于关联简历和面试数据
    private String tokenHash; // 浏览器凭证的 SHA-256 哈希，不保存凭证明文
    private LocalDateTime createdAt; // 会话创建时间
    private LocalDateTime lastSeenAt; // 最近一次访问时间
    private LocalDateTime expiresAt; // 会话过期时间

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
}