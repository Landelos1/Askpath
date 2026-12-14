package com.askpath.session.web;

import com.askpath.session.service.GuestSessionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 访客会话相关接口。
 */
@RestController
public class GuestSessionController {
    /**
     * 返回当前访客会话信息，凭证只写入 Cookie，不放入响应体。
     */
    @GetMapping("/api/session")
    public SessionResponse current(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE)
                                   GuestSessionService.ResolvedSession session) {
        return new SessionResponse(true, session.expiresAt());
    }

    /** 返回会话是否有效及过期时间。 */
    public record SessionResponse(boolean active, LocalDateTime expiresAt) {}
}