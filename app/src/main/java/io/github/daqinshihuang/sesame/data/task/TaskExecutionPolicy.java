package io.github.daqinshihuang.sesame.data.task;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.util.TaskCancelledException;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 幂等任务的统一重试入口：限制尝试次数与总耗时，并通过 {@link TimeUtil#sleep} 响应任务代际作废。
 * 只用于查询、读取授权码等可安全重复的操作；捐赠、删除、领奖等写操作不得直接接入。
 */
public final class TaskExecutionPolicy {

    @FunctionalInterface
    public interface IdempotentCall<T> {
        T call();
    }

    private TaskExecutionPolicy() {
    }

    /**
     * 重复调用直到成功、次数耗尽或超出时间预算。返回最后一次结果；若没有任何结果则抛出最后异常。
     * 时间预算只限制新尝试与退避等待，单次网络调用自身的超时仍由对应客户端负责。
     */
    public static <T> T executeIdempotent(int maxAttempts, long timeoutMs, long retryDelayMs,
                                          IdempotentCall<T> call, Predicate<T> success) {
        if (maxAttempts < 1 || timeoutMs < 0 || retryDelayMs < 0) {
            throw new IllegalArgumentException("重试次数必须大于 0，时间与等待不能为负数");
        }
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(success, "success");
        maxAttempts = PerformanceMode.retryAttempts(maxAttempts);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        T lastValue = null;
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (attempt > 1 && System.nanoTime() >= deadline) {
                break;
            }
            try {
                lastValue = call.call();
                lastError = null;
                if (success.test(lastValue)) {
                    return lastValue;
                }
            } catch (TaskCancelledException e) {
                throw e;
            } catch (RuntimeException e) {
                lastError = e;
            }
            if (attempt == maxAttempts) {
                break;
            }
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remainingMs <= 0) {
                break;
            }
            TimeUtil.sleep(Math.min(retryDelayMs, remainingMs));
        }
        if (lastValue == null && lastError != null) {
            throw lastError;
        }
        return lastValue;
    }
}
