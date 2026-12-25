package io.github.daqinshihuang.sesame.hook;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import io.github.daqinshihuang.sesame.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 按用户勾选隐藏支付宝底栏按钮（理财 / 视频 / 消息）。
 *
 * <p><b>关闭即彻底不介入</b>：一个都不勾选时 {@link #syncTabs} 直接返回，
 * 不遍历视图树、不读 View 属性、不写任何状态。此前已隐藏的项会被主动还原。
 *
 * <p><b>为什么只动单个 tab 的 visibility</b>：底栏是 LinearLayout + weight，
 * 单个 tab 设 GONE 后其余 tab 自动均分宽度，不留空位。
 * （曾误把整个底栏容器设 GONE，导致宿主布局重建循环 → 闪退。）
 *
 * <p><b>为什么不做坐标排序</b>：GONE 的 View 坐标恒为 (0,0)，
 * 按 x 排序会把隐藏状态写到错误的 tab 上。这里对每个 tab 独立判定。
 *
 * <p><b>不碰红点 BadgeView</b>：它有自身的动画/刷新链路，外部改写会与宿主冲突。
 */
public final class AlipayTabHook {

    private static final String TAG = "AlipayTabHook";

    /**
     * 底栏按钮的类名后缀。
     *
     * <p>支付宝底栏并非同一种 View：
     * {@code TabWidgetItemView}（首页/我的等）与
     * {@code LifeTabWidgetItemView}（视频，独立业务）。
     * 用后缀匹配才能两者都覆盖。
     */
    private static final String CLS_TAB_SUFFIX = "TabWidgetItemView";

    /** 可隐藏项：配置 code → 底栏文案 */
    private static final String[][] TABS = {
            {"finance", "理财"},
            {"video", "视频"},
            {"message", "消息"},
    };

    /** 单次遍历的最大节点数，防止极端布局下递归过深 */
    private static final int MAX_NODES = 3000;

    /** 收集上限，避免异构页面里误收大量节点 */
    private static final int MAX_RESULTS = 16;

    /** 原始 visibility，用于还原 */
    private static final WeakHashMap<View, Integer> sOrigVis = new WeakHashMap<>();
    /** 原始 clickable，用于还原 */
    private static final WeakHashMap<View, Boolean> sOrigClickable = new WeakHashMap<>();

    private AlipayTabHook() {
    }

    /**
     * 在 Activity 恢复后调用。
     *
     * <p>配置为空 = 功能关闭：直接返回，并对之前动过的 View 做一次还原。
     */
    public static void syncTabs(final Activity activity) {
        if (activity == null) {
            return;
        }
        // 先看配置是否真的存在：读不到 ≠ 关闭，读不到时什么都不做
        final Set<String> strict = readHiddenKeysStrict();
        if (strict == null) {
            if (diagBudget > 0) {
                Log.i(TAG, "进入 syncTabs 但读不到配置（文件不存在），跳过");
            }
            return;
        }
        final Set<String> hidden = strict;

        // 配置存在且为空 → 功能关闭：还原曾改过的东西，然后什么都不做
        if (hidden.isEmpty()) {
            if (!sOrigVis.isEmpty()) {
                restoreAll();
                Log.i(TAG, "未勾选任何项，已还原底栏");
            }
            return;
        }

        // 只在支付宝首页（有底栏的页面）处理，避免给其它页面增加开销
        if (!isHostPage(activity)) {
            return;
        }

        // 每次 onResume 都对齐一次底栏状态。
        //
        // 不做整体去重的理由：切换支付宝账号时宿主会重建底栏 View，
        // 但 AlipayLogin 实例可能被复用 —— 按「类名+实例+配置」去重会把新的
        // View 树误判为「已处理」，导致新账号的隐藏设置不生效，必须重启支付宝才行。
        // apply() 内部对每个 tab 都有幂等判断（状态一致就不写属性），
        // 因此重复调用不会引起闪烁，只会多一次很浅的树遍历。
        //
        // 仅在「同一次 onResume 风暴」内做极短去重：200ms 内的重复调用合并。
        long now = System.currentTimeMillis();
        if (now - sLastApplyAt < 200L) {
            return;
        }
        sLastApplyAt = now;

        // 延后到首帧绘制完成后写属性：onResume 时底栏还在做入场动画
        final View decor = decorOf(activity);
        if (decor == null) {
            return;
        }
        // 已有重试链在跑就不再叠加：onResume 可能连续触发，
        // 每次都起一条链会造成同一时刻多份重试并行、互相抢写。
        synchronized (APPLY_LOCK) {
            if (sApplyPending) {
                return;
            }
            sApplyPending = true;
        }
        scheduleApply(activity, hidden, 600L, 0);
    }

    /** 应用调度锁，保证同一时刻只有一条应用/重试链 */
    private static final Object APPLY_LOCK = new Object();

    /** 是否已有应用链在执行（含重试） */
    private static boolean sApplyPending = false;

    /** 底栏未就绪时的重试间隔（毫秒），最多重试这么多次 */
    private static final long[] RETRY_DELAYS = {400L, 800L, 1500L, 2500L};

    /**
     * 调度一次 apply，底栏没建好则按 {@link #RETRY_DELAYS} 重试。
     *
     * <p>切号后宿主会重建底栏，固定延时可能落在「还没建」的时间点。
     * 此刻不重试的话，用户会看到隐藏设置没生效，只能重启支付宝。
     */
    private static void scheduleApply(final Activity activity, final Set<String> hidden,
                                      long delay, final int attempt) {
        View decor = decorOf(activity);
        if (decor == null) {
            return;
        }
        decor.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        releasePending();
                        return;
                    }
                    boolean done = apply(activity, hidden);
                    if (!done && attempt < RETRY_DELAYS.length) {
                        scheduleApply(activity, hidden, RETRY_DELAYS[attempt], attempt + 1);
                    } else {
                        releasePending();
                    }
                } catch (Throwable t) {
                    Log.printStackTrace(TAG + "#scheduleApply", t);
                    releasePending();
                }
            }
        }, delay);
    }

    /** 释放应用链标志 */
    private static void releasePending() {
        synchronized (APPLY_LOCK) {
            sApplyPending = false;
        }
    }

    /** 上次实际应用的时间，用于合并同一轮 onResume 风暴里的重复调用 */
    private static volatile long sLastApplyAt = 0L;

    /** 是否是需要处理的宿主页面（只认支付宝首页，带底栏的那个） */
    private static boolean isHostPage(Activity activity) {
        try {
            return activity.getClass().getName().endsWith(".AlipayLogin");
        } catch (Throwable t) {
            return false;
        }
    }

    /** 供诊断用：是否为支付宝首页 Activity */
    public static boolean isHostPageForDiag(Activity activity) {
        return isHostPage(activity);
    }

    /**
     * 挂载底栏隐藏所需的 {@code Activity.onResume}。
     *
     * <p>与验证码模块完全解耦：验证码的 onResume hook 可能因共存排查被关闭，
     * 但底栏隐藏必须始终可用，因此单独挂载、单独判定。
     *
     * <p>未勾选任何项时不挂 hook，进程内不留执行路径。
     */
    /**
     * 挂载底栏隐藏所需的 {@code Activity.onResume}。
     *
     * <p>与验证码模块完全解耦：验证码的 onResume hook 可能因共存排查被关闭，
     * 但底栏隐藏必须始终可用，因此单独挂载、单独判定。
     *
     * <p><b>始终挂载</b>，不按「启动时是否已勾选」决定：
     * 若启动时未勾选就不挂，用户之后在设置里勾上后必须重启支付宝才生效，
     * 体验很差。挂上后由 {@link #syncTabs} 每次读配置，
     * 为空时只做一次文件 stat 就返回，开销可忽略。
     */
    public static void install() {
        try {
            io.github.daqinshihuang.sesame.util.XHelpers.findAndHookMethod(
                    android.app.Activity.class, "onResume",
                    new io.github.daqinshihuang.sesame.util.compat.XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object activity = param.thisObject;
                                if (activity instanceof Activity) {
                                    syncTabs((Activity) activity);
                                }
                            } catch (Throwable t) {
                                Log.printStackTrace(TAG + "#onResume", t);
                            }
                        }
                    });
            Log.i(TAG, "已挂载底栏同步 Hook");
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#install", t);
        }
    }

    /**
     * 独立挂载 Activity.finish 诊断。
     *
     * <p>不依赖 PuzzleCaptchaHook：当验证码 Hook 被整体跳过时，
     * 仍能记录 AlipayLogin 被 finish 的调用堆栈，用于定位宿主退出原因。
     */
    public static void installFinishDiag() {
        try {
            io.github.daqinshihuang.sesame.util.XHelpers.findAndHookMethod(
                    android.app.Activity.class, "finish",
                    new io.github.daqinshihuang.sesame.util.compat.XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object a = param.thisObject;
                                if (!(a instanceof Activity)) {
                                    return;
                                }
                                if (!isHostPage((Activity) a)) {
                                    return;
                                }
                                Log.i(TAG, "【AlipayLogin 即将 finish】调用堆栈：\n"
                                        + android.util.Log.getStackTraceString(new Throwable()));
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            Log.i(TAG, "已挂载独立 finish 诊断");
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#installFinishDiag", t);
        }
    }

    private static View decorOf(Activity activity) {
        try {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return null;
            }
            return activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 执行一次同步：把每个 tab 的可见性对齐到配置。返回是否已处理到底栏 */
    private static boolean apply(Activity activity, Set<String> hidden) {
        View decor = decorOf(activity);
        if (decor == null) {
            return false;
        }
        List<View> tabs = new ArrayList<>();
        collectTabs(decor, tabs, new int[]{MAX_NODES});
        if (tabs.isEmpty()) {
            // 底栏尚未创建（切号后宿主会重建底栏，此刻可能还没建好）。
            // 不能就此放弃：调度一次有限重试，否则用户会看到「隐藏设置没生效」。
            return false;
        }
        StringBuilder sb = null;
        if (diagBudget > 0) {
            diagBudget--;
            sb = new StringBuilder("底栏").append(tabs.size()).append("项:");
        }
        for (View tab : tabs) {
            String code = resolveCode(tab);
            if (sb != null) {
                sb.append(" text=").append(textOf(tab)).append(",code=").append(code);
            }
            if (code == null) {
                continue;
            }
            setHiddenState(tab, hidden.contains(code));
        }
        if (sb != null) {
            Log.i(TAG, sb.toString());
            // 一次性输出底栏完整结构：父容器类型、LayoutParams、子项数量
            if (diagBudget == 0) {
                dumpBarStructure(tabs);
            }
        }
        return true;
    }

    /** 诊断：输出底栏容器的完整结构，用于判断宿主是否校验子项数量/布局参数 */
    private static void dumpBarStructure(List<View> tabs) {
        try {
            if (tabs.isEmpty()) {
                return;
            }
            View first = tabs.get(0);
            View parent = (View) first.getParent();
            StringBuilder sb = new StringBuilder("【底栏结构】");
            sb.append(" parent=").append(parent == null ? "null" : parent.getClass().getName());
            if (parent instanceof ViewGroup) {
                ViewGroup pg = (ViewGroup) parent;
                sb.append(" children=").append(pg.getChildCount());
                sb.append(" orientation=").append(orientationOf(pg));
            }
            sb.append(" | tab的LayoutParams:");
            for (int i = 0; i < Math.min(tabs.size(), 6); i++) {
                View t = tabs.get(i);
                ViewGroup.LayoutParams lp = t.getLayoutParams();
                sb.append(" [").append(i).append("]");
                sb.append(t.getClass().getSimpleName());
                if (lp != null) {
                    sb.append(" w=").append(lp.width).append(",h=").append(lp.height);
                    if (lp instanceof android.widget.LinearLayout.LayoutParams) {
                        sb.append(",weight=")
                          .append(((android.widget.LinearLayout.LayoutParams) lp).weight);
                    }
                } else {
                    sb.append(" lp=null");
                }
                sb.append(",vis=").append(t.getVisibility());
            }
            // 再往上两层，看是否有额外的包装容器
            View p2 = parent == null ? null : (View) parent.getParent();
            if (p2 != null) {
                sb.append(" | grandparent=").append(p2.getClass().getName());
                if (p2 instanceof ViewGroup) {
                    sb.append("(children=").append(((ViewGroup) p2).getChildCount()).append(")");
                }
            }
            Log.i(TAG, sb.toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#dumpBarStructure", t);
        }
    }

    /** 取容器的排列方向（LinearLayout 才有） */
    private static String orientationOf(ViewGroup group) {
        try {
            if (group instanceof android.widget.LinearLayout) {
                return ((android.widget.LinearLayout) group).getOrientation() == 0
                        ? "HORIZONTAL" : "VERTICAL";
            }
        } catch (Throwable ignored) {
        }
        return "?";
    }

    /** apply 阶段诊断输出剩余次数 */
    private static int diagBudget = 4;

    /**
     * 诊断模式开关：为 true 时只 dump 结构、不修改任何 View。
     *
     * <p>当前支付宝（12.12.50）在隐藏底栏 tab 后，若用户点击底栏会触发
     * AlipayLogin 自行 finish —— 因为宿主内部的 tab 列表/索引映射仍按原始数量维护，
     * 视图数量变化后点按位置对不上。在找到「创建时就不添加」的方案前，
     * 先停止写入，避免继续制造崩溃。
     */
    private static final boolean DIAG_ONLY = false;

    /**
     * 设置隐藏/恢复。
     *
     * <p>用 GONE：底栏按 weight 均分，剩余 tab 自动铺满，不留空位。
     * 只对单个 tab 生效，不触碰其父容器。
     */
    private static void setHiddenState(View view, boolean hide) {
        if (DIAG_ONLY) {
            Log.i(TAG, "诊断模式：跳过写入 " + (hide ? "隐藏" : "恢复") + " " + textOf(view));
            return;
        }
        try {
            // 只在「尚未记录」且「当前可见」时记录基线：
            // 若在已隐藏状态下记录，会把 GONE 当作原始状态，导致之后无法正确恢复。
            if (!sOrigVis.containsKey(view) && view.getVisibility() == View.VISIBLE) {
                sOrigVis.put(view, view.getVisibility());
                sOrigClickable.put(view, view.isClickable());
                sOrigAlpha.put(view, view.getAlpha());
            }
            Integer origVis = sOrigVis.get(view);
            int targetVis = hide ? View.GONE : (origVis == null ? View.VISIBLE : origVis);
            boolean targetClick = !hide && Boolean.TRUE.equals(sOrigClickable.get(view));
            Float origAlpha = sOrigAlpha.get(view);
            float targetAlpha = hide ? 0f : (origAlpha == null ? 1f : origAlpha);
            boolean changed = false;
            // 与 GodMode 一致：alpha 归零 + 不可点击 + GONE 三件套
            if (Float.compare(view.getAlpha(), targetAlpha) != 0) {
                view.setAlpha(targetAlpha);
                changed = true;
            }
            if (view.isClickable() != targetClick) {
                view.setClickable(targetClick);
                changed = true;
            }
            if (view.getVisibility() != targetVis) {
                view.setVisibility(targetVis);
                changed = true;
            }
            if (changed) {
                Log.i(TAG, (hide ? "已隐藏" : "已恢复") + "底栏项 " + textOf(view));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#setHiddenState", t);
        }
    }

    /** 原始 alpha，用于还原 */
    private static final WeakHashMap<View, Float> sOrigAlpha = new WeakHashMap<>();

    /** 还原所有动过的 View（功能关闭时调用） */
    private static void restoreAll() {
        for (View v : new ArrayList<>(sOrigVis.keySet())) {
            try {
                Integer vis = sOrigVis.get(v);
                if (vis != null) {
                    v.setVisibility(vis);
                }
                Boolean c = sOrigClickable.get(v);
                if (c != null) {
                    v.setClickable(c);
                }
                Float a = sOrigAlpha.get(v);
                if (a != null) {
                    v.setAlpha(a);
                }
            } catch (Throwable t) {
                // 还原失败意味着这个视图会停留在被改过的状态，留痕便于排查"底栏偶尔异常"
                Log.debug(TAG + "#restoreAll 还原视图状态失败: " + t);
            }
        }
        sOrigVis.clear();
        sOrigClickable.clear();
        sOrigAlpha.clear();
        sLastApplyAt = 0L;
        releasePending();
    }

    /**
     * 判定 tab 属于哪个配置 code。
     *
     * <p>只用文案与无障碍描述，不向宿主 View 写 tag ——
     * setTag 可能覆盖宿主自己使用的 tag，属于不该有的副作用。
     */
    private static String resolveCode(View tab) {
        String code = codeOf(textOf(tab));
        if (code == null) {
            code = codeOf(descOf(tab));
        }
        return code;
    }

    /** 文案 → code，空文案返回 null */
    private static String codeOf(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }
        for (String[] tab : TABS) {
            if (tab[1].equals(t)) {
                return tab[0];
            }
        }
        return null;
    }

    /** 取子视图里第一个非空文案（限制递归深度，避免极端布局栈溢出） */
    private static String textOf(View view) {
        return textOf(view, 0);
    }

    private static String textOf(View view, int depth) {
        if (view == null || depth > 8) {
            return "";
        }
        if (view instanceof TextView) {
            String t = String.valueOf(((TextView) view).getText()).trim();
            if (!t.isEmpty()) {
                return t;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                String t = textOf(group.getChildAt(i), depth + 1);
                if (t != null && !t.isEmpty()) {
                    return t;
                }
            }
        }
        return "";
    }

    /** 取自身或子视图的 contentDescription */
    private static String descOf(View view) {
        try {
            CharSequence d = view.getContentDescription();
            if (d != null && d.length() > 0) {
                return String.valueOf(d).trim();
            }
        } catch (Throwable ignored) {
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                String t = descOf(group.getChildAt(i));
                if (t != null && !t.isEmpty()) {
                    return t;
                }
            }
        }
        return "";
    }

    /** 按类名后缀收集底栏 tab */
    private static void collectTabs(View view, List<View> out, int[] budget) {
        if (view == null || budget[0] <= 0 || out.size() >= MAX_RESULTS) {
            return;
        }
        budget[0]--;
        if (view.getClass().getName().endsWith(CLS_TAB_SUFFIX)) {
            out.add(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                collectTabs(group.getChildAt(i), out, budget);
            }
        }
    }

    /** 配置文件的最后修改时间，变化时才重新解析 */
    private static volatile long configStamp = -1L;
    /** 缓存已解析的隐藏集合（只读使用，不可原地修改） */
    private static volatile Set<String> cachedHidden = new java.util.HashSet<>();

    /**
     * 严格读取被勾选（要隐藏）的 code 集合。
     *
     * <p>返回 {@code null} 表示「配置文件还不存在，无法判断」，
     * 与「配置存在但内容为空」（返回空集合，表示功能关闭）严格区分：
     * 支付宝进程刚启动时模块 App 可能还没写盘，此时不能误判为关闭。
     *
     * <p>支付宝进程与模块 App 是不同进程，广播在分身空间下不可靠，
     * 这里按文件修改时间判断是否需要重新解析。
     */
    private static Set<String> readHiddenKeysStrict() {
        try {
            java.io.File file = new java.io.File(
                    io.github.daqinshihuang.sesame.util.FileUtil.MAIN_DIRECTORY_FILE, "appConfig.json");
            if (!file.exists()) {
                return null;
            }
            long stamp = file.lastModified();
            if (stamp != configStamp) {
                configStamp = stamp;
                cachedHidden = parseHiddenFromFile(file);
            }
            return cachedHidden;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#readHiddenKeysStrict", t);
            return null;
        }
    }

    /** 从 appConfig.json 里解析 hideAlipayTabs 数组 */
    private static Set<String> parseHiddenFromFile(java.io.File file) {
        Set<String> out = new java.util.HashSet<>();
        try {
            StringBuilder sb = new StringBuilder();
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(file), "UTF-8"));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            } finally {
                reader.close();
            }
            org.json.JSONObject root = new org.json.JSONObject(sb.toString());
            org.json.JSONArray array = root.optJSONArray("hideAlipayTabs");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String item = array.optString(i, "");
                    if (!item.isEmpty()) {
                        out.add(item);
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#parseHiddenFromFile", t);
        }
        return out;
    }
}
