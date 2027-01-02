package io.github.daqinshihuang.sesame.model.task.antForest;

import org.json.JSONObject;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy;

/**
 * 森林收能量的「按账号降档」状态机。
 *
 * <p>服务端对高频收取是请求级软拦截：拒绝当次请求、不封号，窗口一过又放行。
 * 所以「被拒就越点」看起来能偷到几个，实际是在用频率换账号的风控等级，
 * 下一步通常就是拼图验证甚至临时限制。这里改成命中就整体降档：
 *
 * <ul>
 *   <li>L1：间隔 ×1.5、批量气泡上限 3、重试 1 次</li>
 *   <li>L2：间隔 ×2.5、批量 2、不再重试、本轮跳过剩余好友</li>
 *   <li>L3：停止本轮收能量并冷却 12 分钟</li>
 * </ul>
 *
 * <p>升级口径：5 分钟内累计命中才升级，同一批请求的连续重试至少间隔 20 秒才算一次新命中；
 * 10 分钟无命中降一级，30 分钟干净直接回满。档位按 uid 落盘，进程重启不会「洗白」成满速。
 */
public final class ForestCollectThrottle {

    public static final int LEVEL_NONE = 0;
    public static final int LEVEL_LIGHT = 1;
    public static final int LEVEL_MODERATE = 2;
    public static final int LEVEL_HEAVY = 3;

    private static final String TAG = "ForestCollectThrottle";
    private static final String FILE_NAME = "forest_collect_throttle.json";
    private static final String KEY_DEFAULT = "default";

    /** 5 分钟内的连续命中才累计升级 */
    private static final long HIT_WINDOW_MS = 5 * 60_000L;
    /** 同一批请求的重试不重复升级：两次命中至少间隔 20 秒 */
    private static final long MIN_HIT_GAP_MS = 20_000L;
    /** 10 分钟无命中降一级 */
    private static final long DECAY_QUIET_MS = 5 * 60_000L;
    /** 30 分钟干净直接回满 */
    private static final long RESET_QUIET_MS = 15 * 60_000L;
    /** L3 冷却时长 */
    private static final long HEAVY_PAUSE_MS = 5 * 60_000L;
    /** 连续多少次干净收取可降一级 */
    private static final int CLEAN_HITS_PER_LEVEL = 10;
    /** 命中后这段时间内不因干净收取降档，避免「降下去又被同一批请求顶回来」 */
    private static final long CLEAN_DECAY_GUARD_MS = 60_000L;

    /** 下标即档位：间隔倍数 */
    private static final double[] INTERVAL_FACTOR = {1.0d, 1.5d, 2.5d, 3.5d};
    /** 下标即档位：单次批量气泡上限（L0 沿用原来的 6 个） */
    private static final int[] BATCH_LIMIT = {8, 4, 3, 2};
    /** 下标即档位：额外重试次数上限 */
    private static final int[] RETRY_LIMIT = {Integer.MAX_VALUE, 1, 0, 0};
    /**
     * 下标即档位：「系统忙 / 1004」这类**请求级软拒绝**后，森林模块最多停多久。
     * <p>0 表示不停（只放慢节奏、继续收剩下的）；L2 起才让模块歇一会儿，L3 由
     * {@link #heavyPauseUntil} 统一给 12 分钟。
     * <p>为什么不直接用「异常等待时间」：那是用户按分钟配的，默认 60 分钟。
     * 实机日志里一次 collectEnergy 1004 就把整段收能量停到一小时后
     * （23:59 命中 → 停到次日 00:59），早上 7 点那一波好友能量全程没有人收。
     * 1004 只是"这批先别点了"，不是账号被限制，不该按小时计。
     */
    private static final long[] SOFT_REJECT_PAUSE_MS = {0L, 0L, 60_000L, HEAVY_PAUSE_MS};

    private static final Map<String, State> STATES = new ConcurrentHashMap<>();

