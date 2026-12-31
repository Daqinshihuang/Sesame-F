package io.github.daqinshihuang.sesame.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodReplacement;

/**
 * 拦截支付宝「下载新版本客户端」：只记录下载地址（供 versionCode 用），不去真正下载。
 *
 * <p>背景：支付宝「检查更新」→ 点击「立即更新」后会走
 * {@code UpdateServicesImpl.performForegroundDownload(url, md5, flag, version)}
 * （或后备 {@code performFallbackDownload}）去下 180MB 的 APK。我们只需要
 * {@code downloadURL}（用来 Range 读 APK 的 manifest 拿 versionCode），不需要真的把包下下来。
 *
 * <p>做法：
 * <ul>
 *   <li>hook {@code com.alipay.mobile.about.service.UpdateUtils.setUpdateRes(ClientUpgradeRes)}：
 *       检测结果写入静态缓存时把 {@code downloadURL} / {@code newestVersion} 记到共享目录
 *       {@code upgrade_download_url.txt}，后续 versionCode 读取直接用它（不用再靠下载）。</li>
 *   <li>hook {@code UpdateServicesImpl.performForegroundDownload / performFallbackDownload}：
 *       整个方法短路（afterHookedMethod 里 return 前把结果改空无法阻止原方法体的执行，所以用
 *       {@code XC_MethodReplacement} 直接替换成记录 url + 空操作），这样不会真的开始下载。</li>
 * </ul>
 *
 * <p>开关：跟随自定义版本号总开关（{@code AppConfig.fakeVersionEnabled}）——只有用户打开
 * 「自定义版本号」并且有「获取最新版本号」需求时才拦；开关关着完全不干预支付宝行为。
 */
public final class UpdateDownloadHook {

    private static final String TAG = "UpdateDownloadHook";

    /** 共享目录里记录最近一次检测到的下载地址（App 侧的「获取最新版本号」会用到） */
    private static final String URL_FILE = "upgrade_download_url.txt";

    private static volatile boolean installed;

    private UpdateDownloadHook() {
    }

