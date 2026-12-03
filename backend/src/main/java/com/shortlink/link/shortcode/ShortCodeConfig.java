package com.shortlink.link.shortcode;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ShortCodeProperties.class)
public class ShortCodeConfig {
}