    private static volatile boolean loaded;

    private ForestCollectThrottle() {
    }

    /** 当前档位（已处理冷却过期与无命中衰减） */
    public static int level(String uid) {
        if (PerformanceMode.isRiskControlOff()) {
            return LEVEL_NONE;
        }
        ensureLoaded();
        State state = STATES.get(key(uid));
        if (state == null) {
            return LEVEL_NONE;
        }
        synchronized (state) {
            return decayLocked(state, System.currentTimeMillis());
        }
    }

    /**
     * 手动把档位降到指定等级，即设置页的「结束风控」。
     * <p>只允许往下降（L3 可降到 0/1/2，L2 可降到 0/1），不能借此升到更高档位；
     * 降到 0 时直接清掉该账号的降档记录，等效于恢复满速。
     *
     * @return 生效后的档位；目标不低于当前档位时不做改动，返回当前档位
     */
    public static int setLevel(String uid, int target) {
        ensureLoaded();
        int clamped = Math.max(LEVEL_NONE, Math.min(LEVEL_MODERATE, target));
        String key = key(uid);
        State state = STATES.get(key);
        if (state == null) {
            return LEVEL_NONE;
        }
        int result;
        synchronized (state) {
            long now = System.currentTimeMillis();
            int current = decayLocked(state, now);
            if (clamped >= current) {
                return current;
            }
            state.level = clamped;
            state.hits = clamped;
            state.expireAt = 0L;
            // 衰减计时从手动调整这一刻重新算起，避免刚降完又被旧命中时间再降一级
            state.lastHitAt = now;
            state.updatedAt = now;
            result = clamped;
            if (clamped == LEVEL_NONE) {
                STATES.remove(key);
            }
            persist();
        }
        Log.record("森林收取🌲手动结束风控：档位调整为 L" + result
                + (result == LEVEL_NONE ? "（已恢复满速）" : ""));
        return result;
    }

    /** 收取间隔倍数，1.0 表示不降档；叠加自适应反馈档，连续干净成功可进一步缩短间隔 */
    public static double intervalFactor(String uid) {
        return Math.max(0.35d, INTERVAL_FACTOR[level(uid)]
                * io.github.daqinshihuang.sesame.util.AdaptiveGovernance.intervalFactor("forest.collect"));
    }

    /** 单次批量收取的气泡上限 */
    public static int batchLimit(String uid) {
        return BATCH_LIMIT[level(uid)];
    }

    /** 实际允许的重试次数：取用户配置与档位上限的较小值 */
    public static int retryLimit(String uid, int configured) {
        if (PerformanceMode.isAggressiveRetry()) {
            return PerformanceMode.retryAttempts(Math.max(configured, 0));
        }
        return Math.min(Math.max(configured, 0), RETRY_LIMIT[level(uid)]);
    }

    /** L2 起本轮不再访问剩余好友 */
    public static boolean shouldSkipRemainingFriends(String uid) {
        return level(uid) >= LEVEL_MODERATE;
    }

    /**
     * 「系统忙 / 1004」软拒绝后本次应让森林模块停多久。
     * <p>只在 L2 及以上才停，且以 {@link #SOFT_REJECT_PAUSE_MS} 为上限、再受用户的
     * 「异常等待时间」约束（用户填 0 = 不接受任何等待）。L1 返回 0：只放慢节奏、继续收。
     *
     * @param configuredMs 用户配置的「异常等待时间」，&lt;=0 表示不要等待
     */
    public static long softRejectPauseMs(String uid, long configuredMs) {
        if (PerformanceMode.isCooldownOff() || configuredMs <= 0) {
            return 0L;
        }
        return Math.min(configuredMs, SOFT_REJECT_PAUSE_MS[level(uid)]);
    }