    public static void install(ClassLoader classLoader) {
        if (installed) {
            return;
        }
        if (classLoader == null) {
            return;
        }
        installed = true;
        try {
            Class<?> utilsCls = classLoader.loadClass("com.alipay.mobile.about.service.UpdateUtils");
            // 1) setUpdateRes：把下载地址记录下来（这是「检测更新」返回结果时的写入点）
            try {
                java.util.Set<XC_MethodHook.Unhook> unhooks = io.github.daqinshihuang.sesame.util.compat.XposedBridge.hookAllMethods(utilsCls, "setUpdateRes",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    Object res = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                    if (res == null) {
                                        return;
                                    }
                                    String url = readString(res, "downloadURL");
                                    String newest = readString(res, "newestVersion");
                                    String upgradeVer = readString(res, "upgradeVersion");
                                    String status = readString(res, "resultStatus");
                                    if (url != null && !url.isEmpty()) {
                                        writeUrlCache(url, newest, upgradeVer, status);
                                        Log.i(TAG, "检测更新结果: newest=" + newest + " status=" + status
                                                + " downloadURL(已记录,不下载)");
                                    }
                                } catch (Throwable t) {
                                    Log.err(TAG, "setUpdateRes hook err:", t);
                                }
                            }
                        });
                Log.i(TAG, "已挂载 UpdateUtils.setUpdateRes（" + (unhooks == null ? 0 : unhooks.size()) + " 个重载）");
            } catch (Throwable t) {
                Log.i(TAG, "setUpdateRes hook 失败: " + t);
            }
        } catch (Throwable t) {
            Log.i(TAG, "UpdateUtils 类不可用: " + t);
        }

        // 2) 真正开始下载的两个入口：短路掉，不下载
        try {
            Class<?> implCls = classLoader.loadClass("com.alipay.mobile.about.service.UpdateServicesImpl");
            StringBuilder names = new StringBuilder();
            for (java.lang.reflect.Method m : implCls.getDeclaredMethods()) {
                if (m.getName().toLowerCase().contains("download")) {
                    names.append(m.getName()).append("(").append(m.getParameterCount()).append(") ");
                }
            }
            Log.i(TAG, "UpdateServicesImpl 含 download 的方法: " + names);
            hookDownloadEntry(implCls, "performForegroundDownload");
            hookDownloadEntry(implCls, "performFallbackDownload");
        } catch (Throwable t) {
            Log.i(TAG, "UpdateServicesImpl 不可用: " + t);
        }

        // 3) 静默下载：分身里「检测更新」走的这条（文件落到 files/ndownload/）
        //    入口是 SilentDownloadServiceImpl.startSilentDownload(url, md5, callback)
        try {
            Class<?> silentCls = classLoader.loadClass(
                    "com.alipay.mobile.framework.service.common.impl.SilentDownloadServiceImpl");
            hookDownloadEntry(silentCls, "startSilentDownload");
        } catch (Throwable t) {
            Log.i(TAG, "SilentDownloadServiceImpl 不可用: " + t);
        }

        // 4) 通用下载总线：PTN 加速下载（文件落到 files/ptn/root/*.dat）绕过上面几个入口，
        //    实测 999 点「检测更新」走的就是这条。DownloadManager.addDownload(DownloadRequest) 是所有
        //    （包括 PTN）下载的统一入口，必须在这里拦。
        try {
            Class<?> dmCls = classLoader.loadClass(
                    "com.alipay.mobile.common.transport.download.DownloadManager");
            hookDownloadManagerAddDownload(dmCls);
        } catch (Throwable t) {
            Log.i(TAG, "DownloadManager 不可用: " + t);
        }
    }

    /**
     * 拦 DownloadManager.addDownload：参数是 DownloadRequest / (String url, String path, ...)。
     * 用 getUrl()/getPath() 反射取 URL 与落盘路径，判断是不是「支付宝本体更新包」：
     * 只有命中 apk 更新（url 以 .apk 结尾 或 path 含 wallet_/ndownload/ptn）才返回 null 让它不下载，
     * 其它下载（小程序资源、图片等）原样放行，避免影响支付宝正常功能。
     */
    private static void hookDownloadManagerAddDownload(Class<?> dmCls) {
        try {
            java.util.Set<XC_MethodHook.Unhook> unhooks = io.github.daqinshihuang.sesame.util.compat.XposedBridge.hookAllMethods(dmCls, "addDownload",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getFakeVersionEnabled()
                                        != Boolean.TRUE) {
                                    return;
                                }
                                String url = "";
                                String path = "";
                                Object a0 = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                if (a0 instanceof String) {
                                    url = (String) a0;
                                    if (param.args.length > 1 && param.args[1] instanceof String) {
                                        path = (String) param.args[1];
                                    }
                                } else if (a0 != null) {
                                    url = invokString(a0, "getUrl");
                                    path = invokString(a0, "getPath");
                                }
                                if (!isApkUpdateTarget(url, path)) {
                                    return;
                                }
                                Log.i(TAG, "拦下更新包下载(DownloadManager.addDownload)：url=" + url
                                        + " path=" + path + "（只记地址，不下载）");
                                if (url.startsWith("http")) {
                                    upsertUrlCache(url);
                                }
                                // 短路下载；原方法返回 Future，给一个已完成的空 Future（避免调用方 NPE）
                                param.setResult(emptyFuture(param));
                            } catch (Throwable t) {
                                Log.err(TAG, "拦 DownloadManager.addDownload err:", t);
                            }
                        }
                    });
            Log.i(TAG, "已拦截下载入口 DownloadManager.addDownload（"
                    + (unhooks == null ? 0 : unhooks.size()) + " 个重载）");
        } catch (Throwable t) {
            Log.i(TAG, "hook DownloadManager.addDownload 失败: " + t);
        }
    }

    /** 是否是支付宝本体的更新包下载（其它图片/资源下载不拦） */
    private static boolean isApkUpdateTarget(String url, String path) {
        String u = url == null ? "" : url.toLowerCase();
        String p = path == null ? "" : path.toLowerCase();
        if (u.endsWith(".apk") || u.contains(".apk?") || u.contains("client_release")) return true;
        // 只认「更新包路径」：ApkUpdate 目录 / wallet_ 包名 / *.apk。
        // 不能按 /ptn/ 或 ndownload 判——那是通用下载通道，会误拦小程序资源等正常下载。
        if (p.contains("/apkupdate/") || p.contains("wallet_")) return true;
        if (p.endsWith(".apk") || p.contains(".apk.")) return true;
        return false;
    }

    private static String invokString(Object o, String method) {
        try {
            java.lang.reflect.Method m = o.getClass().getMethod(method);
            Object v = m.invoke(o);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }


    /** 与原方法返回类型兼容的空 Future（addDownload 返回 Future；void 方法给 null） */
    private static Object emptyFuture(io.github.daqinshihuang.sesame.util.compat.XC_MethodHook.MethodHookParam param) {
        try {
            if (param != null && param.method instanceof java.lang.reflect.Method) {
                Class<?> rt = ((java.lang.reflect.Method) param.method).getReturnType();
                if (rt != null && java.util.concurrent.Future.class.isAssignableFrom(rt)) {
                    return java.util.concurrent.CompletableFuture.completedFuture(null);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 只更新 URL 缓存的第一行（保留 setUpdateRes 写的 newest/status 行，不互相覆盖） */
    private static void upsertUrlCache(String url) {
        try {
            if (url == null || url.isEmpty()) {
                return;
            }
            java.io.File f = new java.io.File(FileUtil.MAIN_DIRECTORY_FILE, URL_FILE);
            String prev = readUrlCache();
            if (url.equals(prev)) {
                return;
            }
            // 保留已有第 2-4 行（newestVersion/upgradeVersion/resultStatus），只换第一行 URL
            String rest = "";
            try {
                String cur = f.exists() ? FileUtil.readFromFile(f) : "";
                if (cur != null) {
                    String[] lines = cur.split("\n", -1);
                    if (lines.length > 1) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 1; i < lines.length; i++) {
                            sb.append(lines[i]).append(i == lines.length - 1 ? "" : "\n");
                        }
                        rest = "\n" + sb;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (!FileUtil.write2File(url + (rest.isEmpty() ? "\n\n\n" : rest), f)) {
                Log.err(TAG, "upsertUrlCache 写盘失败: " + f.getAbsolutePath());
            }
        } catch (Throwable t) {
            Log.err(TAG, "upsertUrlCache err:", t);
        }
    }

    /** 把下载入口整个替换为空：只记录 URL，绝不再调用原方法（否则会真的开始下 180MB） */
    private static void hookDownloadEntry(Class<?> implCls, String method) {
        try {
            java.util.Set<XC_MethodHook.Unhook> unhooks = io.github.daqinshihuang.sesame.util.compat.XposedBridge.hookAllMethods(implCls, method,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            boolean isTarget = false;
                            String url = "";
                            try {
                                Object u = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                url = u == null ? "" : String.valueOf(u);
                                // 只处理「支付宝本体更新包」：静默下载是通用服务（H5 资源也用它），
                                // 一律 setResult(null) 会把支付宝别的正常下载也拦掉。
                                if (!isApkUpdateTarget(url, "")) {
                                    return;
                                }
                                isTarget = true;
                                // 开关关闭时「完全不干预」：不写缓存、不短路
                                if (io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getFakeVersionEnabled() != Boolean.TRUE) {
                                    isTarget = false;
                                    return;
                                }
                                if (!url.isEmpty()) {
                                    upsertUrlCache(url);
                                    Log.i(TAG, "拦下更新包下载(" + method + ")：只记地址(len=" + url.length() + ")，不下载");
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "拦截 " + method + " 记录地址失败:", t);
                            }
                            if (isTarget) {
                                // 原方法返回 Future：返回 null 可能让调用方 NPE，给个已完成的空 Future 更安全
                                param.setResult(emptyFuture(param));
                            }
                        }
                    });
            Log.i(TAG, "已拦截下载入口 " + implCls.getSimpleName() + "." + method + "（" + (unhooks == null ? 0 : unhooks.size()) + " 个重载）");
        } catch (Throwable t) {
            Log.i(TAG, "hook " + method + " 失败: " + t);
        }
    }

    /** 反射取对象里的字符串字段（有 getter 用 getter，否则直接读字段） */
    private static String readString(Object obj, String name) {
        try {
            Method m = obj.getClass().getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
            Object v = m.invoke(obj);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable ignored) {
        }
        try {
            Field f = obj.getClass().getField(name);
            Object v = f.get(obj);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 写共享目录 upgrade_download_url.txt：第一行 url，第二行 newestVersion，第三行 resultStatus */
    private static void writeUrlCache(String url, String newest, String upgradeVer, String status) {
        try {
            String line = (url == null ? "" : url) + "\n"
                    + (newest == null ? "" : newest) + "\n"
                    + (upgradeVer == null ? "" : upgradeVer) + "\n"
                    + (status == null ? "" : status);
            java.io.File f = new java.io.File(FileUtil.MAIN_DIRECTORY_FILE, URL_FILE);
            if (f.exists()) {
                String cur = FileUtil.readFromFile(f);
                if (cur != null && cur.trim().equals(line.trim())) {
                    return; // 内容完全一样就不重复写盘
                }
            }
            if (!FileUtil.write2File(line, f)) {
                Log.err(TAG, "writeUrlCache 写盘失败: " + f.getAbsolutePath());
            }
        } catch (Throwable t) {
            Log.err(TAG, "writeUrlCache err:", t);
        }
    }

    /** 读共享目录里记录的下载地址（第一行）；没有返回空串 */
    public static String readUrlCache() {
        try {
            java.io.File f = new java.io.File(FileUtil.MAIN_DIRECTORY_FILE, URL_FILE);
            if (!f.exists() || f.length() <= 0) {
                return "";
            }
            String s = FileUtil.readFromFile(f);
            if (s == null) {
                return "";
            }
            int nl = s.indexOf('\n');
            return (nl < 0 ? s : s.substring(0, nl)).trim();
        } catch (Throwable t) {
            return "";
        }
    }
}
