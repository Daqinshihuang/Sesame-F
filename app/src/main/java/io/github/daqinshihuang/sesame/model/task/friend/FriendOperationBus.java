package io.github.daqinshihuang.sesame.model.task.friend;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import io.github.daqinshihuang.sesame.data.ConfigV2;
import io.github.daqinshihuang.sesame.data.ModelField;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 统一好友操作总线：让「好友清理」「好友管理(单删)」「自动加好友」三套互不感知的逻辑
 * 共享同一份白名单 / 每日删除配额 / 本轮会话状态，避免：
 * <ul>
 *   <li>好友清理刚删掉的人，单删规则又去重复处置一次（浪费 RPC）；</li>
 *   <li>两套删除各自记账，把「每日最多删除 N 人」当成两套各自 N 人；</li>
 *   <li>同一轮里一边删好友、一边发好友申请（边加边删）。</li>
 * </ul>
 *
 * <p><b>配额口径（用户确认）</b>：以 {@code FriendCleanupModel.maxPerDay} 为全局每日删除上限
 * （0 = 不限），好友清理与单删删除都计入这份共享额度；好友管理原有的「每日 2 轮」保留为安全阀。
 *
 * <p><b>白名单真相源</b>：统一读 {@code FriendCleanupModel.whiteList}，好友管理删除前查它。
 *
 * <p>本类是进程单例；今日已删集合只在内存维护，进程重启后由各模块自身持久化兜底，不影响正确性。
 */
public final class FriendOperationBus {

    private static final String TAG = "FriendOperationBus";

    /** 共享每日删除计数的 Status 整型标记（status.json 跨天自动重置）。 */
    public static final String FLAG_DELETED_TODAY = "FriendBus::deletedToday";

    /** 全局轮次序号：每触发一轮 startAllTask / startGroupTask 自增，单调递增。 */
    private static final AtomicLong ROUND_SEQ = new AtomicLong();

    /** 当前轮次序号（单账号顺序执行，进程级即可）。 */
    private static volatile long currentRoundId;

    /** 最近一次「真实删除」发生时的轮次序号（只增不减，供 FriendAdd 判断）。 */
    private static volatile long lastDeletionRoundId = -1L;

    private static final ConcurrentHashMap<String, AccountState> STATE_MAP = new ConcurrentHashMap<>();

    private static final class AccountState {
        /** 今日已删日期（用于跨天自动清空内存集合）。 */
        volatile String deletedDate;
        /** 今日已成功删除的 userId 集合：两套删除规则不重复处置同一人。 */
        final Set<String> deletedToday = ConcurrentHashMap.newKeySet();
    }

    private FriendOperationBus() {
    }

    // ———— 轮次 ————

    /** 一轮任务开始时由调度器调用：推进轮次序号。 */
    public static void onRoundStart() {
        currentRoundId = ROUND_SEQ.incrementAndGet();
    }

    public static long currentRoundId() {
        return currentRoundId;
    }

    /**
     * FriendAdd 判断：自指定轮次以来是否发生过真实删除。
     * 传入 FriendAdd 起跑时记下的 roundId，若此后（含同轮）有过删除则返回 true，
     * 用于「本轮有删除就停发申请」。
     */
    public static boolean hasDeletionSince(long roundId) {
        return lastDeletionRoundId >= 0 && lastDeletionRoundId >= roundId;
    }

    // ———— 真实删除记账 ————

    /**
     * 一次真实删除（非预演）成功后调用：
     * <ol>
     *   <li>计入共享每日配额（Status，跨天自动重置）；</li>
     *   <li>标记「最近一次删除发生在当前轮」，让同轮 FriendAdd 停止发申请；</li>
     *   <li>记录今日已删 userId，避免另一套规则重复处置。</li>
     * </ol>
     */
    public static synchronized void onRealDeletion(String uid, String deletedUserId) {
        if (uid == null || uid.isEmpty()) {
            return;
        }
        // 1. 计入共享配额
        int total = Status.getIntFlagToday(FLAG_DELETED_TODAY) + 1;
        Status.setIntFlagToday(FLAG_DELETED_TODAY, total);
        // 2. 本轮/近期删除标记
        lastDeletionRoundId = currentRoundId;
        // 3. 今日已删集合（跨天清空）
        AccountState st = accountState(uid);
        String today = TimeUtil.getDateStr();
        if (!today.equals(st.deletedDate)) {
            st.deletedToday.clear();
            st.deletedDate = today;
        }
        if (deletedUserId != null && !deletedUserId.isEmpty()) {
            st.deletedToday.add(deletedUserId);
        }
        Log.record("好友总线🗑共享配额+1：今日已删" + total
                + (deletedUserId != null && !deletedUserId.isEmpty() ? "（含[" + deletedUserId + "]）" : ""));
    }

