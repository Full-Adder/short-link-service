package com.shortlink.link.shortcode;

import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 短码能力对外入口：T06 创建流程使用。
 */
@Service
@RequiredArgsConstructor
public class ShortCodeService {

    private final ShortCodeGenerator generator;
    private final CustomCodeValidator customCodeValidator;
    private final ShortCodeAllocator allocator;

    public String generateRandom() {
        return generator.generate();
    }

    public void validateCustom(String code) {
        customCodeValidator.validate(code);
    }

    /** 随机码：生成 → 落库，唯一索引冲突自动重试（最多 5 次）。 */
    public <T> T allocateRandom(Function<String, T> saveAction) {
        return allocator.allocate(saveAction);
    }
}
