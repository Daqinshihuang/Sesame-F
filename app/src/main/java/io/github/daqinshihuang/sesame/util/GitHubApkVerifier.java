package io.github.daqinshihuang.sesame.util;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.Locale;

import io.github.daqinshihuang.sesame.BuildConfig;

/** 使用当前版本 Release 附带的 SHA-256 文件校验本机 APK。 */
public final class GitHubApkVerifier {

    public enum State {
        MATCH,
        MISMATCH,
        UNKNOWN
    }

    public interface Callback {
        void onResult(State state);
    }

    private static final String TAG = "GitHubApkVerifier";
    private static final String RELEASE_DOWNLOAD_BASE =
            "https://github.com/Daqinshihuang/Sesame-F/releases/download/";

    private GitHubApkVerifier() {
    }

    public static void verifyAsync(Context context, Callback callback) {
        Context appContext = context.getApplicationContext();
        new Thread(() -> {
            State state = verify(appContext);
            if (callback != null) {
                callback.onResult(state);
            }
        }, "verify-github-apk").start();
    }

    /** 同步校验，调用方需放到后台线程。 */
    public static State verify(Context context) {
        try {
            String version = BuildConfig.VERSION_NAME;
            // 本地时间戳等没有对应 Release 资产的版本不做误报；正式版与 beta/pre 测试版均可校验。
            if (version == null || !version.matches(
                    "\\d+(\\.\\d+)*(-(beta|pre)\\.?\\d+)?")) {
                return State.UNKNOWN;
            }
            String tag = "v" + version;
            String fileName = "Sesame-F-Normal-" + tag + "-signed.apk.sha256";
            String content = GitHubUpdateChecker.httpGet(RELEASE_DOWNLOAD_BASE + tag + "/" + fileName);
            String expected = extractSha256(content);
            if (expected == null) {
                return State.UNKNOWN;
            }
            String actual = sha256(new File(context.getPackageCodePath()));
            if (actual == null) {
                return State.UNKNOWN;
            }
            if (!expected.equals(actual)) {
                Log.error(TAG, "APK SHA-256 不一致，expected=" + expected + ", actual=" + actual);
                return State.MISMATCH;
            }
            Log.i("GitHub APK SHA-256 校验通过: " + actual);
            return State.MATCH;
        } catch (Throwable t) {
            Log.error(TAG, "APK 校验失败: " + t.getMessage());
            return State.UNKNOWN;
        }
    }

    /** 同时接受纯哈希和 sha256sum 的“哈希  文件名”两种格式。 */
    private static String extractSha256(String content) {
        if (content == null) {
            return null;
        }
        String trimmed = content.trim();
        int separator = trimmed.indexOf(' ');
        String hash = (separator >= 0 ? trimmed.substring(0, separator) : trimmed)
                .toLowerCase(Locale.US);
        return hash.matches("[0-9a-f]{64}") ? hash : null;
    }

    private static String sha256(File file) {
        try (FileInputStream input = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int length;
            while ((length = input.read(buffer)) != -1) {
                digest.update(buffer, 0, length);
            }
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest.digest()) {
                result.append(String.format(Locale.US, "%02x", value));
            }
            return result.toString();
        } catch (Throwable t) {
            Log.error(TAG, "读取本机 APK 失败: " + t.getMessage());
            return null;
        }
    }
}
