package com.askpath.session.service;

import com.askpath.session.config.SessionProperties;
import com.askpath.session.entity.GuestSession;
import com.askpath.session.mapper.GuestSessionMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 处理访客会话的创建、恢复和过期清理。
 */
@Service
public class GuestSessionService {
    private final GuestSessionMapper mapper;
    private final SessionProperties properties;
    private final JdbcTemplate jdbc;
    private final SecureRandom secureRandom = new SecureRandom();

    public GuestSessionService(GuestSessionMapper mapper, SessionProperties properties, JdbcTemplate jdbc) {
        this.mapper = mapper;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    /**
     * 根据浏览器凭证恢复访客会话；凭证不存在或已过期时创建新会话。
     * @param presentedToken 浏览器携带的访客凭证，首次访问时可能为空
     * @return 当前会话及用于写入 Cookie 的凭证
     */
    public ResolvedSession resolve(String presentedToken) {
        LocalDateTime now = LocalDateTime.now();
        // 数据库只保存凭证的哈希，用相同算法计算后查找已有会话。
        if (presentedToken != null && !presentedToken.isBlank()) {
            GuestSession existing = mapper.findByTokenHash(sha256(presentedToken));
            if (existing != null && existing.getExpiresAt().isAfter(now)) {
                // 每次访问都刷新有效期，连续 180 天未访问才会过期。
                existing.setLastSeenAt(now);
                existing.setExpiresAt(now.plus(properties.getTtl()));
                mapper.updateById(existing);
                return new ResolvedSession(existing.getId(), existing.getCreatedAt(), existing.getExpiresAt(), presentedToken);
            }
        }

        // 首次访问或旧会话失效时，生成随机凭证并保存对应哈希。
        String token = newToken();
        GuestSession created = new GuestSession();
        created.setTokenHash(sha256(token));
        created.setCreatedAt(now);
        created.setLastSeenAt(now);
        created.setExpiresAt(now.plus(properties.getTtl()));
        mapper.insert(created);
        return new ResolvedSession(created.getId(), created.getCreatedAt(), created.getExpiresAt(), token);
    }

    /** 每天清理过期会话及其简历、面试和建议记录。 */
    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void removeExpiredSessions() {
        LocalDateTime now = LocalDateTime.now();
        for (Long guestId : mapper.findExpiredIdsForUpdate(now)) {
            // 先清理子记录，再删除访客，避免留下无法访问的资料。
            jdbc.update("DELETE FROM interview_message WHERE interview_id IN (SELECT id FROM interview WHERE guest_id=?)", guestId);
            jdbc.update("DELETE FROM interview WHERE guest_id=?", guestId);
            jdbc.update("DELETE FROM resume_advice_message WHERE resume_id IN (SELECT id FROM resume WHERE guest_id=?)", guestId);
            jdbc.update("DELETE FROM resume WHERE guest_id=?", guestId);
            mapper.deleteById(guestId);
        }
    }

    // 生成 32 字节随机凭证，使用 URL 安全的 Base64 编码。
    private String newToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 计算凭证哈希，数据库不存储凭证明文。 */
    private String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    /** 当前请求解析出的会话信息，token 仅用于写入 Cookie。 */
    public record ResolvedSession(Long id, LocalDateTime createdAt, LocalDateTime expiresAt, String token) {}
}