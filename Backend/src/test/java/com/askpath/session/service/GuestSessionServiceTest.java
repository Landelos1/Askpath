package com.askpath.session.service;

import com.askpath.session.config.SessionProperties;
import com.askpath.session.entity.GuestSession;
import com.askpath.session.mapper.GuestSessionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GuestSessionServiceTest {
    @Mock
    private GuestSessionMapper mapper;

    private GuestSessionService service;

    @BeforeEach
    void setUp() {
        SessionProperties properties = new SessionProperties();
        properties.setTtl(Duration.ofDays(180));
        service = new GuestSessionService(mapper, properties, mock(org.springframework.jdbc.core.JdbcTemplate.class));
    }

    @Test
    void createsSessionAndStoresOnlyTokenHash() throws Exception {
        when(mapper.insert(any(GuestSession.class))).thenAnswer(invocation -> {
            ((GuestSession) invocation.getArgument(0)).setId(7L);
            return 1;
        });

        GuestSessionService.ResolvedSession result = service.resolve(null);

        ArgumentCaptor<GuestSession> captor = ArgumentCaptor.forClass(GuestSession.class);
        verify(mapper).insert(captor.capture());
        GuestSession saved = captor.getValue();
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(result.token().getBytes(StandardCharsets.UTF_8)));

        assertEquals(7L, result.id());
        assertEquals(expectedHash, saved.getTokenHash());
        assertNotEquals(result.token(), saved.getTokenHash());
        assertEquals(result.expiresAt(), saved.getExpiresAt());
    }

    @Test
    void reusesAndExtendsAnActiveSession() {
        String token = "existing-opaque-token";
        GuestSession existing = new GuestSession();
        existing.setId(12L);
        existing.setCreatedAt(LocalDateTime.now().minusDays(2));
        existing.setExpiresAt(LocalDateTime.now().plusDays(20));
        when(mapper.findByTokenHash(any(String.class))).thenReturn(existing);
        when(mapper.updateById(existing)).thenReturn(1);

        GuestSessionService.ResolvedSession result = service.resolve(token);

        assertEquals(token, result.token());
        assertEquals(12L, result.id());
        assertTrue(result.expiresAt().isAfter(LocalDateTime.now().plusDays(179)));
        verify(mapper, never()).insert(any(GuestSession.class));
        verify(mapper).updateById(existing);
    }
}