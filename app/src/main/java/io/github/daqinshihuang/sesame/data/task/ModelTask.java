package io.github.daqinshihuang.sesame.data.task;

import static io.github.daqinshihuang.sesame.model.normal.base.BaseModel.taskRpcRequest;

import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.HostCrashReporter;
import io.github.daqinshihuang.sesame.util.JankTrace;
import io.github.daqinshihuang.sesame.util.ServerGuard;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;
import lombok.Getter;
import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.ModelType;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.model.task.friend.FriendOperationBus;
import io.github.daqinshihuang.sesame.rpc.RpcStats;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.ModuleStats;
import io.github.daqinshihuang.sesame.util.NotificationUtil;
import io.github.daqinshihuang.sesame.util.RunGeneration;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TaskCancelledException;
import io.github.daqinshihuang.sesame.util.TodayLedger;
import io.github.daqinshihuang.sesame.util.TimeUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public abstract class ModelTask extends Model {

    /**
     * 正在运行的模型任务：模型实例 → 本次运行记录。
     * <p>key 是模型实例（同一实例的下一代会复用同一个 key），value 记录代际号与线程。
     */
    private static final Map<ModelTask, TaskRun> MAIN_TASK_MAP = new ConcurrentHashMap<>();

    /** 一次模型运行的记录 */
    private static final class TaskRun {

        /** 本次运行的代际号 */
        final long generation;
        /** 真正跑起来的线程；线程池异步提交，起来之前为 null */
        volatile Thread thread;
        /** 线程是否已经起来过（起来过又退出才算结束） */
        volatile boolean started;
        /** 本轮是否持有全局并发闸门槽位：启动成功由 mainRunnable 收尾归还，未启动由派发方归还 */
        volatile boolean holdSlot;

        TaskRun(long generation) {
            this.generation = generation;
        }
    }

    /** 本模型的代际编号：stopTask 递增，旧代在下一个检查点作废退出，无需 join 阻塞调用方 */
    private volatile long generation = 0;

    /**
     * 起跑前登记的运行记录：{@link #startTask} 同步写入，线程真正开始时回填线程。
     * <p>必须与「线程开始」解耦：线程池是异步的，若等到线程真正跑起来才登记，
     * 登记与「本轮是否已结束」的判断之间会有空窗，调度器可能误判任务已全部结束。
     */
    private volatile TaskRun startRun;

    /** 执行槽（只限本实例；重载后是新对象，跨实例靠代际令牌在检查点退出）：抢不到即放弃，不用实例锁 */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** 「上一代未退出」日志节流时间戳：调度每 500ms 重试一次，只在 60 秒内记首条 */
    private volatile long lastStaleSkipLogAt = 0L;

    private static final int MODEL_COUNT = Math.max(getModelArray().length, 1);

    /**
     * 是否正在「派发一轮任务」。
     * <p>一轮任务里模型是逐个起跑的（异步模型之间有短暂派发间隔），
     * 前一个模型刚结束、后一个还没起跑的那一小段时间里，线程表也是空的。
     * 若只看线程表，切号会在这段空窗里误判「本轮已跑完」，
     * 于是把后面还没跑的模型连同这一轮一起丢掉，账号就只剩零星几个模型在跑。
     * 派发期间一律视为「本轮未完成」。
     * <p>用计数而不是布尔量：手动执行分组与定时轮次可能重叠，
     * 布尔量会被先结束的那一轮置回 false，导致提前放行。
     */
    private static final java.util.concurrent.atomic.AtomicInteger roundDispatching =
            new java.util.concurrent.atomic.AtomicInteger();

    /** 保留少量核心线程；空闲核心线程同样超时回收，避免常驻数十条线程。 */
    private static final int CORE_THREAD_COUNT = Math.min(MODEL_COUNT,
            Math.max(2, Runtime.getRuntime().availableProcessors()));

    /** 异步模型提交间隔：由自适应档位动态给出（初始 60ms，加速档 40/25ms）。 */
    private static long dispatchIntervalMs() {
        return io.github.daqinshihuang.sesame.util.AdaptiveGovernance.dispatchIntervalMs();
    }
    /**
     * 派发抖动上限：由自适应档位动态给出（初始 150ms，加速档 100/60ms）。
     * 保留小幅随机避免十几个模块以完全相同的节奏起跑形成请求尖峰，
     * 同时不再把整轮起跑摊到十秒左右。
     */
    private static long dispatchJitterMs() {
        return io.github.daqinshihuang.sesame.util.AdaptiveGovernance.dispatchJitterMs();
    }

    /**
     * 主任务线程池：上限为模型数，饱和后回退到调用线程执行。
     * <p>SynchronousQueue 不排队，故不存在「撤销已提交但尚未开始的那一轮」这种操作。
     */
    private static final ThreadPoolExecutor MAIN_THREAD_POOL = new ThreadPoolExecutor(
            CORE_THREAD_COUNT, MODEL_COUNT, 30L, TimeUnit.SECONDS, new SynchronousQueue<>(),
            new ThreadPoolExecutor.CallerRunsPolicy());

    static {
        MAIN_THREAD_POOL.allowCoreThreadTimeOut(true);
    }

    /**
     * 异步模型任务的同时运行上限改由 {@link ConcurrencyGate} 管理：
     * 默认 2，可在「配置-功能-线程数」里填 2-8，改完立即生效（下一轮派发按新值放行）。
     * <p>仍保留 2 这个保守默认值：3.9.0 曾把六路同时拉起，基座单点故障被放大成
     * 全进程卡死 → ANR → 被杀 → 重启风暴。
     */
    private static final int DEFAULT_CONCURRENT_TASKS = ConcurrencyGate.DEFAULT;

    /**
     * 获取一个并发槽位。代际作废立即放弃（避免停止后派发线程还被闸门挂着）。
     *
     * @return true=拿到槽位（此后归还责任见 {@link TaskRun#holdSlot} 注释）
     */
    private static boolean acquireTaskSlot() {
        while (!RunGeneration.isStale()) {
            // 每秒最多读一次公共配置，线程数改完最多 1 秒后对派发生效
            ConcurrencyGate.refreshFromConfig();
            try {
                if (ConcurrencyGate.tryAcquire(500L)) {
                    return true;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * 启动屏障（排查报告 P1-5）：RPC 桥未就绪前不派发任何任务，最多等 8 秒。
     * <p>屏障期间 initHandler 尚未把桥挂全局，此时派发等于让所有模块在
     * 「第一个请求必然失败/挂起」的窗口里起跑；等桥就绪后再派发，
     * 未就绪的 MTOP 模块还会被各自的短路闸门兜底。
     */
    private static void awaitRpcReadyBarrier() {
        io.github.daqinshihuang.sesame.util.RoundTelemetry.beginRound(System.currentTimeMillis());
        long deadline = System.currentTimeMillis() + 2_000L;
        boolean logged = false;
        while (!io.github.daqinshihuang.sesame.hook.ApplicationHook.isRpcBridgeReady()
                && System.currentTimeMillis() < deadline && !RunGeneration.isStale()) {
            if (!logged) {
                logged = true;
                Log.record("启动屏障⏳ RPC基座未就绪，暂缓派发本轮任务(最多等待8秒)");
            }
            try {
                Thread.sleep(300L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (logged) {
            Log.record(io.github.daqinshihuang.sesame.hook.ApplicationHook.isRpcBridgeReady()
                    ? "启动屏障✅ RPC基座已就绪，继续派发本轮"
                    : "启动屏障⏹ 等待超时，仍派发本轮(未就绪模块将自行短路跳过)");
        }
    }

    private final Map<String, ChildModelTask> childTaskMap = new ConcurrentHashMap<>();

    private ChildTaskExecutor childTaskExecutor;

    @Getter
    private final Runnable mainRunnable = new Runnable() {

        private final ModelTask task = ModelTask.this;

        @Override
        public void run() {
            // 执行槽已由 startTask 抢住；此处只取快照，stopTask 递增后本代作废
            TaskRun run = task.startRun;
            long myGen = run == null ? task.generation : run.generation;
            run.thread = Thread.currentThread();
            run.started = true;
            // 单模块执行超时兜底：正常模块几十秒到几分钟，真卡在某个不返回的调用时
            // 以往会一直占着执行槽（实测海洋卡过整 1 小时，期间整轮都没法继续）
            scheduleRoundWatchdog(task, run, myGen);
            // 绑定本代令牌：本线程的 sleep / RPC 入口据此感知作废
            RunGeneration prevGen = RunGeneration.bind(myGen, () -> task.generation);
            // 绑定本线程的账号简称：切号后全局简称会变成新账号，
            // 这里固定成本线程所属账号，避免旧账号的收尾日志被算到新账号头上
            Log.bindThreadAccountLabel(Log.getAccountLabel());
            // 静音计数分层：记下上层残留，本轮只统计自己这段
            int droppedPrev = Log.takeDroppedStaleLogCount();
            // 与执行槽配对：只有真正拿到槽的线程才计入 runningCount；同时驱动状态栏显示当前在跑的模块
            NotificationUtil.trackTaskStart(task.getName());
            ModelGroup group = task.getGroup();
            String prevModule = Log.beginModule(group == null ? null : group.getCode());
            // 崩溃时能知道最后在跑哪个模块：没有这一笔，crash 日志只有堆栈没有上下文
            HostCrashReporter.noteLastModule(group == null ? null : group.getCode());
            Log.record("执行开始-" + task.getName());
            Log.startModuleLogCount();
            // 卡顿归因：标记当前后台动作，开关关闭时是空方法
            JankTrace.mark(task.getName());
            Log.resetUnresolved();
            // 今日台账：绑定本轮实例，子任务与手工作线程只写入各自账号的这一轮
            TodayLedger.Entry ledgerEntry = TodayLedger.start(task.getName());
            TodayLedger.Scope ledgerScope = TodayLedger.bind(ledgerEntry);
            String ledgerState = TodayLedger.DONE;
            String ledgerReason = "";
            // 耗时埋点：开启本模块 RPC 统计会话（仅计数，不影响请求行为）
            RpcStats.Session rpcSession = RpcStats.begin(task.getName());
            // 净耗时起点：紧贴 run()，上面的派发/登记与下面的收尾都不计入
            long startNs = System.nanoTime();
            TimeUtil.WaitScope waitScope = TimeUtil.beginWaitScope();
            try {
                task.run();
            } catch (TaskCancelledException e) {
                // 作废/限停的原因各不相同（换号、重载、服务端限流、要求验证），原样带出来便于排障
                ledgerState = TodayLedger.CANCELLED;
                ledgerReason = e.getMessage();
                Log.record(task.getName() + "⏹" + e.getMessage() + "，本轮提前结束");
            } catch (Throwable e) {
                // 未知错误（含 Error）也只结束本模型本轮，绝不能把错误抛出线程导致后续收尾失真
                ledgerState = TodayLedger.FAILED;
                ledgerReason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                Log.printStackTrace(e);
            } finally {
                JankTrace.clear();
                // 净耗时：墙钟 - 主动等待（节流/轮次间隔/固定停留），且不含下面这些收尾动作。
                // 用 nanoTime 单调时钟，用户改系统时间或校时不会让耗时变成负数/离谱大值。
                long elapsedMs = Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
                long waitedMs = TimeUtil.endWaitScope(waitScope);
                long netMs = Math.max(0L, elapsedMs - waitedMs);
                // 中断/失败的一轮没有完整业务逻辑，台账里不写耗时，今日概览就不会显示误导性的时长
                long ledgerCostMs = TodayLedger.DONE.equals(ledgerState) ? netMs : 0L;
                // 先取本轮操作条数与「是否仍有待完成/待领取」再写台账：
                // 「1 秒跑完但一条操作都没有」和「跑完还有待领」都要能在今日概览里看见
                int actions = Log.stopModuleLogCount();
                boolean unresolved = Log.isUnresolved();
                TodayLedger.finish(ledgerEntry, ledgerState,
                        ledgerCostMs, ledgerReason, actions, unresolved);
                // 当日累计：轮数、结果与净耗时（台账只留最近一轮，这里留全天）
                ModuleStats.record(task.getName(), ledgerState, ledgerCostMs);
                ledgerScope.close();
                // 作废期间被静音的错误日志条数一并报告，避免真故障无声丢失
                int dropped = Log.takeDroppedStaleLogCount();
                if (dropped > 0) {
                    Log.record(task.getName() + "⏹代际已作废，其间静音错误日志 " + dropped + " 条");
                }
                Log.restoreDroppedStaleLogCount(droppedPrev);
                // 还原而非清空：isSync 会在同一线程嵌套起跑，清掉会抹掉外层令牌
                RunGeneration.restore(prevGen);
                // 模块收尾汇总：按「是否还有未处理任务」与「本轮是否有动作」给状态
                Log.moduleSummary(task.getName()
                        + (unresolved ? "⏳仍有待完成或待领取任务"
                        : (actions == 0 ? "✅本轮无操作" : "✅本轮完成")));
                Log.record(endLine(task.getName(), ledgerState, ledgerReason, actions, unresolved, netMs, waitedMs));
                // 耗时埋点：调试日志开启时输出本模块 RPC 次数/累计耗时，供后续优化定位慢模块
                if (Boolean.TRUE.equals(io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getEnableDebugLog())) {
                    Log.record("⏱️" + task.getName() + "：RPC " + rpcSession.count + "次，累计"
                            + formatCost(rpcSession.costMs)
                            + (rpcSession.count > 0 ? "，均" + (rpcSession.costMs / rpcSession.count) + "ms" : ""));
                }
                RpcStats.end(rpcSession);
                Log.endModule(prevModule);
                // 身份化移除：只删本代登记的那条，避免旧代收尾误删新一代条目
                MAIN_TASK_MAP.remove(task, run);
                // 身份化复位：被看门狗强制接管后旧代才收尾时，不能把新一代的槽清掉
                if (task.startRun == run) {
                    task.running.set(false);
                }
                // 归还全局并发闸门槽位：本任务已结束，下一个排队的模型可以起跑（排查报告 P1-5）
                if (run != null && run.holdSlot) {
                    run.holdSlot = false;
                    ConcurrencyGate.release();
                }
                // 本轮最后一个模块收尾：写一行耗时 TOP 与失败/受限/风控合计，供整轮复盘
                if (!ModelTask.isAnyTaskRunning()) {
                    ModuleStats.logRoundSummary();
                }
                NotificationUtil.trackTaskEnd(task.getName());
                // 云备份：本轮任务全部跑完后自动补一次备份（内部会再等 90 秒确认真的空闲）
                io.github.daqinshihuang.sesame.hook.ApplicationHook.scheduleCloudBackupAfterTasks();
                Log.unbindThreadAccountLabel();
            }
        }

    };

    /**
     * 模块收尾行：把「跳过（原因）」和「耗时」分开写。
     * <p>原来无条件输出 {@code 执行结束-X，耗时N秒}：没跑业务的一轮（中断/无操作）也被报成耗时多久，
     * 分不清是「跳过」还是「真的执行了这么久」。现在只有真正跑过业务的一轮才报耗时，
     * 且耗时为净业务时间；等待超过 1 秒时附带「含等待」，让净耗时与墙钟的差额一眼可见。
     */
    static String endLine(String name, String state, String reason, int actions, boolean unresolved,
                          long netMs, long waitedMs) {
        if (!TodayLedger.DONE.equals(state)) {
            return "执行结束-" + name + "，跳过#" + (StringUtil.isEmpty(reason) ? "本轮中断" : reason);
        }
        if (actions == 0 && !unresolved) {
            return "执行结束-" + name + "，跳过#本轮无操作";
        }
        return "执行结束-" + name + "，耗时" + formatCost(netMs)
                + (waitedMs >= 1000L ? "#其中等待" + formatCost(waitedMs) + "未计入" : "");
    }

    /**
     * 把毫秒耗时格式化成「分秒」，比裸毫秒直观看得懂：
     * 不足 1 分钟按 0.1 秒精度显示（如 {@code 3.4秒}），满 1 分钟显示 {@code 2分15秒}。
     */
    static String formatCost(long millis) {
        long tenths = Math.max(0L, millis) / 100L;
        long seconds = tenths / 10L;
        long decimal = tenths % 10L;
        if (seconds < 60L) {
            return decimal == 0L ? seconds + "秒" : seconds + "." + decimal + "秒";
        }
        return (seconds / 60L) + "分" + (seconds % 60L) + "秒";
    }

    public ModelTask() {
    }

    @Override
    public final void prepare() {
        childTaskExecutor = newTimedTaskExecutor();
    }

    public String getId() {
        return toString();
    }

    public ModelType getType() {
        return ModelType.TASK;
    }

    public abstract String getName();

    public abstract ModelFields getFields();

    public abstract Boolean check();

    public Boolean isSync() {
        return false;
    }

    public abstract void run();

    public Boolean hasChildTask(String childId) {
        return childTaskMap.containsKey(childId);
    }

    public ChildModelTask getChildTask(String childId) {
        return childTaskMap.get(childId);
    }

    public Boolean addChildTask(ChildModelTask childTask) {
        String childId = childTask.getId();
        childTask.modelTask = this;
        // 执行器可能被 stopTask 清空过（clearAllChildTask 会关掉线程池），
        // 此时重新建一个，否则子任务永远提交不进去（表现为「定时任务再也不执行」）
        ChildTaskExecutor executor = childTaskExecutor;
        if (executor == null || !executor.isUsable()) {
            executor = newTimedTaskExecutor();
            childTaskExecutor = executor;
        }
        // 提交放锁外：池满时 CallerRunsPolicy 会让提交线程就地跑完整段子任务，放进 compute 会卡住整桶
        if (!executor.addChildTask(childTask)) {
            return false;
        }
        ChildModelTask oldTask = childTaskMap.put(childId, childTask);
        if (oldTask != null) {
            oldTask.cancel();
        }
        return true;
    }

    public void removeChildTask(String childId) {
        ChildModelTask removed = childTaskMap.remove(childId);
        if (removed != null) {
            ChildTaskExecutor executor = childTaskExecutor;
            if (executor != null) {
                // 通知执行器放锁外，别在 CHM 桶锁内调用可能阻塞的代码
                executor.removeChildTask(removed);
            }
        }
    }

    /**
     * 临时放开指定子任务组的并发上限，windowMs 后自动恢复常态上限。
     * 用于蹲点抢点集中触发时，避免子任务池排队导致「发现成熟球 → 发出收取请求」的延迟被竞品抢先。
     */
    public void boostChildConcurrency(String group, int boostThreads, long windowMs) {
        ChildTaskExecutor executor = childTaskExecutor;
        if (executor instanceof SystemChildTaskExecutor) {
            ((SystemChildTaskExecutor) executor).boostGroupConcurrency(group, boostThreads, windowMs);
        }
    }

    /**
     * 子任务自己收尾时调用：按实例移除，避免同名的新子任务被误删。
     * <p>同名顶替是常态（同一 id 每轮都会重新登记），旧任务收尾时若按 id 直接删，
     * 会把新任务从表里摘掉 —— 新任务就不再被 {@link #isAllTaskFinished()} 计入，
     * 切号时它可能还在跑，表现为「两个账号同时处理同一个任务」。
     */
    public void removeChildTask(ChildModelTask childTask) {
        if (childTask == null) {
            return;
        }
        // 只有表里登记的就是这一个实例时才移除
        childTaskMap.remove(childTask.getId(), childTask);
    }

    public Integer countChildTask() {
        return childTaskMap.size();
    }

    public Boolean startTask() {
        return startTask(false);
    }

    /** 本模型当前是否有一轮正在执行。 */
    public boolean isRunning() {
        return running.get();
    }

    /** 单模块最长执行时间：超过即视为卡死，作废本代让整轮继续 */
    private static final long MODULE_RUN_TIMEOUT_MS = 30L * 60_000L;
    /** 作废后留给旧线程的收尾时间，仍不退出就强复位执行槽 */
    private static final long MODULE_RUN_FORCE_MS = 60_000L;
    private static final java.util.concurrent.ScheduledExecutorService ROUND_WATCHDOG =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "Sesame-RoundWatchdog");
                thread.setDaemon(true);
                return thread;
            });

    private static void scheduleRoundWatchdog(ModelTask task, TaskRun run, long myGen) {
        try {
            ROUND_WATCHDOG.schedule(() -> abortStuckRound(task, run, myGen),
                    MODULE_RUN_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    /** 到点仍在跑同一代：作废旧代（递增代际 + interrupt），它会在下一个检查点退出 */
    private static void abortStuckRound(ModelTask task, TaskRun run, long myGen) {
        try {
            if (!task.running.get() || task.startRun != run || task.generation != myGen) {
                return;
            }
            Log.record(task.getName() + "⏰单模块执行超过" + (MODULE_RUN_TIMEOUT_MS / 60_000L)
                    + "分钟，作废本轮让后续任务继续（疑似卡在某个不返回的请求）");
            task.stopTask();
            ROUND_WATCHDOG.schedule(() -> forceReleaseStuck(task, run),
                    MODULE_RUN_FORCE_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    /** 作废后仍不退出：强复位执行槽，下一轮才能启动（旧线程下次检查点时自行结束） */
    private static void forceReleaseStuck(ModelTask task, TaskRun run) {
        try {
            if (!task.running.get() || task.startRun != run) {
                return;
            }
            Log.record(task.getName() + "⏰上一代仍未退出，强制释放执行槽让下一轮接管");
            MAIN_TASK_MAP.remove(task, run);
            task.running.set(false);
        } catch (Throwable ignored) {
        }
    }

    private boolean waitForIdle(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        // 指数退避：短等待时更快响应，长等待时减少空转唤醒次数，空闲期更省电
        long sleepMs = 10L;
        while (running.get() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(sleepMs);
                if (sleepMs < 50L) {
                    sleepMs = Math.min(50L, sleepMs * 2L);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return !running.get();
    }

    /**
     * 启动一轮。不加 {@code synchronized}：互斥由 {@code running} 执行槽（CAS）保证，被挡住的只是执行
     * 线程自己，不像实例锁那样把整轮时间压给 {@link #stopTask()} 的调用方（宿主 onDestroy 在主线程）。
     * <p>抢槽在本方法内完成，故返回值如实反映「是否真的开始跑」：抢不到返回 false。
     */
    public Boolean startTask(Boolean force) {
        return startTask(force, false);
    }

    /**
     * 带并发槽位的启动变体（供 startAllTask 派发方使用）。
     * <p>槽位所有权契约：{@code holdSlot=true} 且启动成功时，归还责任随
     * {@code TaskRun.holdSlot} 交给 mainRunnable 的 finally；返回 false 或抛异常时
     * 槽未被任务接管，由派发方归还（派发方 finally 中 {@code !started} 分支）。
     * 手动执行/分组执行等其它入口传 false，不参与全局闸门。
     */
    Boolean startTask(Boolean force, boolean holdSlot) {
        if (force) {
            stopTask();
            if (!waitForIdle(3000L)) {
                Log.record(getName() + "⏭上一代仍在收尾，强制执行没能接管");
            }
        }
        // 整点秒杀爆发窗口：其他模块本轮直接让路，把 RPC 通道和 CPU 全留给秒杀
        if (io.github.daqinshihuang.sesame.model.task.antMember.SecKillBurst.shouldPause(getGroup())) {
            String reason = "整点秒杀爆发中，剩余"
                    + io.github.daqinshihuang.sesame.model.task.antMember.SecKillBurst.remainSeconds() + "s";
            TodayLedger.skip(getName(), reason);
            Log.record(getName() + "⏸️" + reason + "，本轮让路");
            return false;
        }
        try {
            if (!isEnable() || !check()) {
                recordSkipReason();
                return false;
            }
        } catch (Exception e) {
            TodayLedger.skip(getName(), "条件检查异常：" + e.getClass().getSimpleName());
            Log.printStackTrace(e);
            return false;
        }
        if (!running.compareAndSet(false, true)) {
            TodayLedger.skip(getName(), "上一轮尚未结束");
            // 上一轮没退出时，调度器每 500ms 会再试一次；逐条落盘会刷掉整屏日志（实测一小时上百条），
            // 这里只保留每 60 秒一条，仍是「卡住了」的信号但不再淹没其它记录
            long now = System.currentTimeMillis();
            if (now - lastStaleSkipLogAt >= 60_000L) {
                lastStaleSkipLogAt = now;
                Log.record(getName() + "⏭本实例上一代未退出，本轮跳过");
            }
            return false;
        }
        // 同步登记：线程池是异步的，若等到线程真正跑起来才登记，
        // 「本轮是否已结束」会在这段空窗里误判为已结束（切号就会切在半路上）
        TaskRun run = new TaskRun(generation);
        // 槽位所有权自此交给本任务：启动成功由 mainRunnable 归还；提交失败不会走到这里，
        // 由派发方按「startTask 返回 false/抛异常」归还（holdSlot 尚未被消费）
        run.holdSlot = holdSlot && !isSync();
        startRun = run;
        MAIN_TASK_MAP.put(this, run);
        try {
            if (isSync()) {
                mainRunnable.run();
            } else {
                try {
                    MAIN_THREAD_POOL.execute(mainRunnable);
                } catch (Throwable t) {
                    // 没能提交就要归还槽，否则该模型再也起不来
                    running.set(false);
                    MAIN_TASK_MAP.remove(this, run);
                    throw t;
                }
            }
            io.github.daqinshihuang.sesame.util.RoundTelemetry.recordAction();
            return true;
        } catch (Exception e) {
            Log.printStackTrace(e);
            running.set(false);
            MAIN_TASK_MAP.remove(this, run);
            return false;
        }
    }

    public synchronized void stopTask() {
        // 递增代际：旧代在下一个检查点自行退出，无需 join 阻塞调用方。
        // 令牌只覆盖模型主线程；子任务线程未绑定，其取消仍依赖 cancel() 与 clearAllChildTask()
        generation++;
        for (ChildModelTask childModelTask : childTaskMap.values()) {
            try {
                childModelTask.cancel();
            } catch (Exception e) {
                Log.printStackTrace(e);
            }
        }
        if (childTaskExecutor != null) {
            childTaskExecutor.clearAllChildTask();
        }
        childTaskMap.clear();
        TaskRun run = startRun;
        Thread runningThread = run == null ? null : run.thread;
        if (runningThread != null) {
            try {
                runningThread.interrupt();
            } catch (Throwable ignored) {
            }
        }
        // 这里刻意**不**把本实例从 MAIN_TASK_MAP 里摘掉：
        // 递增代际只是「通知」，旧线程要到下一个检查点才真正退出，
        // 提前摘掉会让 isAllTaskFinished() 误判为「任务已全部结束」，
        // 切号就会在旧账号任务还在跑的时候切走 —— 表现就是两个账号同时在处理任务。
        // 真正退出时由线程自己 remove（按代际身份化移除）。
    }

    /**
     * 记录「本轮为什么没跑」，只用于今日台账展示。
     * <p>四个原因在日志里分散在不同位置（开关、执行条件、限停、离线），
     * 这里按优先级给一个最可能的原因，避免页面只显示「未执行」让人无从判断。
     */
    private void recordSkipReason() {
        try {
            if (!isEnable()) {
                TodayLedger.skip(getName(), "未开启");
            } else if (ServerGuard.isSuspended()) {
                TodayLedger.skip(getName(), "风控限停中");
            } else if (io.github.daqinshihuang.sesame.hook.ApplicationHook.isOffline()) {
                TodayLedger.skip(getName(), "宿主离线");
            } else {
                TodayLedger.skip(getName(), "未到执行条件");
            }
        } catch (Throwable t) {
            // 台账只是展示用，任何异常都不能影响任务调度
        }
    }

    public static void startAllTask() {
        startAllTask(false);
    }

    public static void startAllTask(Boolean force) {
        // 整轮开始：推进好友操作总线的轮次序号（好友清理/单删/加好友据此做同轮会话互斥）
        FriendOperationBus.onRoundStart();
        // 整轮开始：清零本轮收取能量。单分组执行（startGroupTask）不算整轮，故不在此清零
        NotificationUtil.startRound();
        // 每轮开始重置受限/风控跳过态：上一轮检测到封禁或风控冷却，不影响下一轮重新尝试
        io.github.daqinshihuang.sesame.model.base.TaskCommon.resetRestrictions();
        // 启动屏障：RPC 桥未就绪前不派发任务（排查报告 P1-5）
        awaitRpcReadyBarrier();
        // 自动触发备份配置文件
        if (!Status.hasFlagToday("Config::backup")) {
            FileUtil.backupConfigV2WithRolling(UserIdMap.getCurrentUid());
            Status.flagToday("Config::backup");
        }
        // 执行BaseModel中自定义执行请求
        taskRpcRequest();
        // 本轮开始：派发期间一律视为「本轮未完成」，直到最后一个模型起跑完
        roundDispatching.incrementAndGet();
        // 每轮把当前执行强度与并发线程留档：出问题时能对上当时的设置
        Log.record("本轮设置｜" + io.github.daqinshihuang.sesame.data.StressHint.current());
        try {
            for (Model model : getModelArray()) {
                // 已停止就不再启动后续模型，否则 MAIN_TASK 会把整轮跑完
                if (RunGeneration.isStale()) {
                    Log.record("⏹已停止，本轮不再启动后续任务");
                    return;
                }
                if (model != null) {
                    if (ModelType.TASK == model.getType()) {
                        ModelTask task = (ModelTask) model;
                        // 并发闸门（排查报告 P1-5）：异步模型同时运行 ≤ MAX_CONCURRENT_TASKS，
                        // 等待槽位期间代际作废即放弃，避免停止后派发线程还被闸门挂着
                        boolean slotHeld = false;
                        if (!task.isSync()) {
                            slotHeld = acquireTaskSlot();
                            if (!slotHeld) {
                                Log.record("⏹已停止，本轮不再启动后续任务");
                                return;
                            }
                        }
                        boolean started = false;
                        try {
                            started = task.startTask(force, slotHeld);
                            if (started && !task.isSync()) {
                                // 同步任务返回时已经跑完，不再追加等待；异步提交之间保留短暂限流
                                try {
                                    TimeUtil.sleep(dispatchIntervalMs()
                                            + (long) (Math.random() * dispatchJitterMs()));
                                } catch (TaskCancelledException e) {
                                    return;
                                }
                            }
                        } catch (Throwable t) {
                            Log.err("ModelTask", "启动失败:" + task.getName(), t);
                        } finally {
                            // startTask 返回 false（任务未启动，槽未被接管）时由派发方归还；
                            // 启动成功时归还需要责任随 TaskRun.holdSlot 交给 mainRunnable 的 finally
                            if (slotHeld && !started) {
                                ConcurrencyGate.release();
                            }
                        }
                    }
                }
            }
        } finally {
            roundDispatching.decrementAndGet();
            String summary = io.github.daqinshihuang.sesame.util.RoundTelemetry.endRound(
                    System.currentTimeMillis(), ConcurrencyGate.limit());
            if (!summary.isEmpty()) {
                Log.record(summary);
            }
        }
    }

    /**
     * 只执行指定分组下的任务（{@code groupCode} 取 {@link ModelGroup#getCode()}）。
     * <p>配置页的"执行"按钮必须通过广播交给<strong>注入进程</strong>跑：模块 App 自己的进程没有
     * libxposed 类（{@code ApplicationHook}/{@code hook.Toast}/{@code NotificationUtil} 一碰就是
     * NoClassDefFoundError），而且那是个 UI 进程，把任务循环压在主线程上会直接卡死界面。
     *
     * @return 实际触发的任务数
     */
    public static int startGroupTask(String groupCode) {
        List<Model> targets = new ArrayList<>();
        for (Model model : getModelArray()) {
            if (model == null || ModelType.TASK != model.getType()) {
                continue;
            }
            ModelGroup group = model.getGroup();
            if (group == null || !groupCode.equals(group.getCode())) {
                continue;
            }
            targets.add(model);
        }
        if (targets.isEmpty()) {
            return 0;
        }
        // 手动执行分组也算新一轮：推进好友操作总线轮次序号，再起跑
        FriendOperationBus.onRoundStart();
        NotificationUtil.startRound();
        io.github.daqinshihuang.sesame.model.base.TaskCommon.resetRestrictions();
        int count = 0;
        for (Model model : targets) {
            try {
                if (((ModelTask) model).startTask(false)) {
                    count++;
                }
            } catch (Throwable t) {
                Log.err("ModelTask", "分组启动失败:" + model.getName(), t);
            }
        }
        return count;
    }

    public static void stopAllTask() {
        for (Model model : getModelArray()) {
            if (model != null) {
                try {
                    if (ModelType.TASK == model.getType()) {
                        ((ModelTask) model).stopTask();
                    }
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            }
        }
    }

    /**
     * 当前是否有任务正在跑。
     * <p>
     * 跨账号执行要用它判断「中断前是不是有任务在跑」：
     * 有 → 切回原账号后要接着跑；没有 → 等下一轮再跑。
     * <p>
     * 派发中的也算「在跑」：一轮任务里模型是逐个起跑的（异步模型之间有短暂派发间隔），
     * 那段空窗里线程表是空的，只看线程表会误判成「没有任务在跑」。
     */
    public static boolean isAnyTaskRunning() {
        if (roundDispatching.get() > 0) {
            return true;
        }
        for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
            if (isStillRunning(entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 本轮任务是否已全部结束（不含未来到点的定时子任务）。
     * <p>自动切号用它判断"当前账号跑完了没有"：模型线程都退出、且没有仍在等待触发的子任务，才允许切号。
     */
    public static boolean isAllTaskFinished() {
        // 正在派发新一轮：还有模型没起跑，此时线程表为空也不代表本轮跑完
        if (roundDispatching.get() > 0) {
            return false;
        }
        if (!MAIN_TASK_MAP.isEmpty()) {
            // 线程已死却还挂在表里（收尾异常）：按已结束处理，避免永久卡住切号
            for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                if (isStillRunning(entry.getValue())) {
                    return false;
                }
            }
            // 逐条身份化移除，不能整表 clear：
            // 遍历与 clear 之间可能有新一轮把条目 put 进来，整表清空会把它误删，
            // 判定成「本轮已跑完」→ 切号切在半路 → 两个账号同时处理同一个任务。
            for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                MAIN_TASK_MAP.remove(entry.getKey(), entry.getValue());
            }
        }
        long now = System.currentTimeMillis();
        for (Model model : getModelArray()) {
            if (model == null || ModelType.TASK != model.getType()) {
                continue;
            }
            ModelTask task = (ModelTask) model;
            for (ChildModelTask childTask : task.childTaskMap.values()) {
                if (childTask == null || Boolean.TRUE.equals(childTask.getIsCancel())) {
                    continue;
                }
                Long execTime = childTask.getExecTime();
                if (execTime == null || execTime <= 0 || execTime <= now) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 某次模型运行是否仍在进行。
     * <p>线程还没起来（线程池排队中）也算在进行中——那种情况很快就会起来。
     * 线程起来过又已经死掉、却没把自己从表里摘掉（收尾异常）算已结束，
     * 否则一次异常就能把切号永久卡死。
     */
    private static boolean isStillRunning(TaskRun run) {
        if (run == null) {
            return false;
        }
        Thread thread = run.thread;
        if (thread == null) {
            // 还没起来：要么正在排队，要么提交后立刻被取消
            return !run.started;
        }
        return thread.isAlive();
    }

    /**
     * 等待所有模型线程真正退出（最多等 {@code timeoutMillis}）。
     * <p>切号前必须调用：{@link #stopTask()} 只是递增代际通知旧线程退出，
     * 旧线程要到下一个检查点才真正结束。不等它退出会出现「旧账号的收尾动作」
     * 与「新账号的任务」重叠——表现就是两个账号同时在处理同一个任务。
     *
     * @return 是否在超时内全部退出
     */
    public static boolean waitForAllTaskStopped(long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            boolean allStopped = true;
            for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                if (isStillRunning(entry.getValue())) {
                    allStopped = false;
                    break;
                }
            }
            if (allStopped) {
                // 逐条身份化移除，避免把等待期间新登记的条目误删
                for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                    MAIN_TASK_MAP.remove(entry.getKey(), entry.getValue());
                }
                return true;
            }
            if (System.currentTimeMillis() >= deadline) {
                return false;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private ChildTaskExecutor newTimedTaskExecutor() {
        ChildTaskExecutor childTaskExecutor;
        Integer timedTaskModel = BaseModel.getTimedTaskModel().getValue();
        if (timedTaskModel == BaseModel.TimedTaskModel.SYSTEM) {
            childTaskExecutor = new SystemChildTaskExecutor();
        } else if (timedTaskModel == BaseModel.TimedTaskModel.PROGRAM) {
            childTaskExecutor = new ProgramChildTaskExecutor();
        } else {
            throw new RuntimeException("not found childTaskExecutor");
        }
        return childTaskExecutor;
    }

    public static class ChildModelTask implements Runnable {

        @Getter
        private ModelTask modelTask;

        @Getter
        private final String id;

        @Getter
        private final String group;

        private final Runnable runnable;

        @Getter
        private final Long execTime;

        /** 创建时的账号简称：子任务线程用它把日志归到正确的账号下 */
        private final String accountLabel;
        /** 创建时所属轮次：普通线程池不会自动继承 ThreadLocal。 */
        private final TodayLedger.Entry ledgerEntry;

        private volatile CancelTask cancelTask;

        @Getter
        private volatile Boolean isCancel = false;

        public ChildModelTask() {
            this(null, null, () -> {
            }, 0L);
        }

        public ChildModelTask(String id) {
            this(id, null, () -> {
            }, 0L);
        }

        public ChildModelTask(String id, String group) {
            this(id, group, () -> {
            }, 0L);
        }

        protected ChildModelTask(String id, long execTime) {
            this(id, null, null, execTime);
        }

        /*protected ChildModelTask(String id, String group, Long time) {
            this(id, group, null, time);
        }*/

        public ChildModelTask(String id, Runnable runnable) {
            this(id, null, runnable, 0L);
        }

        public ChildModelTask(String id, String group, Runnable runnable) {
            this(id, group, runnable, 0L);
        }

        public ChildModelTask(String id, String group, Runnable runnable, Long execTime) {
            if (StringUtil.isEmpty(id)) {
                id = toString();
            }
            if (StringUtil.isEmpty(group)) {
                group = "DEFAULT";
            }
            if (runnable == null) {
                runnable = setRunnable();
            }
            this.id = id;
            this.group = group;
            this.runnable = runnable;
            this.execTime = execTime;
            /*
             * 记下创建时的账号简称：子任务在独立的线程池里跑，不会继承模型线程的绑定，
             * 切号后全局简称会变成新账号，旧账号遗留的子任务日志就会被算到新账号头上 ——
             * 看上去就是「两个账号在处理同一个任务」。
             */
            this.accountLabel = Log.getAccountLabel();
            this.ledgerEntry = TodayLedger.current();
        }

        public Runnable setRunnable() {
            return null;
        }

        public final void run() {
            // 子任务线程继承所属模块：这些流程日志也带模块 tag（嵌套时恢复上层）
            ModelTask owner = modelTask;
            ModelGroup group = owner == null ? null : owner.getGroup();
            String prevModule = Log.beginModule(group == null ? null : group.getCode());
            // 绑定创建时的账号简称：切号后全局简称已变成新账号，
            // 不绑定的话旧账号的子任务日志会被算到新账号头上
            Log.bindThreadAccountLabel(accountLabel);
            try (TodayLedger.Scope ignored = TodayLedger.bind(ledgerEntry)) {
                runnable.run();
            } finally {
                Log.unbindThreadAccountLabel();
                Log.endModule(prevModule);
            }
        }

        protected void setCancelTask(CancelTask cancelTask) {
            this.cancelTask = cancelTask;
        }

        /**
         * 叠加一个取消动作，而不是覆盖已有的。
         * <p>子任务的取消往往需要同时做两件事（如：撤掉延迟投递 + 取消线程池里的 future），
         * 覆盖式赋值会丢掉前一个，导致切号后已投递的子任务仍会醒来执行。
         * <p>读-改-写必须原子：{@link #stopTask()} 取消子任务与执行器注册取消动作可能并发，
         * 非原子累积会丢掉其中一方（表现为切号后仍有旧账号的子任务在跑）。
         */
        protected void appendCancelTask(CancelTask extra) {
            synchronized (this) {
                CancelTask previous = cancelTask;
                cancelTask = () -> {
                    if (previous != null) {
                        previous.cancel();
                    }
                    extra.cancel();
                };
                /*
                 * 取消发生在注册之前时（cancel() 先于 appendCancelTask），
                 * 当时 cancelTask 为空，isCancel 没有置位，
                 * 延迟投递的 runnable 仍会醒来执行 —— 旧账号的子任务跑到新账号上。
                 * 这里补上：已经取消了就立刻把新登记的动作也执行掉。
                 */
                if (Boolean.TRUE.equals(isCancel)) {
                    try {
                        extra.cancel();
                    } catch (Exception e) {
                        Log.printStackTrace(e);
                    }
                }
            }
        }

        public final void cancel() {
            // isCancel 必须无条件置位：执行器靠它早退，
            // 没有 cancelTask 时也要标记，否则已投递的延迟子任务仍会醒来执行
            isCancel = true;
            CancelTask task = cancelTask;
            if (task != null) {
                try {
                    task.cancel();
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            }
        }

    }

    public interface CancelTask {

        void cancel();

    }


    // ===== Sesame-F 融合补回（GR 能力，byff 未包含） =====
    public static boolean isAllTaskIdle() {
        return MAIN_TASK_MAP.isEmpty();
    }
}