    /** L3 的冷却截止时刻；未进入 L3 返回 0 */
    public static long heavyPauseUntil(String uid) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        ensureLoaded();
        State state = STATES.get(key(uid));
        if (state == null) {
            return 0L;
        }
        synchronized (state) {
            long now = System.currentTimeMillis();
            decayLocked(state, now);
            return state.level >= LEVEL_HEAVY ? state.expireAt : 0L;
        }
    }

    /**
     * 记录一次风控命中并返回升级后的档位。
     *
     * @param uid    当前登录账号
     * @param source 命中来源，仅用于日志定位（如 collectEnergy:1004）
     */
    public static int onRiskHit(String uid, String source) {
        if (PerformanceMode.isRiskControlOff()) {
            return LEVEL_NONE;
        }
        ensureLoaded();
        String key = key(uid);
        State state = STATES.get(key);
        if (state == null) {
            state = new State();
            STATES.put(key, state);
        }
        int level;
        synchronized (state) {
            long now = System.currentTimeMillis();
            int current = decayLocked(state, now);
            // 同一条请求的重试不该连续升级：短时间内重复命中只维持当前档位
            if (state.lastHitAt > 0 && now - state.lastHitAt < MIN_HIT_GAP_MS) {
                return current;
            }
            state.hits = now - state.lastHitAt <= HIT_WINDOW_MS ? state.hits + 1 : 1;
            // 新的命中把「干净收取」进度清零，恢复必须从这次命中之后重新累计
            state.cleanHits = 0;
            int target = Math.min(LEVEL_HEAVY, Math.max(current + 1, state.hits));
            state.level = target;
            state.lastHitAt = now;
            state.updatedAt = now;
            if (target >= LEVEL_HEAVY) {
                state.expireAt = now + HEAVY_PAUSE_MS;
            }
            level = target;
            persist();
        }
        String tail = level >= LEVEL_HEAVY
                ? "（本轮收能量暂停至 " + TimeUtil.getCommonDate(state.expireAt) + "）"
                : level >= LEVEL_MODERATE ? "（本轮跳过剩余好友、不再重试）" : "（放慢节奏）";
        Log.record("森林降档🔥 命中风控[" + source + "]#档位L" + level + tail);
        return level;
    }

    /** 命中后是否应该放弃这批气泡（L2 起不再重试） */
    public static boolean shouldAbandonBatch(String uid) {
        return level(uid) >= LEVEL_MODERATE;
    }

    /**
     * 记录一次干净收取（服务端正常返回并带回气泡列表）。
     * <p>只靠「静置 10 分钟降一级」恢复太慢：被封过一轮之后即使连着几百次正常收取，
     * 也要干等满 10 分钟才肯降档，用户看到的就是「以前能收 3000，现在只有 2000」。
     * 这里让恢复速度跟着实际干净请求走：攒够 {@link #CLEAN_HITS_PER_LEVEL} 次就降一级，
     * 同时保留 {@link #CLEAN_DECAY_GUARD_MS} 的冷却保护，不会刚命中就立刻弹回满速。
     */
    public static void onCleanCollect(String uid) {
        if (PerformanceMode.isRiskControlOff()) {
            return;
        }
        ensureLoaded();
        String key = key(uid);
        State state = STATES.get(key);
        if (state == null) {
            return;
        }
        int level;
        synchronized (state) {
            long now = System.currentTimeMillis();
            int current = decayLocked(state, now);
            if (current <= LEVEL_NONE) {
                return;
            }
            if (state.lastHitAt > 0 && now - state.lastHitAt < CLEAN_DECAY_GUARD_MS) {
                return;
            }
            state.cleanHits++;
            if (state.cleanHits < CLEAN_HITS_PER_LEVEL) {
                return;
            }
            state.cleanHits = 0;
            state.level = current - 1;
            state.hits = Math.max(1, state.hits - 1);
            // 降级计时从现在重新算：下一次降级同样要再攒一轮干净请求
            state.lastHitAt = now;
            state.updatedAt = now;
            if (state.level < LEVEL_HEAVY) {
                state.expireAt = 0L;
            }
            level = state.level;
            if (level <= LEVEL_NONE) {
                STATES.remove(key);
            }
            persist();
        }
        Log.record("森林收取🌿 连续干净收取，档位降为 L" + level
                + (level <= LEVEL_NONE ? "（已恢复满速）" : ""));
    }

    /** 处理冷却过期与无命中衰减，必须在持有 state 锁时调用 */
    private static int decayLocked(State state, long now) {
        if (state.level <= LEVEL_NONE) {
            return LEVEL_NONE;
        }
        if (state.expireAt > 0 && now >= state.expireAt) {
            reset(state, now);
            persist();
            return LEVEL_NONE;
        }
        long quiet = now - state.lastHitAt;
        if (quiet >= RESET_QUIET_MS) {
            reset(state, now);
            persist();
        } else if (quiet >= DECAY_QUIET_MS) {
            state.level = Math.max(LEVEL_NONE, state.level - 1);
            state.hits = Math.max(1, state.hits - 1);
            // 重置计时，下一次降级要再等一个完整窗口
            state.lastHitAt = now;
            state.updatedAt = now;
            persist();
        }
        return state.level;
    }

    private static void reset(State state, long now) {
        state.level = LEVEL_NONE;
        state.hits = 0;
        state.cleanHits = 0;
        state.expireAt = 0L;
        state.updatedAt = now;
    }

    private static String key(String uid) {
        return StringUtil.isEmpty(uid) ? KEY_DEFAULT : uid;
    }

    private static File file() {
        File dir = FileUtil.MAIN_DIRECTORY_FILE;
        return dir == null ? null : new File(dir, FILE_NAME);
    }

    /** 首次使用时从磁盘恢复：重启后不能直接回到满速 */
    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (ForestCollectThrottle.class) {
            if (loaded) {
                return;
            }
            loaded = true;
            try {
                File file = file();
                if (file == null || !file.exists()) {
                    return;
                }
                String text = FileUtil.readFromFile(file);
                if (StringUtil.isEmpty(text)) {
                    return;
                }
                JSONObject json = new JSONObject(text);
                java.util.Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String uid = keys.next();
                    JSONObject item = json.optJSONObject(uid);
                    if (item == null) {
                        continue;
                    }
                    State state = new State();
                    state.level = Math.min(LEVEL_HEAVY, Math.max(0, item.optInt("level", 0)));
                    state.hits = Math.max(0, item.optInt("hits", 0));
                    state.cleanHits = Math.max(0, item.optInt("cleanHits", 0));
                    state.lastHitAt = item.optLong("lastHitAt", 0L);
                    state.updatedAt = item.optLong("updatedAt", 0L);
                    state.expireAt = item.optLong("expireAt", 0L);
                    STATES.put(uid, state);
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG + "#读取降档状态失败", t);
            }
        }
    }

    private static void persist() {
        try {
            File file = file();
            if (file == null) {
                return;
            }
            JSONObject json = new JSONObject();
            for (Map.Entry<String, State> entry : STATES.entrySet()) {
                State state = entry.getValue();
                if (state == null) {
                    continue;
                }
                JSONObject item = new JSONObject();
                item.put("level", state.level);
                item.put("hits", state.hits);
                item.put("cleanHits", state.cleanHits);
                item.put("lastHitAt", state.lastHitAt);
                item.put("updatedAt", state.updatedAt);
                item.put("expireAt", state.expireAt);
                json.put(entry.getKey(), item);
            }
            if (!WriteResultPolicy.isSaved(FileUtil.write2File(json.toString(2), file))) {
                Log.err(TAG, WriteResultPolicy.failedText("森林降档状态"));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#保存降档状态失败", t);
        }
    }

    private static final class State {
        int level;
        int hits;
        /** 本轮降档后已累计的干净收取次数 */
        int cleanHits;
        long lastHitAt;
        long updatedAt;
        long expireAt;
    }
}
