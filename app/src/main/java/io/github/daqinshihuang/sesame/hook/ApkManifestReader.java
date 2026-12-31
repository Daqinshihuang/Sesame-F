package io.github.daqinshihuang.sesame.hook;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.Inflater;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 只下载 APK 的一小部分（EOCD + 中央目录 + AndroidManifest.xml），读出里面的 versionCode。
 *
 * <p>为什么需要它：支付宝「检查更新」RPC（{@code alipay.client.updateVersion}）的响应体
 * {@code ClientUpgradeRes} 里**没有 versionCode 字段**（只有 newestVersion / downloadURL 等）。
 * 但新版 APK 的 {@code AndroidManifest.xml} 里有 versionCode，而下载链接（mdn.alipayobjects.com）
 * 支持 Range 请求 → 用 Range 取几百 KB 就能拿到版本码，不必下整个 180MB 包。
 */
public final class ApkManifestReader {

    private static final String TAG = "ApkManifestReader";

    /** 每账号每业务日的真实联网读取次数上限（缓存命中不计数） */
    private static final int DAILY_NET_LIMIT = 8;
    /** 预算分类与落盘文件：与其它模块预算分开，避免互相挤占 */
    private static final String BUDGET_CATEGORY = "apk_manifest";
    private static final String BUDGET_FILE = "apk_manifest_budget.json";
    /** 联网节拍：同一账号 10 秒内不重复发 Range 请求 */
    private static final long MIN_NET_INTERVAL_MS = 10_000L;

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;
    private static volatile long lastNetAt;

    private ApkManifestReader() {
    }

