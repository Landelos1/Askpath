package com.askpath.session.web;

import com.askpath.session.config.SessionProperties;
import com.askpath.session.service.GuestSessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.Arrays;

/**
 * 在接口请求进入前恢复访客会话，并刷新浏览器 Cookie。
 */
@Component
public class GuestSessionInterceptor implements HandlerInterceptor {
    public static final String SESSION_ATTRIBUTE = "guestSession"; // 当前请求中的会话属性名

    private final GuestSessionService sessionService;
    private final SessionProperties properties;

    public GuestSessionInterceptor(GuestSessionService sessionService, SessionProperties properties) {
        this.sessionService = sessionService;
        this.properties = properties;
    }

    /** 从 Cookie 解析会话，供后续接口读取。 */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 预检请求不创建访客会话。
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        // 从 Cookie 读取凭证；首次访问可能还没有 Cookie。
        String token = request.getCookies() == null ? null : Arrays.stream(request.getCookies())
                .filter(cookie -> properties.getCookieName().equals(cookie.getName()))
                .map(jakarta.servlet.http.Cookie::getValue)
                .findFirst()
                .orElse(null);

        // 恢复或创建会话，将结果放入当前请求供接口使用。
        GuestSessionService.ResolvedSession session = sessionService.resolve(token);
        request.setAttribute(SESSION_ATTRIBUTE, session);
        // 刷新浏览器 Cookie 的有效期，HttpOnly 阻止 JavaScript 直接读取凭证。
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(properties.getCookieName(), session.token())
                .httpOnly(true)
                .secure(properties.isSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.between(java.time.LocalDateTime.now(), session.expiresAt()))
                .build()
                .toString());
        return true;
    }
}