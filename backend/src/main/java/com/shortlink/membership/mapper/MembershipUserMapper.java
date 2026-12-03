package com.shortlink.membership.mapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface MembershipUserMapper {

    @Select("SELECT id FROM users WHERE id = #{userId} FOR UPDATE")
    Long lockUser(@Param("userId") long userId);

    @Select("SELECT vip_expire_at FROM users WHERE id = #{userId}")
    LocalDateTime selectVipExpireAt(@Param("userId") long userId);

    @Update("UPDATE users SET vip_expire_at = #{expireAt} WHERE id = #{userId}")
    int updateVipExpireAt(@Param("userId") long userId, @Param("expireAt") LocalDateTime expireAt);
}
