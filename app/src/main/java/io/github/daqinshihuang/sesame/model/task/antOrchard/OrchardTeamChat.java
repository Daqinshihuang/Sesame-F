package io.github.daqinshihuang.sesame.model.task.antOrchard;

import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;
import io.github.daqinshihuang.sesame.util.compat.XposedBridge;

/**
 * 合种邀请的跨设备好友消息通道。
 *
 * <p>发送：通过宿主 {@code MessageFactory.shareMessage(targetUserId, targetUserType, ShareModel, ext)}
 * 把官方邀请链接直接发到指定好友的消息会话；ShareModel 使用与官方 teamShare 分享一致的网页卡片模型，
 * 不弹联系人选择界面。
 *
 * <p>接收：hook 宿主聊天消息落库方法（{@code ChatMsgDaoOp.saveSingleMessage/saveMessages} 等），
 * 从新落库的 {@code ChatMsgObj} 字符串字段中识别 {@code source=teamShare&inviteCode=...}，
 * 交给 {@link OrchardTeam#recordReceivedInvite} 缓存。离线消息同步回来时同样会经过落库方法。
 */
public final class OrchardTeamChat {

    private static final String TAG = "OrchardTeamChat";

    private static final String SHARE_MODEL_CLASS = "com.alipay.mobile.personalbase.model.ShareModel";
    private static final String MESSAGE_FACTORY_CLASS = "com.alipay.mobile.socialchatsdk.chat.sender.MessageFactory";
    private static final String LOCAL_MSG_CLASS = "com.alipay.mobile.personalbase.model.LocalTempMessage";
    private static final String CHAT_DAO_CLASS = "com.alipay.mobile.socialcommonsdk.bizdata.chat.data.ChatMsgDaoOp";

    private static final String SHARE_TITLE = "快来加入我的合种";
    private static final String SHARE_DESC = "我就快领到了，你来也有1箱哦~";
    private static final String SHARE_ICON =
            "https://gw.alipayobjects.com/mdn/rms_d51da1/afts/img/A*OCPjRbUs7QEAAAAAAAAAAAAAARQnAQ";
    private static final String SHARE_IMAGE =
            "https://gw.alipayobjects.com/mdn/rms_bb688c/afts/img/A*VLAER41OFeAAAAAAAAAAAAAAARQnAQ";

    private static final String[] DAO_CLASSES = {
            "com.alipay.mobile.socialcommonsdk.bizdata.chat.data.ChatMsgDaoOp",
            "com.alipay.mobile.socialcommonsdk.bizdata.chat.data.PrivateMessagesDaoOp",
            "com.alipay.mobile.socialcommonsdk.bizdata.chat.data.GroupChatMsgDaoOp",
            "com.alipay.mobile.socialcommonsdk.bizdata.chat.data.DiscussionChatMsgDaoOp",
            "com.alipay.mobile.socialcommonsdk.bizdata.hichat.data.HiChatMsgDaoOp",
    };

    private static volatile ClassLoader hostClassLoader;
    private static volatile boolean installed;
    private static final Set<String> HOOKED_CLASSES = new HashSet<>();

    private OrchardTeamChat() {
    }

    public static void install(ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        hostClassLoader = classLoader;
        if (installed) {
            return;
        }
        installed = true;
        hookReceiveDaos(classLoader);
    }

    /**
     * 发送合种邀请给指定好友。
     *
     * @return 已成功把发送请求交给宿主
     */
    public static boolean sendInvite(String targetUid, String inviteCode, String captainUid) {
        if (StringUtil.isEmpty(targetUid) || StringUtil.isEmpty(inviteCode)) {
            return false;
        }
        String scheme = OrchardTeam.buildInviteScheme(inviteCode, captainUid);
        return sendShareCard(targetUid, SHARE_TITLE, SHARE_DESC, scheme);
    }

