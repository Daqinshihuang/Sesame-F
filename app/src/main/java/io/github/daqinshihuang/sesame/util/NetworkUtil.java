package io.github.daqinshihuang.sesame.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.PowerManager;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;

/**
 * 网络就绪探测与唤醒。
 *
 * <p><b>为什么需要它</b>：设备深睡后系统的省电策略会关掉 WiFi 射频、把移动数据挂起，
 * 闹钟唤醒只保证 CPU 醒（{@code PARTIAL_WAKE_LOCK}），不保证无线电已恢复。
 * 此时进程立刻发 RPC，请求正好打在链路空档上，宿主会弹「连接失败，请确认网络设置」。
 *
 * <p>判据用 {@code NET_CAPABILITY_VALIDATED} 而不是「有活动网络」：
 * 已连上但没通过连通性验证（WiFi 刚关联、还在 DHCP 或代理探测中）同样不可用。
 *
 * <p><b>锁屏下判据会失真</b>：深睡期间系统可能把活动网络摘掉（{@code getActiveNetwork()} 为 null），
 * 而进程实际仍能发包（日志里出现过「判未就绪但拿到了网关响应」）。
 * 故「判未就绪」只用来决定<b>等不等</b>，不作为「放弃本轮」的依据。
 */
public final class NetworkUtil {

    /** 单次探测的轮询间隔 */
    private static final long POLL_INTERVAL_MS = 1000L;

    /** 主动拉起网络的请求；等待窗口结束后要主动撤掉，否则会一直占着系统资源 */
    private static ConnectivityManager.NetworkCallback wakeCallback;

    private NetworkUtil() {
    }

    /**
     * 当前网络是否已就绪（能正常收发数据）。
     * <p>取不到任何信息时按「已就绪」处理：宁可照常跑一轮，也不能因为探测失败就不执行。
     */
    public static boolean isNetworkReady() {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null) {
                return true;
            }
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return true;
            }
            Network network = cm.getActiveNetwork();
            if (network == null) {
                return false;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) {
                return false;
            }
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return false;
            }
            // VALIDATED 表示系统已确认这条链路真的能出去；
            // 部分定制系统不回报这个标志，此时退回「有网络就绪」的宽松判定
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                return true;
            }
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * 设备是否处于 Doze（深度休眠）模式。
     * <p>Doze 下系统会<b>直接暂停应用的网络访问</b>，这不是模块能绕过的：
     * 只能靠用户把支付宝加入电池优化白名单。返回 true 时调用方应记日志提示。
     * <p>取不到信息时按「不在 Doze」处理，避免误报干扰判断。
     */
    public static boolean isDeviceIdle() {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null) {
                return false;
            }
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return false;
            }
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && pm.isDeviceIdleMode();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 主动请求系统把网络拉起来：唤醒 WiFi 射频 / 重新激活移动数据。
     * <p><b>为什么必须主动做</b>：闹钟（{@code RTC_WAKEUP}）只唤醒 CPU，
     * 夜间深睡时 WiFi 与移动数据的无线电都被省电策略关掉，进程干等是等不回来的。
     * {@code requestNetwork} 会让系统立刻去建立满足条件的网络，
     * 相当于替用户「点一下」重连。
     * <p>需要宿主（支付宝）持有的 {@code CHANGE_NETWORK_STATE} 权限；
     * 拿不到或系统不支持时静默放弃，等同于原来的行为。
     */
    public static synchronized void wakeNetwork() {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null) {
                return;
            }
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return;
            }
            releaseWakeRequest(cm);
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            // 回调只用来持有请求（系统在请求存续期间维持网络），不关心具体事件
            wakeCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    // 网络已拉起：请求继续持有到 releaseWakeRequest，避免立刻又掉回省电
                }
            };
            cm.requestNetwork(request, wakeCallback);
        } catch (Throwable t) {
            wakeCallback = null;
        }
    }

    /** 撤掉 {@link #wakeNetwork()} 的网络请求；幂等，可重复调用 */
    public static synchronized void releaseWakeRequest() {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null) {
                wakeCallback = null;
                return;
            }
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                wakeCallback = null;
                return;
            }
            releaseWakeRequest(cm);
        } catch (Throwable ignored) {
            wakeCallback = null;
        }
    }

    private static void releaseWakeRequest(ConnectivityManager cm) {
        if (wakeCallback == null) {
            return;
        }
        try {
            cm.unregisterNetworkCallback(wakeCallback);
        } catch (Throwable ignored) {
            // 已注册过或系统已回收，都无需处理
        } finally {
            wakeCallback = null;
        }
    }

    /**
     * 等网络就绪，最长等 {@code timeoutMillis} 毫秒。
     *
     * @param timeoutMillis 最长等待时间；小于等于 0 表示不等待
     * @return true=已就绪；false=超时仍未就绪（调用方通常仍应继续执行）
     */
    public static boolean awaitNetworkReady(long timeoutMillis) {
        if (timeoutMillis <= 0 || isNetworkReady()) {
            return isNetworkReady();
        }
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            TimeUtil.sleep(POLL_INTERVAL_MS);
            if (isNetworkReady()) {
                return true;
            }
        }
        return false;
    }
}
