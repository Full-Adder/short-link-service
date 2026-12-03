package com.shortlink.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus Mapper 扫描：统一放在各模块 mapper 包下。
 */
@Configuration
@MapperScan("com.shortlink.**.mapper")
public class MybatisPlusConfig {
}
