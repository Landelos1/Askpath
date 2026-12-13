package com.askpath.session.mapper;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.askpath.session.entity.GuestSession;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 访客会话数据库操作。
 */
public interface GuestSessionMapper extends BaseMapper<GuestSession> {
    /** 根据凭证哈希查询访客会话。 */
    default GuestSession findByTokenHash(String tokenHash) {
        return selectOne(Wrappers.<GuestSession>lambdaQuery()
                .eq(GuestSession::getTokenHash, tokenHash));
    }

    /** 锁定过期会话，避免清理期间再次刷新。 */
    @Select("SELECT id FROM guest_session WHERE expires_at <= #{now} FOR UPDATE")
    List<Long> findExpiredIdsForUpdate(@Param("now") LocalDateTime now);

}
