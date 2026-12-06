package com.shortlink.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 对外时间统一为带时区的 ISO 8601（如 2026-12-04T00:20:00+08:00）。
 * 库内是 DATETIME（无时区），因此序列化时补服务器时区，反序列化时还原为本地时间。
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter LOCAL_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /**
     * 兼容「无冒号偏移」形状（如 2026-12-04T15:30:00+0800）。
     * ISO_OFFSET_DATE_TIME 只接受 +08:00，而部分日期组件（如 dayjs 的 ZZ）会输出 +0800，
     * 不兼容时 Jackson 直接抛 HttpMessageNotReadableException，前端只看到「参数错误」。
     */
    private static final DateTimeFormatter COMPACT_OFFSET_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]xx");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer dateTimeCustomizer(
            @Value("${app.time-zone:Asia/Shanghai}") String timeZone) {
        ZoneId zone = ZoneId.of(timeZone);

        JsonSerializer<LocalDateTime> serializer = new JsonSerializer<>() {
            @Override
            public void serialize(LocalDateTime value, JsonGenerator gen, SerializerProvider serializers)
                    throws IOException {
                gen.writeString(value.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            }
        };

        JsonDeserializer<LocalDateTime> deserializer = new JsonDeserializer<>() {
            @Override
            public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String text = p.getText().trim();
                try {
                    return OffsetDateTime.parse(text).atZoneSameInstant(zone).toLocalDateTime();
                } catch (DateTimeParseException ignored) {
                    // 兼容无冒号偏移（+0800），见 COMPACT_OFFSET_FORMATTER
                }
                try {
                    return OffsetDateTime.parse(text, COMPACT_OFFSET_FORMATTER)
                            .atZoneSameInstant(zone).toLocalDateTime();
                } catch (DateTimeParseException ignored) {
                    // 兼容前端直接提交本地时间（无偏移）的场景
                    return LocalDateTime.parse(text, LOCAL_FORMATTER);
                }
            }
        };

        return builder -> builder
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .serializerByType(LocalDateTime.class, serializer)
                .deserializerByType(LocalDateTime.class, deserializer);
    }
}
