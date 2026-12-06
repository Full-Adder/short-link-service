package com.shortlink.common.web;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行（C-H4）。
 * 缓存失效若在 commit 之前执行，并发读请求会在「DEL 之后、commit 之前」回填旧快照并存活整个 TTL。
 * 统一把失效动作推迟到 afterCommit；不在事务内时立即执行。
 */
@Slf4j
@Component
public class AfterCommitExecutor {

    private final ScheduledExecutorService scheduler = new ScheduledThreadPoolExecutor(1, runnable -> {
        Thread thread = new Thread(runnable, "after-commit-executor");
        thread.setDaemon(true);
        return thread;
    });

    /** 在当前事务提交后执行；无事务时立即执行。 */
    public void run(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    /** 延迟双删：提交后再延迟 delayMillis 执行一次，覆盖回填发生在首次 DEL 之后的窄窗口。 */
    public void runDelayed(Runnable action, long delayMillis) {
        try {
            scheduler.schedule(action, delayMillis, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            log.warn("延迟任务调度失败: {}", ex.getMessage());
        }
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }
}