    /**
     * @return versionCode（失败返回 0）
     */
    public static long readVersionCode(String url) {
        if (url == null || url.isEmpty()) {
            return 0L;
        }
        // 同一 URL 成功读过就缓存：第二次点「获取最新版本号」立刻返回（不用再走 4 次 HTTPS Range）
        long cached = readCache(url);
        if (cached > 0L) {
            Log.i(TAG, "readVersionCode: 命中缓存 -> " + cached);
            return cached;
        }
        if (!acquireNetSlot()) {
            return 0L;
        }
        // 网络挤的时候可能被掐断（SocketException），重试 2 次、间隔 1 秒
        for (int attempt = 1; attempt <= 3; attempt++) {
            long vc = readVersionCodeOnce(url);
            if (vc > 0L) {
                writeCache(url, vc);
                return vc;
            }
            if (attempt < 3) {
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException ignored) {
                }
                Log.i(TAG, "readVersionCode 第 " + attempt + " 次失败，重试…");
            }
        }
        return 0L;
    }

    /**
     * 联网闸门：读 manifest 是本模块少见的「裸 HTTP」出口，不能绕过 RPC 那套节制——
     * 宿主离线不发、同一账号 10 秒内不重复发、每业务日最多 {@link #DAILY_NET_LIMIT} 次；
     * 预算口径复用 {@link MemberActionBudget}，「火力全开」的无限预算档仍按既有含义放行。
     */
    private static boolean acquireNetSlot() {
        try {
            if (ApplicationHook.isOffline()) {
                Log.i(TAG, "宿主离线，跳过版本号读取");
                return false;
            }
            long now = System.currentTimeMillis();
            if (now - lastNetAt < MIN_NET_INTERVAL_MS) {
                Log.i(TAG, "版本号读取节拍未到（10 秒内已读过），跳过");
                return false;
            }
            if (!currentBudget().tryConsume(BUDGET_CATEGORY, now)) {
                String flag = MemberClock.dayScoped("apkmanifest::budget", now);
                if (!Status.hasFlagToday(flag)) {
                    Status.flagToday(flag);
                    Log.record("版本号读取⏭️今日联网次数已达上限[" + DAILY_NET_LIMIT + "]，跳过");
                }
                return false;
            }
            lastNetAt = now;
            return true;
        } catch (Throwable t) {
            // 闸门自身异常同样不放行，避免退化成无限请求
            Log.err(TAG, "acquireNetSlot err:", t);
            return false;
        }
    }

    /** 当前账号的联网预算（按 uid 分目录落盘，切号自动重建） */
    private static MemberActionBudget currentBudget() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (ApkManifestReader.class) {
            if (budget == null || !key.equals(budgetUid)) {
                budgetUid = key;
                final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);
                final File file = dir == null ? null : new File(dir, BUDGET_FILE);
                java.util.Map<String, Integer> limits = new java.util.HashMap<>();
                limits.put(BUDGET_CATEGORY, DAILY_NET_LIMIT);
                budget = new MemberActionBudget(new MemberActionBudget.Store() {
                    @Override
                    public String read() {
                        return file == null ? "" : FileUtil.readFromFile(file);
                    }

                    @Override
                    public void write(String content) {
                        if (file != null) {
                            if (!FileUtil.write2File(content, file)) {
                                io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + file.getAbsolutePath());
                            }
                        }
                    }
                }, key, limits, System.currentTimeMillis());
            }
            return budget;
        }
    }

    private static long readVersionCodeOnce(String url) {
        if (url == null || url.isEmpty()) {
            return 0L;
        }
        try {
            long size = contentLength(url);
            if (size <= 0) {
                Log.i(TAG, "readVersionCode: 取不到文件长度，放弃");
                return 0L;
            }
            int tailLen = (int) Math.min(66000L, size);
            byte[] tail = range(url, size - tailLen, size - 1);
            int eocd = findSig(tail, 0x06054b50);
            if (eocd < 0) {
                Log.i(TAG, "readVersionCode: 找不到 ZIP 目录结尾");
                return 0L;
            }
            long cdSize = u32(tail, eocd + 12);
            long cdOff = u32(tail, eocd + 16);
            byte[] cd = range(url, cdOff, cdOff + cdSize - 1);
            int p = 0;
            while (p + 46 <= cd.length && u32(cd, p) == 0x02014b50L) {
                int nameLen = u16(cd, p + 28);
                int extraLen = u16(cd, p + 30);
                int commentLen = u16(cd, p + 32);
                int method = u16(cd, p + 10);
                long compSize = u32(cd, p + 20);
                long lho = u32(cd, p + 42);
                String name = new String(cd, p + 46, nameLen, StandardCharsets.UTF_8);
                if ("AndroidManifest.xml".equals(name)) {
                    byte[] lh = range(url, lho, lho + 29);
                    int ln = u16(lh, 26);
                    int le = u16(lh, 28);
                    long dataStart = lho + 30 + ln + le;
                    byte[] raw = range(url, dataStart, dataStart + compSize - 1);
                    byte[] data = method == 8 ? inflate(raw) : raw;
                    return parseAxmlVersionCode(data);
                }
                p += 46 + nameLen + extraLen + commentLen;
            }
            Log.i(TAG, "readVersionCode: 中央目录里没有 AndroidManifest.xml");
        } catch (Throwable t) {
            Log.err(TAG, "readVersionCode err:", t);
        }
        return 0L;
    }

    /** 本地文件版本（离线验证用） */
    public static long parseManifestBytes(byte[] buf) {
        return parseAxmlVersionCode(buf);
    }

    private static byte[] inflate(byte[] raw) throws Exception {
        Inflater inf = new Inflater(true);
        inf.setInput(raw);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (!inf.finished()) {
            int n = inf.inflate(buf);
            if (n == 0) {
                break;
            }
            out.write(buf, 0, n);
        }
        inf.end();
        return out.toByteArray();
    }

    private static long contentLength(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("HEAD");
        c.setConnectTimeout(10000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "okhttp/3.12");
        int code = c.getResponseCode();
        if (code / 100 != 2) {
            return -1L;
        }
        String len = c.getHeaderField("Content-Length");
        long parsed = -1L;
        try {
            parsed = len == null ? -1L : Long.parseLong(len.trim());
        } catch (NumberFormatException ignored) {
        }
        if (parsed > 0) {
            return parsed;
        }
        // 有的 CDN 对 HEAD 不给 Content-Length：退化成 Range bytes=0-0 读 Content-Range
        return sizeByRangeProbe(url);
    }

    /** 用 bytes=0-0 探总长度：响应头 Content-Range: bytes 0-0/12345 */
    private static long sizeByRangeProbe(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Range", "bytes=0-0");
        c.setRequestProperty("User-Agent", "okhttp/3.12");
        c.setConnectTimeout(10000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            if (code / 100 != 2) {
                return -1L;
            }
            String cr = c.getHeaderField("Content-Range");
            if (cr != null) {
                int slash = cr.lastIndexOf('/');
                if (slash >= 0) {
                    return Long.parseLong(cr.substring(slash + 1).trim());
                }
            }
            String len = c.getHeaderField("Content-Length");
            return len == null ? -1L : Long.parseLong(len.trim());
        } finally {
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] range(String url, long start, long end) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Range", "bytes=" + start + "-" + end);
        c.setRequestProperty("User-Agent", "okhttp/3.12");
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        int code = c.getResponseCode();
        if (code / 100 != 2) {
            throw new java.io.IOException("HTTP " + code);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
            }
        } finally {
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
        return out.toByteArray();
    }

    private static int findSig(byte[] b, int sig) {
        for (int i = b.length - 4; i >= 0; i--) {
            if (u32(b, i) == sig) {
                return i;
            }
        }
        return -1;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xffL) | ((b[o + 1] & 0xffL) << 8)
                | ((b[o + 2] & 0xffL) << 16) | ((b[o + 3] & 0xffL) << 24);
    }

    private static java.io.File cacheFile() {
        return new java.io.File(io.github.daqinshihuang.sesame.util.FileUtil.MAIN_DIRECTORY_FILE,
                "upgrade_version_code_cache.txt");
    }

    /** 缓存格式：一行 "url|versionCode"（只存最近一条） */
    private static long readCache(String url) {
        try {
            java.io.File f = cacheFile();
            if (!f.exists() || f.length() <= 0) {
                return 0L;
            }
            String txt = io.github.daqinshihuang.sesame.util.FileUtil.readFromFile(f);
            for (String line : txt.split("\n")) {
                int k = line.indexOf('|');
                if (k <= 0) {
                    continue;
                }
                if (line.substring(0, k).equals(url)) {
                    return Long.parseLong(line.substring(k + 1).trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private static void writeCache(String url, long vc) {
        try {
            java.io.File cache = cacheFile();
            if (!io.github.daqinshihuang.sesame.util.FileUtil.write2File(url + "|" + vc, cache)) {
                io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + cache.getAbsolutePath());
            }
        } catch (Throwable ignored) {
        }
    }

    /** 解析二进制 AndroidManifest.xml 的 {@code <manifest android:versionCode>} */
    private static long parseAxmlVersionCode(byte[] buf) {
        int pos = 8;
        String[] strings = null;
        while (pos + 8 <= buf.length) {
            int type = u16(buf, pos);
            long clen = u32(buf, pos + 4);
            if (clen < 8) {
                break;
            }
            if (type == 0x0001) {
                int cnt = (int) u32(buf, pos + 8);
                int flags = (int) u32(buf, pos + 16);
                int soff = pos + 28;
                strings = new String[cnt];
                for (int i = 0; i < cnt; i++) {
                    int off = (int) u32(buf, soff + 4 * i);
                    int p = soff + 4 * cnt + off;
                    if ((flags & 256) != 0) {
                        int l = buf[p] & 0xff;
                        p++;
                        if ((l & 0x80) != 0) {
                            l = ((l & 0x7f) << 8) | (buf[p] & 0xff);
                            p++;
                        }
                        int e = p;
                        while (e < buf.length && buf[e] != 0) {
                            e++;
                        }
                        strings[i] = new String(buf, p, e - p, StandardCharsets.UTF_8);
                    } else {
                        int l = u16(buf, p);
                        p += 2;
                        strings[i] = new String(buf, p, l * 2, StandardCharsets.UTF_16LE);
                    }
                }
            } else if (type == 0x0102) {
                int nameIdx = (int) u32(buf, pos + 20);
                int attrStart = u16(buf, pos + 24);
                int attrSize = u16(buf, pos + 26);
                int attrCount = u16(buf, pos + 28);
                String nm = (strings != null && nameIdx < strings.length) ? strings[nameIdx] : "";
                if ("manifest".equals(nm)) {
                    int base = pos + 16 + attrStart;
                    for (int i = 0; i < attrCount; i++) {
                        int a = base + i * attrSize;
                        if (a + 20 > buf.length) {
                            break;
                        }
                        int anameIdx = (int) u32(buf, a + 4);
                        int typ = buf[a + 15] & 0xff;
                        long data = u32(buf, a + 16);
                        String an = (strings != null && anameIdx < strings.length) ? strings[anameIdx] : "";
                        if ("versionCode".equals(an) && (typ == 0x10 || typ == 0x11)) {
                            return data;
                        }
                    }
                    return 0L;
                }
            }
            pos += clen;
        }
        return 0L;
    }
}
