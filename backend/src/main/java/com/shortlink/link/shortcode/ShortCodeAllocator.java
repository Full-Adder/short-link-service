package com.shortlink.link.shortcode;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * 随机短码「生成 → 落库 → 冲突重试」（D1）。
 * 唯一索引是最终防线；最多重试 5 次，仍冲突说明生成空间异常 / 池不可用，返回 1000 并记录 ERROR。
 * 调用方负责在事务内传入真正的 INSERT 动作（T06）；重试发生在同一事务内，MySQL 唯一冲突不会终止事务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ShortCodeAllocator {

    static final int MAX_ATTEMPTS = 5;

    private final ShortCodeGenerator generator;
    private final CustomCodeValidator customCodeValidator;

    /**
     * 调用方负责在事务内传入真正的 INSERT 动作（T06）。
     * 约束（C-M15'）：saveAction 不能是被 @Transactional 代理的方法——否则 DuplicateKeyException
     * 会穿过代理边界把外层事务标记为 rollback-only。
     */
    public <T> T allocate(Function<String, T> saveAction) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String code = nextNonReservedCode();
            try {
                return saveAction.apply(code);
            } catch (DuplicateKeyException ex) {
                log.warn("随机短码冲突，第 {}/{} 次重试: code={}", attempt, MAX_ATTEMPTS, code);
            }
        }
        log.error("随机短码连续冲突 {} 次，放弃本次创建（随机码空间异常或生成器故障）", MAX_ATTEMPTS);
        throw new BizException(ErrorCode.SYSTEM_ERROR);
    }

    /** 随机码同样不得落在保留字上：长度配置 ≥ 8 时可能与真实单段路由冲突。 */
    private String nextNonReservedCode() {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            String code = generator.generate();
            if (!customCodeValidator.isReserved(code)) {
                return code;
            }
        }
        throw new BizException(ErrorCode.SYSTEM_ERROR);
    }
}
