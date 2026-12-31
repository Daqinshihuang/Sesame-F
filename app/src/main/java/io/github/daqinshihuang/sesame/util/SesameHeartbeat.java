package io.github.daqinshihuang.sesame.util;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * 模块统一后台心跳。
 *
 * <p>此前账号切换检查与账号定时任务各起一条 3 秒定时线程，两条线程会各自唤醒、各读一次同一份
 * 配置文件，宿主后台即使完全空闲也每 3 秒被叫醒两次。这里把周期性 tick 收敛到单个守护线程：
 * <ul>
 *   <li>串行执行，避免两个 tick 并发读写同一份配置；</li>
 *   <li>有生效的定时配置时保持 3 秒精度；全部空闲时降到 {@link #IDLE_INTERVAL_MS}，
 *       少唤醒一次就少一次 CPU 与磁盘活动；</li>
 *   <li>按「上一轮结束」计算下一次延迟，tick 本身变慢也不会堆叠任务。</li>
 * </ul>
 *
 * <p>纯 Java、无 Android 依赖，线程安全。
 */
public final class SesameHeartbeat {

    /** 有活动配置时的心跳间隔（毫秒），与原有定时精度一致。 */
    public static final long BUSY_INTERVAL_MS = 3_000L;
    /** 无活动配置时的空闲心跳间隔（毫秒）；分钟级定时最多延迟这么多，且仍按区间判定不会漏触发。 */
    public static final long IDLE_INTERVAL_MS = 12_000L;

    private static final List<Task> TASKS = new CopyOnWriteArrayList<>();
    private static volatile ScheduledExecutorService scheduler;
    private static volatile ScheduledFuture<?> nextRun;
    /** 是否已有一轮排入队列、尚未开始 */
    private static boolean queued;
    /** 是否正在执行一轮 */
    private static boolean running;
    /** 执行中又注册了新 tick：本轮结束后立刻补跑一轮，让新 tick 不必等到空闲间隔 */
    private static boolean pendingKick;

    private SesameHeartbeat() {
    }

    /** 按当前是否存在活动配置选择下一轮间隔：空闲降频，忙时保持原精度。 */
    public static long nextInterval(boolean anyActive) {
        return anyActive ? BUSY_INTERVAL_MS : IDLE_INTERVAL_MS;
    }

    /**
     * 注册一个周期性 tick（按名称幂等）。
     *
     * @param name   唯一标识，重复注册同一名称会替换原任务
     * @param tick   每轮执行的动作，异常会被吞掉以免影响其它 tick
     * @param active 是否处于「有活动配置」状态，用于心跳自适应降频；为 null 时按常驻活动处理
     */
    public static synchronized void register(String name, Runnable tick, BooleanSupplier active) {
        if (name == null || name.isEmpty() || tick == null) {
            return;
        }
        Task task = new Task(name, tick, active);
        for (int i = 0; i < TASKS.size(); i++) {
            if (TASKS.get(i).name.equals(name)) {
                TASKS.set(i, task);
                return;
            }
        }
        TASKS.add(task);
        if (scheduler == null) {
            scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread thread = new Thread(r, "sesame-heartbeat");
                    thread.setDaemon(true);
                    return thread;
                }
            });
        }
        // 与原 scheduleWithFixedDelay(tick, 0, ...) 一致：注册后尽快跑第一轮。
        // 只在没有排入/正在跑的一轮时才补一次立即执行；执行中注册则记 pendingKick，
        // 由正在跑的那一轮结束后立刻补跑——否则每条注册都各自 execute 一次，
        // finally 里再各自续链，会留下多条互不相让的定时链，心跳周期翻倍。
        boolean kick;
        synchronized (SesameHeartbeat.class) {
            if (running) {
                pendingKick = true;
                kick = false;
            } else if (queued) {
                kick = false;
            } else {
                if (nextRun != null) {
                    nextRun.cancel(false);
                    nextRun = null;
                }
                queued = true;
                kick = true;
            }
        }
        if (kick) {
            scheduler.execute(SesameHeartbeat::runCycle);
        }
    }

    /** 当前已注册的 tick 数量，供诊断与单测使用。 */
    public static int taskCount() {
        return TASKS.size();
    }

    private static void runCycle() {
        synchronized (SesameHeartbeat.class) {
            queued = false;
            running = true;
        }
        boolean anyActive = false;
        try {
            for (Task task : TASKS) {
                if (task.isActive()) {
                    anyActive = true;
                    break;
                }
            }
            for (Task task : TASKS) {
                try {
                    task.tick.run();
                } catch (Throwable t) {
                    try {
                        Log.err("SesameHeartbeat", "tick err: " + task.name, t);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            try {
                Log.err("SesameHeartbeat", "cycle err:", t);
            } catch (Throwable ignored) {
            }
        } finally {
            ScheduledExecutorService pool = scheduler;
            if (pool != null && !pool.isShutdown()) {
                try {
                    synchronized (SesameHeartbeat.class) {
                        running = false;
                        long delay;
                        if (pendingKick) {
                            pendingKick = false;
                            delay = 0L;
                        } else {
                            delay = nextInterval(anyActive);
                        }
                        nextRun = pool.schedule(SesameHeartbeat::runCycle,
                                delay, TimeUnit.MILLISECONDS);
                    }
                } catch (Throwable ignored) {
                }
            } else {
                synchronized (SesameHeartbeat.class) {
                    running = false;
                    queued = false;
                }
            }
        }
    }

    private static final class Task {
        final String name;
        final Runnable tick;
        final BooleanSupplier active;

        Task(String name, Runnable tick, BooleanSupplier active) {
            this.name = name;
            this.tick = tick;
            this.active = active;
        }

        boolean isActive() {
            if (active == null) {
                return true;
            }
            try {
                return Boolean.TRUE.equals(active.getAsBoolean());
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
