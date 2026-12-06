package com.shortlink.link.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shortlink.link.entity.ShortLink;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface ShortLinkMapper extends BaseMapper<ShortLink> {

    /** 池位并发锁锚点（D2）：锁 users 行，事务内完成 COUNT → 判定 → 写入。 */
    @Select("SELECT id FROM users WHERE id = #{userId} FOR UPDATE")
    Long lockUserRow(@Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM short_links WHERE user_id = #{userId}")
    long countByUser(@Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM short_links WHERE user_id = #{userId} "
            + "AND (status = 'DELETED' OR (status = 'ACTIVE' AND expires_at IS NOT NULL AND expires_at <= #{now}))")
    long countRestorable(@Param("userId") long userId, @Param("now") LocalDateTime now);

    /** 池满时取「失效时间最早」的槽位并加锁（03 §5.4）：删除取 deleted_at，过期取 expires_at。 */
    @Select("SELECT * FROM short_links WHERE user_id = #{userId} "
            + "AND (status = 'DELETED' OR (status = 'ACTIVE' AND expires_at IS NOT NULL AND expires_at <= #{now})) "
            + "ORDER BY CASE WHEN status = 'DELETED' THEN deleted_at ELSE expires_at END ASC LIMIT 1 FOR UPDATE")
    ShortLink selectReusableCandidate(@Param("userId") long userId, @Param("now") LocalDateTime now);

    @Select("SELECT vip_expire_at FROM users WHERE id = #{userId}")
    LocalDateTime selectVipExpireAt(@Param("userId") long userId);

    @Select("SELECT status FROM users WHERE id = #{userId}")
    String selectUserStatus(@Param("userId") long userId);

    @Select("SELECT * FROM short_links WHERE code = #{code}")
    ShortLink selectByCode(@Param("code") String code);

    /** C-M4：续期 / 状态流转前锁行，保证「读 expires_at → 计算 → 写」在同一锁内完成。 */
    @Select("SELECT * FROM short_links WHERE id = #{id} FOR UPDATE")
    ShortLink selectByIdForUpdate(@Param("id") long id);

    @Delete("DELETE FROM link_click_daily WHERE link_id = #{linkId}")
    int deleteDailyByLinkId(@Param("linkId") long linkId);

    @org.apache.ibatis.annotations.Update(
            "UPDATE short_links SET click_count = click_count + #{delta} WHERE id = #{linkId}")
    int incrementClickCount(@Param("linkId") long linkId, @Param("delta") long delta);

    @org.apache.ibatis.annotations.Insert(
            "INSERT INTO link_click_daily (link_id, stat_date, click_count) "
                    + "VALUES (#{linkId}, #{statDate}, #{delta}) "
                    + "ON DUPLICATE KEY UPDATE click_count = click_count + #{delta}")
    int upsertDailyClick(@Param("linkId") long linkId,
                         @Param("statDate") java.time.LocalDate statDate,
                         @Param("delta") long delta);
}
