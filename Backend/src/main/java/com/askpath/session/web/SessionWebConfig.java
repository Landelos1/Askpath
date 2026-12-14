package com.askpath.session.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册访客会话拦截器。
 */
@Configuration
public class SessionWebConfig implements WebMvcConfigurer {
    private final GuestSessionInterceptor interceptor;

    public SessionWebConfig(GuestSessionInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    /** 对 /api 下的接口启用访客会话处理。 */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/**");
    }
}