    private static AccountState accountState(String uid) {
        AccountState st = STATE_MAP.get(uid);
        if (st == null) {
            st = new AccountState();
            STATE_MAP.put(uid, st);
        }
        return st;
    }

    /** 今日是否已删除过该 userId（两套删除规则不重复处置）。 */
    public static boolean isDeletedToday(String uid, String userId) {
        if (uid == null || userId == null) {
            return false;
        }
        AccountState st = STATE_MAP.get(uid);
        if (st == null) {
            return false;
        }
        String today = TimeUtil.getDateStr();
        if (!today.equals(st.deletedDate)) {
            return false;
        }
        return st.deletedToday.contains(userId);
    }

    // ———— 本地缓存清理（删除成功后共用） ————

    /**
     * 同步清理支付宝本地好友缓存（通讯录删除后 afterDeleteFriend 的第一步），
     * 避免下一轮 initUser 又从 AliAccountDaoOp.getAllFriends() 把已删好友读回来，
     * 当成单向候选重复删除（服务端会返回 305「对方不是好友」）。
     * 好友清理与好友管理共用；任何异常都吞掉，不影响服务端已成功的删除结果。
     */
    public static void removeLocalFriendCache(String userId) {
        if (userId == null || userId.isEmpty()) {
            return;
        }
        try {
            ClassLoader classLoader = ApplicationHook.getClassLoader();
            if (classLoader != null) {
                Class<?> cacheClass = XHelpers.findClass(
                        "com.alipay.mobile.socialcommonsdk.bizdata.UserIndependentCache", classLoader);
                Class<?> daoClass = XHelpers.findClass(
                        "com.alipay.mobile.socialcommonsdk.bizdata.contact.data.AliAccountDaoOp", classLoader);
                Object dao = XHelpers.callStaticMethod(cacheClass, "getCacheObj", daoClass);
                XHelpers.callMethod(dao, "deleteAccountById", userId);
            }
        } catch (Throwable t) {
            Log.i(TAG, "removeLocalFriendCache err: " + userId);
        }
        try {
            UserIdMap.remove(userId);
        } catch (Throwable ignored) {
        }
    }

    // ———— 共享配额 ————

    /** 今日累计删除数（好友清理 + 单删合并）。 */
    public static int getDeletedToday(String uid) {
        return Status.getIntFlagToday(FLAG_DELETED_TODAY);
    }

    /**
     * 共享配额下还能删除几个人：maxPerDay<=0 不限；否则 maxPerDay - 今日已删。
     * 已达上限返回 0。
     */
    public static int remainingQuota(String uid, int maxPerDay) {
        if (maxPerDay <= 0) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, maxPerDay - getDeletedToday(uid));
    }

    // ———— 配置真相源（统一读 FriendCleanupModel 的字段） ————

    private static ModelFields cleanupFields() {
        try {
            return ConfigV2.INSTANCE.getModelFieldsMap().get("FriendCleanupModel");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 白名单是否包含该 userId（以 FriendCleanupModel.whiteList 为唯一真相源）。 */
    public static boolean isWhitelisted(String userId) {
        if (userId == null) {
            return false;
        }
        try {
            ModelFields fields = cleanupFields();
            if (fields == null) {
                return false;
            }
            ModelField<?> field = fields.get("whiteList");
            if (field instanceof SelectModelField) {
                Object value = ((SelectModelField) field).getValue();
                if (value instanceof Set) {
                    return ((Set<?>) value).contains(userId);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "isWhitelisted err:", t);
        }
        return false;
    }

    /** 读取至少保留好友数（FriendCleanupModel.keepMin），读不到返回 0。 */
    public static int getKeepMin() {
        try {
            ModelFields fields = cleanupFields();
            if (fields == null) {
                return 0;
            }
            ModelField<?> field = fields.get("keepMin");
            if (field instanceof IntegerModelField) {
                Integer v = ((IntegerModelField) field).getValue();
                return v == null ? 0 : v;
            }
        } catch (Throwable t) {
            Log.err(TAG, "getKeepMin err:", t);
        }
        return 0;
    }

    /** 读取每日删除上限（FriendCleanupModel.maxPerDay），0 表示不限。 */
    public static int getMaxPerDay() {
        try {
            ModelFields fields = cleanupFields();
            if (fields == null) {
                return 0;
            }
            ModelField<?> field = fields.get("maxPerDay");
            if (field instanceof IntegerModelField) {
                Integer v = ((IntegerModelField) field).getValue();
                return v == null ? 0 : v;
            }
        } catch (Throwable t) {
            Log.err(TAG, "getMaxPerDay err:", t);
        }
        return 0;
    }
}