    private static boolean sendShareCard(String targetUid, String title, String desc, String scheme) {
        ClassLoader cl = hostClassLoader;
        if (cl == null) {
            Log.i(TAG, "sendScheme failed: classLoader null");
            return false;
        }
        try {
            Class<?> shareModelCls = Class.forName(SHARE_MODEL_CLASS, false, cl);
            Class<?> factoryCls = Class.forName(MESSAGE_FACTORY_CLASS, false, cl);
            Object model = shareModelCls.getDeclaredConstructor().newInstance();

            int typeWeb = getStaticInt(shareModelCls, "TYPE_WEB_PAGE", 3);
            // 只填官方分享卡片字段；不要把链接再塞进 text/扩展字段，否则宿主会额外发一条纯链接消息
            callSetter(model, "setType", typeWeb);
            callSetter(model, "setTitle", title);
            callSetter(model, "setDescription", desc);
            callSetter(model, "setUrl", scheme);
            callSetter(model, "setAppId", "68687599");
            callSetter(model, "setAppName", "芭芭农场");
            callSetter(model, "setAppLink", scheme);
            callSetter(model, "setThumb", SHARE_ICON);
            callSetter(model, "setBigImage", SHARE_IMAGE);

            String personType = getStaticString(cl, LOCAL_MSG_CLASS, "USER_TYPE_PERSON", "1");
            Method shareMessage = factoryCls.getDeclaredMethod("shareMessage",
                    String.class, String.class, shareModelCls, String.class);
            shareMessage.setAccessible(true);
            Object mfInst = null;
            if (!Modifier.isStatic(shareMessage.getModifiers())) {
                Constructor<?> ct = factoryCls.getDeclaredConstructor();
                ct.setAccessible(true);
                mfInst = ct.newInstance();
            }
            final Object fInst = mfInst;
            final Throwable[] invokeErr = new Throwable[1];
            Runnable call = () -> {
                try {
                    shareMessage.invoke(fInst, targetUid, personType, model, "");
                } catch (Throwable t) {
                    invokeErr[0] = t;
                }
            };
            // 宿主分享/聊天服务默认在主线程工作；任务线程调用时切主线程并等待提交完成
            if (Looper.myLooper() == Looper.getMainLooper()) {
                call.run();
            } else {
                CountDownLatch latch = new CountDownLatch(1);
                new Handler(Looper.getMainLooper()).post(() -> {
                    try {
                        call.run();
                    } finally {
                        latch.countDown();
                    }
                });
                latch.await(5, TimeUnit.SECONDS);
            }
            if (invokeErr[0] != null) {
                throw invokeErr[0];
            }
            Log.i(TAG, "shareMessage invoked target=" + targetUid + " personType=" + personType);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "sendScheme err:", t);
            return false;
        }
    }

    /** 兜底：从宿主聊天库补扫指定队长发来的邀请（落库钩子错过时尝试一次）。 */
    public static void scanLatestInvite(String captainUid) {
        ClassLoader cl = hostClassLoader;
        if (cl == null || StringUtil.isEmpty(captainUid)) {
            return;
        }
        try {
            Class<?> daoCls = XHelpers.findClassIfExists(CHAT_DAO_CLASS, cl);
            if (daoCls == null) {
                return;
            }
            String uid = io.github.daqinshihuang.sesame.util.idMap.UserIdMap.getCurrentUid();
            if (StringUtil.isEmpty(uid)) {
                return;
            }
            Object dao = XHelpers.newInstance(daoCls, uid, captainUid);
            Object last = XHelpers.callMethod(dao, "queryLastRecentMessage");
            inspectMessageObject(last);
        } catch (Throwable ignored) {
        }
    }

    // ================= 接收：hook 聊天消息落库 =================

    private static void hookReceiveDaos(ClassLoader cl) {
        for (String name : DAO_CLASSES) {
            try {
                Class<?> clazz = XHelpers.findClassIfExists(name, cl);
                if (clazz == null) {
                    continue;
                }
                synchronized (HOOKED_CLASSES) {
                    if (!HOOKED_CLASSES.add(name)) {
                        continue;
                    }
                }
                hookSaveMethods(clazz, "saveSingleMessage");
                hookSaveMethods(clazz, "saveMessages");
                hookSaveMethods(clazz, "insertBatchMessage");
                Log.debug("[" + TAG + "] receive hook installed: " + name);
            } catch (Throwable t) {
                Log.i(TAG, "hookReceiveDaos err " + name + ": " + t);
            }
        }
    }

    private static void hookSaveMethods(Class<?> clazz, String methodName) {
        try {
            XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null) {
                            return;
                        }
                        for (Object arg : param.args) {
                            inspectMessageArg(arg);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            Log.debug("[" + TAG + "] hook " + clazz.getSimpleName() + "#" + methodName + " err: " + t);
        }
    }

    private static void inspectMessageArg(Object arg) {
        if (arg == null) {
            return;
        }
        if (arg instanceof List) {
            for (Object item : (List<?>) arg) {
                inspectMessageObject(item);
            }
        } else if (arg instanceof Object[]) {
            for (Object item : (Object[]) arg) {
                inspectMessageObject(item);
            }
        } else {
            inspectMessageObject(arg);
        }
    }

    private static void inspectMessageObject(Object msg) {
        if (msg == null) {
            return;
        }
        try {
            String clsName = msg.getClass().getName();
            if (!clsName.contains("ChatMsg") && !clsName.contains("HiChatMsg") && !clsName.contains("Message")) {
                return;
            }
            StringBuilder text = new StringBuilder();
            String sender = "";
            long messageTime = 0L;
            Class<?> c = msg.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    try {
                        String fn = f.getName();
                        String fnLower = fn.toLowerCase();
                        if (fnLower.contains("createtime") || fnLower.contains("sendtime")
                                || fnLower.contains("msgtime") || fnLower.contains("timestamp")
                                || fnLower.equals("gmtcreate")) {
                            f.setAccessible(true);
                            Object tv = f.get(msg);
                            if (tv instanceof Number) {
                                long t = ((Number) tv).longValue();
                                if (t > 0L && (t < 100000000000L ? t * 1000L : t) > messageTime) {
                                    messageTime = t < 100000000000L ? t * 1000L : t;
                                }
                            }
                        }
                        if (!String.class.equals(f.getType())) {
                            continue;
                        }
                        f.setAccessible(true);
                        Object v = f.get(msg);
                        if (!(v instanceof String)) {
                            continue;
                        }
                        String s = (String) v;
                        if (s.isEmpty()) {
                            continue;
                        }
                        if (sender.isEmpty() && (fn.contains("Sender") || fn.contains("FromUser")
                                || fn.contains("sendUser") || fn.equals("from"))) {
                            sender = s;
                        }
                        if (s.contains("inviteCode") || s.contains("teamShare")) {
                            text.append(s).append('\n');
                        }
                    } catch (Throwable ignored) {
                    }
                }
                c = c.getSuperclass();
            }
            if (text.length() <= 0) {
                return;
            }
            String allText = text.toString();
            OrchardTeam.InviteLink link = OrchardTeam.parseInviteLink(allText);
            if (link == null) {
                return;
            }
            String from = StringUtil.isEmpty(sender) ? link.userId : sender;
            OrchardTeam.recordReceivedInvite(from, text.toString(), messageTime);
        } catch (Throwable ignored) {
        }
    }

    // ================= 反射小工具 =================

    private static void callSetter(Object obj, String setterName, Object value) {
        try {
            for (Method m : obj.getClass().getMethods()) {
                if (m.getName().equals(setterName) && m.getParameterTypes().length == 1) {
                    m.setAccessible(true);
                    m.invoke(obj, value);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static int getStaticInt(Class<?> clazz, String field, int def) {
        try {
            Field f = clazz.getDeclaredField(field);
            f.setAccessible(true);
            Object v = f.get(null);
            if (v instanceof Number) {
                return ((Number) v).intValue();
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static String getStaticString(ClassLoader cl, String className, String field, String def) {
        try {
            Class<?> c = XHelpers.findClassIfExists(className, cl);
            if (c == null) {
                return def;
            }
            Field f = c.getDeclaredField(field);
            f.setAccessible(true);
            Object v = f.get(null);
            if (v != null) {
                return String.valueOf(v);
            }
        } catch (Throwable ignored) {
        }
        return def;
    }
}
