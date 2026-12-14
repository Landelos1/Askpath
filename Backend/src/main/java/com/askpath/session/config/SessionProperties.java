package com.askpath.session.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 访客会话配置，对应 application.yml 中的 app.session。
 */
@ConfigurationProperties(prefix = "app.session")
public class SessionProperties {
    private String cookieName = "ASKPATH_SESSION"; // 保存访客凭证的 Cookie 名称
    private Duration ttl = Duration.ofDays(180); // 会话空闲有效期
    private boolean secure; // 是否仅允许通过 HTTPS 发送 Cookie

    public String getCookieName() { return cookieName; }
    public void setCookieName(String cookieName) { this.cookieName = cookieName; }
    public Duration getTtl() { return ttl; }
    public void setTtl(Duration ttl) { this.ttl = ttl; }
    public boolean isSecure() { return secure; }
    public void setSecure(boolean secure) { this.secure = secure; }
}