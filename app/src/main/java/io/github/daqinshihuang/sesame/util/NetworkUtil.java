package io.github.daqinshihuang.sesame.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;

/**
 * 网络就绪探测。
 *
 * <p><b>为什么需要它</b>：设备深睡后系统的 WiFi 省电策略会关掉 WiFi 射频，
 * 闹钟唤醒只保证 CPU 醒（{@code PARTIAL_WAKE_LOCK}），不保证 WiFi 射频已重连。
 * 此时进程立刻发 RPC，请求正好打在 WiFi 重连的空档上，宿主会弹「连接失败，请确认网络设置」。
 *
 * <p>判据用 {@code NET_CAPABILITY_VALIDATED} 而不是「有活动网络」：
 * 已连上但没通过连通性验证（WiFi 刚关联、还在 DHCP 或代理探测中）同样不可用。
 */
public final class NetworkUtil {

    /** 单次探测的轮询间隔 */
    private static final long POLL_INTERVAL_MS = 1000L;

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
