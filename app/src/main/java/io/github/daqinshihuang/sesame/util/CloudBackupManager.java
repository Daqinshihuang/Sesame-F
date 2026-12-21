package io.github.daqinshihuang.sesame.util;

import android.content.Context;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import io.github.daqinshihuang.sesame.data.AppConfig;
import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.ModelField;
import io.github.daqinshihuang.sesame.data.ViewAppInfo;
import io.github.daqinshihuang.sesame.entity.UserEntity;

/**
 * 云备份：把任务配置、黑名单列表、WebDAV 设置、能量统计与每日统计快照打成一个 zip，上传到用户自己的 WebDAV。
 * <p>备份由模块 App 进程执行（它有 INTERNET 权限），宿主进程只在任务跑完后发一条触发广播，
 * 所以上传失败不会影响任务本身。
 */
public final class CloudBackupManager {

    private static final String TAG = "CloudBackup";

    /** 宿主 → App：任务执行完成，请补一次自动备份 */
    public static final String ACTION_REQUEST = "io.github.daqinshihuang.sesame.cloudbackup.request";
    /** App 自身的每日定时闹钟 */
    public static final String ACTION_DAILY = "io.github.daqinshihuang.sesame.cloudbackup.daily";
    /** 宿主触发时必须带上共享令牌，App 侧用它挡掉第三方伪造的广播 */
    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_REASON = "reason";

    /** 文件名前缀；自动备份每天覆盖同一个文件，手动备份另存为带时分秒的文件 */
    private static final String FILE_PREFIX = "sesame-backup-";
    private static final String FILE_SUFFIX = ".zip";
    private static final Pattern FILE_PATTERN =
            Pattern.compile("^sesame-backup-(\\d{4}-\\d{2}-\\d{2})(?:_(\\d{6}))?(?:-(.+))?\\.zip$");
    private static final String MANIFEST_NAME = "manifest.json";
    /** 自动备份的最小间隔：避免同一天多轮任务反复上传同一份数据 */
    private static final long AUTO_MIN_INTERVAL_MS = 30 * 60_000L;
    /** 单个文件超过该大小就不进包（配置都是小 JSON，异常大文件多半是别的东西） */
    private static final long MAX_SINGLE_FILE = 4 * 1024 * 1024L;
    /** 还原时 zip 解压后的总大小上限与条目数上限，防止异常压缩包撑爆内存 */
    private static final long MAX_UNZIP_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 5000;
    /** 账号目录名白名单，与 FileUtil 保持一致 */
    private static final Pattern USER_ID_PATTERN = Pattern.compile("[0-9A-Za-z_-]+");

    public static final String CAT_GLOBAL = "globalConfig";
    public static final String CAT_ACCOUNT = "accountConfig";
    public static final String CAT_BLACKLIST = "blacklist";
    public static final String CAT_WEBDAV = "webdavSettings";
    public static final String CAT_STATISTICS = "statistics";
    public static final String CAT_TREND = "trend";

    private static final Object LOCK = new Object();
    private static volatile long lastAttemptAt = 0L;
    private static volatile boolean running = false;
    private static volatile boolean modelsReady = false;

    private CloudBackupManager() {
    }

    /** 一次备份的结果；skipped 表示被开关/间隔挡掉，不代表失败 */
    public static final class Result {
        public final boolean success;
        public final boolean skipped;
        public final String message;

        Result(boolean success, boolean skipped, String message) {
            this.success = success;
            this.skipped = skipped;
            this.message = message;
        }
    }

    /** 本机账号信息（备份内容勾选与还原展示用） */
    public static final class AccountInfo {
        public final String uid;
        public final String label;

        public AccountInfo(String uid, String label) {
            this.uid = uid;
            this.label = label;
        }
    }

    /** 远端备份文件摘要（还原列表用） */
    public static final class RemoteBackup {
        public final String name;
        public final String deviceName;
        public final long size;
        public final long lastModified;
        public final boolean manual;

        RemoteBackup(String name, String deviceName, long size, long lastModified, boolean manual) {
            this.name = name;
            this.deviceName = deviceName;
            this.size = size;
            this.lastModified = lastModified;
            this.manual = manual;
        }
    }

    /** 备份包内容预览（还原前展示可选分类与账号） */
    public static final class BackupPreview {
        public String name = "";
        public String deviceName = "";
        public long createdAt = 0L;
        public boolean manual = false;
        public boolean legacy = false;
        public Set<String> categories = new LinkedHashSet<>();
        public Map<String, String> accounts = new LinkedHashMap<>();
        public Set<String> accountConfigUids = new LinkedHashSet<>();
        public Set<String> blacklistUids = new LinkedHashSet<>();
        public Set<String> statisticsUids = new LinkedHashSet<>();
        public boolean hasDefaultAccountConfig = false;
        public boolean hasDefaultBlacklist = false;
    }

    /** 还原选项：按分类勾选，账号类分类可逐账号选择 */
    public static final class RestoreOptions {
        public boolean globalConfig;
        public boolean accountConfig;
        public boolean blacklist;
        public boolean webdavSettings;
        public boolean statistics;
        public boolean trend;
        public Set<String> accountConfigUids = new LinkedHashSet<>();
        public Set<String> blacklistUids = new LinkedHashSet<>();
        public Set<String> statisticsUids = new LinkedHashSet<>();
        /** 备份账号 uid -> 本机目标账号 uid；未指定时还原到原账号 */
        public Map<String, String> accountTargetMap = new HashMap<>();
        /** 是否同时还原默认模板里的黑名单列表（预览发现存在时由界面置 true） */
        public boolean hasDefaultBlacklistSelection;

        /** 备份里的账号还原到本机哪个账号；空则沿用备份账号 uid */
        public String targetUidFor(String sourceUid) {
            if (sourceUid == null) {
                return null;
            }
            String target = accountTargetMap == null ? null : accountTargetMap.get(sourceUid);
            if (target == null || target.trim().isEmpty()) {
                return sourceUid;
            }
            return target.trim();
        }
    }

    /** 手动备份：不受「自动备份最小间隔」限制，文件名带时分秒，不会覆盖已有备份 */
    public static Result backupNow(Context context) {
        return run(context, true, "手动");
    }

    /** 自动备份（定时 / 任务结束触发）：同一天覆盖同一个文件，且有最小间隔 */
    public static Result backupAuto(Context context, String reason) {
        return run(context, false, reason);
    }

    private static Result run(Context context, boolean manual, String reason) {
        if (context == null) {
            return new Result(false, false, "上下文为空");
        }
        synchronized (LOCK) {
            if (running) {
                return new Result(false, true, "已有备份任务正在进行");
            }
            running = true;
        }
        File zip = null;
        try {
            AppConfig.load();
            AppConfig config = AppConfig.INSTANCE;
            String url = trim(config.getCloudBackupUrl());
            if (!manual) {
                if (!Boolean.TRUE.equals(config.getCloudBackupEnabled())) {
                    return new Result(true, true, "云备份未启用");
                }
                if (url.isEmpty()) {
                    return new Result(true, true, "未配置 WebDAV 地址");
                }
                long now = System.currentTimeMillis();
                long last = Math.max(lastAttemptAt, config.getCloudBackupLastAt() == null ? 0L : config.getCloudBackupLastAt());
                if (last > 0 && now - last < AUTO_MIN_INTERVAL_MS) {
                    return new Result(true, true, "距上次备份不足 30 分钟，本次跳过");
                }
                lastAttemptAt = now;
            }
            if (url.isEmpty()) {
                return fail(config, "请先填写 WebDAV 地址");
            }
            if (trim(config.getCloudBackupUsername()).isEmpty()) {
                return fail(config, "请先填写 WebDAV 用户名");
            }

            String remoteDir = trim(config.getCloudBackupRemoteDir());
            zip = buildZip(context, config, manual);
            if (zip == null || zip.length() == 0) {
                return fail(config, "没有可备份的数据，请检查备份内容开关");
            }

            String name = buildFileName(manual, config.getCloudBackupDeviceName());
            WebDavClient client = new WebDavClient(url,
                    config.getCloudBackupUsername(), config.getCloudBackupPassword());
            client.ensureDirectory(remoteDir);
            String remotePath = remoteDir.isEmpty() ? name : remoteDir + "/" + name;
            client.put(remotePath, readAll(zip));
            prune(client, remoteDir, config);

            String message = "备份成功 · " + formatSize(zip.length()) + " · " + reason;
            record(config, true, message);
            Log.i(TAG, message + " -> " + remotePath);
            return new Result(true, false, message);
        } catch (Throwable t) {
            String detail = t.getMessage();
            if (detail == null || detail.isEmpty()) {
                detail = t.getClass().getSimpleName();
            }
            String message = "备份失败：" + detail;
            Log.i(TAG, message);
            Log.printStackTrace(TAG, t);
            try {
                record(AppConfig.INSTANCE, false, message);
            } catch (Throwable ignored) {
                // 连结果都写不进去时只能放弃记录，不能把异常抛给调用方
            }
            return new Result(false, false, message);
        } finally {
            running = false;
            if (zip != null && zip.exists()) {
                // 缓存目录里的临时包用完即删
                zip.delete();
            }
        }
    }

    private static Result fail(AppConfig config, String message) {
        record(config, false, message);
        return new Result(false, false, message);
    }

    private static void record(AppConfig config, boolean success, String message) {
        config.setCloudBackupLastAt(System.currentTimeMillis());
        config.setCloudBackupLastSuccess(success);
        config.setCloudBackupLastMessage(message);
        AppConfig.save();
    }

    private static String buildFileName(boolean manual, String deviceName) {
        Date now = new Date();
        String stamp = manual
                ? new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT).format(now)
                : new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now);
        String device = sanitizeDeviceName(deviceName);
        return FILE_PREFIX + stamp + (device.isEmpty() ? "" : "-" + device) + FILE_SUFFIX;
    }

    /** 设备名用于文件名：去掉路径/系统非法字符，空格换成 -，最长 24 字符；默认空返回空串 */
    public static String sanitizeDeviceName(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return "";
        }
        value = value.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_");
        value = value.replaceAll("\\s+", "-");
        value = value.replaceAll("^[.\\-]+|[.\\-]+$", "");
        if (value.length() > 24) {
            value = value.substring(0, 24);
        }
        return value.replaceAll("^[.\\-]+|[.\\-]+$", "");
    }

    /** 从文件名解析设备名；没有设备名（旧备份或默认空设备名）返回空串 */
    public static String parseDeviceName(String fileName) {
        if (fileName == null) {
            return "";
        }
        Matcher matcher = FILE_PATTERN.matcher(fileName);
        if (!matcher.matches()) {
            return "";
        }
        String device = matcher.group(3);
        return device == null ? "" : device;
    }

    /** 从文件名解析备份时间；解析失败返回 0 */
    private static long parseFileNameTime(String fileName) {
        if (fileName == null) {
            return 0L;
        }
        Matcher matcher = FILE_PATTERN.matcher(fileName);
        if (!matcher.matches()) {
            return 0L;
        }
        String date = matcher.group(1);
        String time = matcher.group(2);
        try {
            SimpleDateFormat format = new SimpleDateFormat(
                    time == null ? "yyyy-MM-dd" : "yyyy-MM-dd_HHmmss", Locale.ROOT);
            Date parsed = format.parse(time == null ? date : date + "_" + time);
            return parsed == null ? 0L : parsed.getTime();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** 列出本机配置目录中的账号（按 uid 排序），用于备份内容勾选与还原展示 */
    public static List<AccountInfo> listLocalAccounts() {
        List<AccountInfo> accounts = new ArrayList<>();
        File[] dirs = FileUtil.CONFIG_DIRECTORY_FILE.listFiles();
        if (dirs == null) {
            return accounts;
        }
        Arrays.sort(dirs, (a, b) -> a.getName().compareTo(b.getName()));
        for (File dir : dirs) {
            if (dir.isDirectory() && USER_ID_PATTERN.matcher(dir.getName()).matches()) {
                accounts.add(new AccountInfo(dir.getName(), resolveAccountLabel(dir.getName())));
            }
        }
        return accounts;
    }

    /** 账号显示名：优先 self.json 的昵称/账号，其次 accountIndex 的「账号N」，最后 uid */
    public static String resolveAccountLabel(String uid) {
        if (uid == null || uid.isEmpty() || "default".equals(uid)) {
            return "默认模板";
        }
        try {
            String body = FileUtil.readFromFile(FileUtil.getSelfIdFile(uid));
            if (body != null && !body.trim().isEmpty()) {
                UserEntity.UserDto dto = JsonUtil.parseObject(body, UserEntity.UserDto.class);
                if (dto != null) {
                    UserEntity entity = dto.toEntity();
                    if (entity != null) {
                        String show = trim(entity.getShowName());
                        if (!show.isEmpty()) {
                            return show;
                        }
                        String account = trim(entity.getAccount());
                        if (!account.isEmpty()) {
                            return account;
                        }
                    }
                }
            }
            String commonName = resolveCommonAccountLabel(uid);
            if (commonName != null && !commonName.isEmpty()) {
                return commonName;
            }
        } catch (Throwable ignored) {
            // 回退到账号序号
        }
        try {
            File indexFile = FileUtil.getAccountIndexFile();
            if (indexFile != null && indexFile.exists()) {
                JsonNode root = JsonUtil.copyMapper().readTree(FileUtil.readFromFile(indexFile));
                if (root != null && root.has(uid) && root.get(uid).canConvertToInt()) {
                    return "账号" + root.get(uid).asInt();
                }
            }
        } catch (Throwable ignored) {
            // 回退到 uid
        }
        return uid;
    }

    /** 从 config_common.json 的切号账号列表读取昵称/登录名（self.json 不可用时的兜底） */
    private static String resolveCommonAccountLabel(String uid) {
        try {
            File file = new File(FileUtil.MAIN_DIRECTORY_FILE, "config_common.json");
            if (!file.exists()) {
                return null;
            }
            JsonNode root = JsonUtil.copyMapper().readTree(FileUtil.readFromFile(file));
            if (root == null) {
                return null;
            }
            JsonNode accounts = root.get("accountSwitchAccounts");
            if (accounts == null || !accounts.isArray()) {
                return null;
            }
            for (JsonNode item : accounts) {
                if (item == null || !uid.equals(item.path("uid").asText(""))) {
                    continue;
                }
                String name = trim(item.path("name").asText(""));
                if (!name.isEmpty()) {
                    return name;
                }
                String loginId = trim(item.path("loginId").asText(""));
                if (!loginId.isEmpty()) {
                    return loginId;
                }
            }
        } catch (Throwable ignored) {
            // 读取失败继续走后续兜底
        }
        return null;
    }

    private static boolean isPlaceholderAccountLabel(String label, String uid) {
        if (label == null) {
            return true;
        }
        String value = label.trim();
        if (value.isEmpty() || value.equals(uid)) {
            return true;
        }
        return value.matches("账号\\d+");
    }

    /**
     * 打包备份内容。目录结构：
     * <pre>
     * manifest.json                    设备名、时间、账号、包含分类
     * config/                          全局配置（appConfig 已剔除 WebDAV 凭据）
     * config/&lt;uid&gt;/config_v2.json     账号配置（已剔除黑名单列表字段）
     * config/default/config_v2.json    默认模板配置（已剔除黑名单列表字段）
     * blacklist/&lt;uid&gt;.json           各账号黑名单列表字段
     * config/webdav_settings.json      WebDAV 设置（仅勾选时）
     * statistics/&lt;uid&gt;/statistics.json
     * history/&lt;uid&gt;/&lt;日期&gt;.json
     * </pre>
     *
     * @return 临时 zip；没有任何文件可打包时返回 null
     */
    private static File buildZip(Context context, AppConfig config, boolean manual) throws IOException {
        File out = new File(context.getCacheDir(), "cloud-backup.zip");
        if (out.exists() && !out.delete()) {
            Log.debug(TAG + " 旧缓存包删除失败");
        }
        ObjectMapper mapper = JsonUtil.copyMapper();
        int count = 0;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        List<AccountInfo> localAccounts = listLocalAccounts();
        List<File> accounts = listAccountDirs();
        Map<String, String> accountLabels = new LinkedHashMap<>();
        accountLabels.put("default", "默认模板");
        for (AccountInfo info : localAccounts) {
            accountLabels.put(info.uid, info.label);
        }
        boolean useGlobal = config.getCloudBackupGlobalConfig() == null
                ? !Boolean.FALSE.equals(config.getCloudBackupTaskConfig())
                : Boolean.TRUE.equals(config.getCloudBackupGlobalConfig());
        boolean useAccount = config.getCloudBackupAccountConfig() == null
                ? !Boolean.FALSE.equals(config.getCloudBackupTaskConfig())
                : Boolean.TRUE.equals(config.getCloudBackupAccountConfig());
        boolean useBlacklist = config.getCloudBackupBlacklist() == null
                ? !Boolean.FALSE.equals(config.getCloudBackupTaskConfig())
                : Boolean.TRUE.equals(config.getCloudBackupBlacklist());
        boolean useWebdav = Boolean.TRUE.equals(config.getCloudBackupWebdavSettings());
        boolean useStatistics = !Boolean.FALSE.equals(config.getCloudBackupStatistics());
        boolean useTrend = !Boolean.FALSE.equals(config.getCloudBackupTrend());
        Set<String> blacklistCodes = blacklistFieldCodes();
        Set<String> categories = new LinkedHashSet<>();

        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))) {
            if (useGlobal) {
                int added = 0;
                byte[] appConfig = sanitizedAppConfig();
                if (appConfig != null && appConfig.length > 0) {
                    writeEntry(zos, "config/appConfig.json", appConfig);
                    added++;
                }
                added += addFile(zos, new File(FileUtil.MAIN_DIRECTORY_FILE, "global_config_v2.json"),
                        "config/global_config_v2.json");
                added += addFile(zos, new File(FileUtil.MAIN_DIRECTORY_FILE, "config_common.json"),
                        "config/config_common.json");
                added += addFile(zos, new File(FileUtil.MAIN_DIRECTORY_FILE, "accountIndex.json"),
                        "config/accountIndex.json");
                count += added;
                if (added > 0) {
                    categories.add(CAT_GLOBAL);
                }
            }
            if (useAccount) {
                int added = 0;
                File defaultConfig = new File(FileUtil.MAIN_DIRECTORY_FILE, "config_v2.json");
                added += addStrippedConfig(zos, defaultConfig, "config/default/config_v2.json", mapper, blacklistCodes);
                for (File dir : accounts) {
                    String uid = dir.getName();
                    if (!isAccountSelected(config, uid)) {
                        continue;
                    }
                    added += addStrippedConfig(zos, new File(dir, "config_v2.json"),
                            "config/" + uid + "/config_v2.json", mapper, blacklistCodes);
                }
                count += added;
                if (added > 0) {
                    categories.add(CAT_ACCOUNT);
                }
            }
            if (useBlacklist) {
                int added = 0;
                File defaultConfig = new File(FileUtil.MAIN_DIRECTORY_FILE, "config_v2.json");
                added += addBlacklistFile(zos, defaultConfig, "blacklist/default.json", mapper, blacklistCodes);
                for (File dir : accounts) {
                    added += addBlacklistFile(zos, new File(dir, "config_v2.json"),
                            "blacklist/" + dir.getName() + ".json", mapper, blacklistCodes);
                }
                count += added;
                if (added > 0) {
                    categories.add(CAT_BLACKLIST);
                }
            }
            if (useWebdav) {
                byte[] webdav = webdavSettingsBytes(mapper, config);
                if (webdav != null && webdav.length > 0) {
                    writeEntry(zos, "config/webdav_settings.json", webdav);
                    count++;
                    categories.add(CAT_WEBDAV);
                }
            }
            if (useStatistics) {
                int added = 0;
                for (File dir : accounts) {
                    added += addFile(zos, new File(dir, "statistics.json"),
                            "statistics/" + dir.getName() + "/statistics.json");
                }
                count += added;
                if (added > 0) {
                    categories.add(CAT_STATISTICS);
                }
            }
            if (useTrend) {
                int added = 0;
                for (File dir : accounts) {
                    added += addFile(zos, new File(dir, "statistics.json"),
                            "history/" + dir.getName() + "/" + today + ".json");
                }
                count += added;
                if (added > 0) {
                    categories.add(CAT_TREND);
                }
            }
            if (count > 0) {
                ObjectNode manifest = mapper.createObjectNode();
                manifest.put("schema", 2);
                manifest.put("deviceName", trim(config.getCloudBackupDeviceName()));
                manifest.put("createdAt", System.currentTimeMillis());
                manifest.put("createdAtText",
                        new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
                try {
                    manifest.put("appVersion", ViewAppInfo.getAppVersion());
                } catch (Throwable ignored) {
                    manifest.put("appVersion", "");
                }
                manifest.put("manual", manual);
                ArrayNode cats = manifest.putArray("categories");
                for (String category : categories) {
                    cats.add(category);
                }
                ObjectNode accountsNode = manifest.putObject("accounts");
                for (Map.Entry<String, String> entry : accountLabels.entrySet()) {
                    accountsNode.put(entry.getKey(), entry.getValue());
                }
                writeEntry(zos, MANIFEST_NAME, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
            }
        }
        if (count == 0) {
            out.delete();
            return null;
        }
        return out;
    }

    private static boolean isAccountSelected(AppConfig config, String uid) {
        Map<String, Boolean> selection = config.getCloudBackupAccountSelection();
        if (selection == null) {
            return true;
        }
        return !Boolean.FALSE.equals(selection.get(uid));
    }

    private static int addStrippedConfig(ZipOutputStream zos, File file, String entryName,
                                         ObjectMapper mapper, Set<String> blacklistCodes) {
        if (file == null || !file.isFile() || !file.exists()) {
            return 0;
        }
        long length = file.length();
        if (length <= 0 || length > MAX_SINGLE_FILE) {
            return 0;
        }
        try {
            String json = FileUtil.readFromFile(file);
            if (json == null || json.trim().isEmpty()) {
                return 0;
            }
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject()) {
                writeEntry(zos, entryName, json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return 1;
            }
            ObjectNode stripped = stripBlacklist(root, blacklistCodes, mapper);
            byte[] data = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(stripped);
            writeEntry(zos, entryName, data);
            return 1;
        } catch (Throwable t) {
            Log.debug(TAG + " 处理账号配置失败 " + file.getName() + ": " + t);
            return 0;
        }
    }

    private static int addBlacklistFile(ZipOutputStream zos, File file, String entryName,
                                        ObjectMapper mapper, Set<String> blacklistCodes) {
        if (file == null || !file.isFile() || !file.exists()) {
            return 0;
        }
        long length = file.length();
        if (length <= 0 || length > MAX_SINGLE_FILE) {
            return 0;
        }
        try {
            String json = FileUtil.readFromFile(file);
            if (json == null || json.trim().isEmpty()) {
                return 0;
            }
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject()) {
                return 0;
            }
            ObjectNode blacklist = extractBlacklist(root, blacklistCodes, mapper);
            if (!hasBlacklistFields(blacklist)) {
                return 0;
            }
            byte[] data = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(blacklist);
            writeEntry(zos, entryName, data);
            return 1;
        } catch (Throwable t) {
            Log.debug(TAG + " 提取黑名单失败 " + file.getName() + ": " + t);
            return 0;
        }
    }

    /** 任务黑名单列表字段：名称含「黑名单」的选择字段 + dontCollectList（不收取能量列表） */
    private static Set<String> blacklistFieldCodes() {
        Set<String> codes = new HashSet<>();
        try {
            ensureModelsInitialized();
            for (Model model : Model.getModelList()) {
                if (model == null) {
                    continue;
                }
                for (ModelField<?> field : model.getFields().values()) {
                    if (field == null) {
                        continue;
                    }
                    String name = field.getName();
                    String code = field.getCode();
                    if ((name != null && name.contains("黑名单")) || "dontCollectList".equals(code)) {
                        codes.add(code);
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + " blacklistFieldCodes", t);
        }
        if (codes.isEmpty()) {
            // 模型未能初始化时的兜底：按常见命名识别，至少保证 dontCollectList 不丢
            codes.add("dontCollectList");
            try {
                for (Model model : Model.getModelList()) {
                    if (model == null) {
                        continue;
                    }
                    for (ModelField<?> field : model.getFields().values()) {
                        String code = field == null ? null : field.getCode();
                        if (code != null && (code.contains("BlackList") || code.endsWith("TaskList"))) {
                            codes.add(code);
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 只能保留 dontCollectList
            }
        }
        return codes;
    }

    private static synchronized void ensureModelsInitialized() {
        if (modelsReady) {
            return;
        }
        boolean hasAny = false;
        try {
            for (Model model : Model.getModelList()) {
                if (model != null) {
                    hasAny = true;
                    break;
                }
            }
            if (!hasAny) {
                Model.initAllModel();
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + " 初始化模型失败", t);
        }
        modelsReady = true;
    }

    /** 从配置 JSON 中抽取黑名单列表字段，返回 { modelFieldsMap: { model: { field: {...} } } } */
    private static ObjectNode extractBlacklist(JsonNode root, Set<String> codes, ObjectMapper mapper) {
        ObjectNode result = mapper.createObjectNode();
        ObjectNode outMap = result.putObject("modelFieldsMap");
        if (root == null || !(root.get("modelFieldsMap") instanceof ObjectNode) || codes == null || codes.isEmpty()) {
            return result;
        }
        ObjectNode map = (ObjectNode) root.get("modelFieldsMap");
        Iterator<Map.Entry<String, JsonNode>> models = map.fields();
        while (models.hasNext()) {
            Map.Entry<String, JsonNode> modelEntry = models.next();
            if (!(modelEntry.getValue() instanceof ObjectNode)) {
                continue;
            }
            ObjectNode outModel = null;
            Iterator<Map.Entry<String, JsonNode>> fields = modelEntry.getValue().fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> fieldEntry = fields.next();
                if (!codes.contains(fieldEntry.getKey())) {
                    continue;
                }
                if (outModel == null) {
                    outModel = outMap.putObject(modelEntry.getKey());
                }
                outModel.set(fieldEntry.getKey(), fieldEntry.getValue().deepCopy());
            }
        }
        return result;
    }

    /** 返回剔除黑名单列表字段后的配置副本 */
    private static ObjectNode stripBlacklist(JsonNode root, Set<String> codes, ObjectMapper mapper) {
        ObjectNode copy = root != null && root.isObject()
                ? ((ObjectNode) root).deepCopy()
                : mapper.createObjectNode();
        if (codes == null || codes.isEmpty() || !(copy.get("modelFieldsMap") instanceof ObjectNode)) {
            return copy;
        }
        ObjectNode map = (ObjectNode) copy.get("modelFieldsMap");
        Iterator<Map.Entry<String, JsonNode>> models = map.fields();
        while (models.hasNext()) {
            Map.Entry<String, JsonNode> modelEntry = models.next();
            if (modelEntry.getValue() instanceof ObjectNode) {
                ((ObjectNode) modelEntry.getValue()).remove(codes);
            }
        }
        return copy;
    }

    private static boolean hasBlacklistFields(ObjectNode blacklist) {
        if (blacklist == null) {
            return false;
        }
        JsonNode map = blacklist.get("modelFieldsMap");
        return map instanceof ObjectNode && map.size() > 0;
    }

    /** 把黑名单字段合并进目标配置（只替换黑名单字段，不动其它配置） */
    private static void mergeBlacklist(ObjectNode target, JsonNode blacklist) {
        if (target == null || blacklist == null) {
            return;
        }
        JsonNode srcMap = blacklist.get("modelFieldsMap");
        if (!(srcMap instanceof ObjectNode)) {
            return;
        }
        ObjectNode dstMap = target.get("modelFieldsMap") instanceof ObjectNode
                ? (ObjectNode) target.get("modelFieldsMap")
                : target.putObject("modelFieldsMap");
        Iterator<Map.Entry<String, JsonNode>> models = srcMap.fields();
        while (models.hasNext()) {
            Map.Entry<String, JsonNode> modelEntry = models.next();
            if (!(modelEntry.getValue() instanceof ObjectNode)) {
                continue;
            }
            ObjectNode dstModel = dstMap.get(modelEntry.getKey()) instanceof ObjectNode
                    ? (ObjectNode) dstMap.get(modelEntry.getKey())
                    : dstMap.putObject(modelEntry.getKey());
            Iterator<Map.Entry<String, JsonNode>> fields = modelEntry.getValue().fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> fieldEntry = fields.next();
                dstModel.set(fieldEntry.getKey(), fieldEntry.getValue().deepCopy());
            }
        }
    }

    /** appConfig 里带着 WebDAV 账号密码，打进包等于把凭据又传了一份，这里整组剔除 */
    private static byte[] sanitizedAppConfig() {
        try {
            File file = new File(FileUtil.MAIN_DIRECTORY_FILE, "appConfig.json");
            if (!file.exists()) {
                return null;
            }
            JsonNode root = JsonUtil.copyMapper().readTree(FileUtil.readFromFile(file));
            if (root instanceof ObjectNode) {
                ObjectNode object = (ObjectNode) root;
                Iterator<String> names = object.fieldNames();
                List<String> remove = new ArrayList<>();
                while (names.hasNext()) {
                    String name = names.next();
                    if (name.startsWith("cloudBackup")) {
                        remove.add(name);
                    }
                }
                object.remove(remove);
            }
            return JsonUtil.copyMapper().writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
        } catch (Throwable t) {
            Log.debug(TAG + " appConfig 脱敏失败，跳过该文件: " + t);
            return null;
        }
    }

    /** WebDAV 设置备份内容：所有 cloudBackup* 字段，排除最近备份结果 */
    private static byte[] webdavSettingsBytes(ObjectMapper mapper, AppConfig config) {
        try {
            JsonNode root = mapper.readTree(AppConfig.toSaveStr());
            if (!(root instanceof ObjectNode)) {
                return null;
            }
            ObjectNode out = mapper.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String key = entry.getKey();
                if (!key.startsWith("cloudBackup")) {
                    continue;
                }
                if ("cloudBackupLastAt".equals(key) || "cloudBackupLastSuccess".equals(key)
                        || "cloudBackupLastMessage".equals(key) || "cloudBackupTaskConfig".equals(key)) {
                    continue;
                }
                out.set(key, entry.getValue().deepCopy());
            }
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(out);
        } catch (Throwable t) {
            Log.debug(TAG + " 生成 WebDAV 设置失败: " + t);
            return null;
        }
    }

    private static List<File> listAccountDirs() {
        List<File> accounts = new ArrayList<>();
        File[] dirs = FileUtil.CONFIG_DIRECTORY_FILE.listFiles();
        if (dirs == null) {
            return accounts;
        }
        Arrays.sort(dirs, (a, b) -> a.getName().compareTo(b.getName()));
        for (File dir : dirs) {
            if (dir.isDirectory() && USER_ID_PATTERN.matcher(dir.getName()).matches()) {
                accounts.add(dir);
            }
        }
        return accounts;
    }

    private static int addFile(ZipOutputStream zos, File file, String entryName) {
        if (file == null || !file.isFile() || !file.exists()) {
            return 0;
        }
        long length = file.length();
        if (length <= 0 || length > MAX_SINGLE_FILE) {
            return 0;
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            zos.putNextEntry(new ZipEntry(entryName));
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                zos.write(buffer, 0, read);
            }
            zos.closeEntry();
            return 1;
        } catch (Throwable t) {
            Log.debug(TAG + " 打包失败 " + file.getName() + ": " + t);
            return 0;
        }
    }

    private static void writeEntry(ZipOutputStream zos, String entryName, byte[] data) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(data);
        zos.closeEntry();
    }

    /**
     * 远端清理：只清理当前设备分组（设备名为空也是一个独立分组），失败不影响本次备份结果。
     * 保留数量为 0 或未设置时不清理。
     */
    private static void prune(WebDavClient client, String remoteDir, AppConfig config) {
        try {
            int keep = config.getCloudBackupKeepCount() == null ? 0 : config.getCloudBackupKeepCount();
            if (keep <= 0) {
                return;
            }
            String currentDevice = sanitizeDeviceName(config.getCloudBackupDeviceName());
            List<String> names = client.listFiles(remoteDir);
            List<String> group = new ArrayList<>();
            for (String name : names) {
                if (name == null || !name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX)) {
                    continue;
                }
                if (!FILE_PATTERN.matcher(name).matches()) {
                    continue;
                }
                if (!parseDeviceName(name).equals(currentDevice)) {
                    continue;
                }
                group.add(name);
            }
            List<String> newest = WebDavClient.newestFirst(group);
            for (int i = keep; i < newest.size(); i++) {
                String path = remoteDir.isEmpty() ? newest.get(i) : remoteDir + "/" + newest.get(i);
                try {
                    client.delete(path);
                } catch (Throwable t) {
                    Log.debug(TAG + " 清理旧备份失败 " + newest.get(i) + ": " + t);
                }
            }
        } catch (Throwable t) {
            Log.debug(TAG + " 清理旧备份失败: " + t);
        }
    }

    // ===== 云端还原 =====

    /** 列出远端目录下的备份文件，按文件名倒序（最新在前） */
    public static List<RemoteBackup> listRemoteBackups(Context context) throws IOException {
        if (context == null) {
            throw new IOException("上下文为空");
        }
        AppConfig.load();
        AppConfig config = AppConfig.INSTANCE;
        String url = trim(config.getCloudBackupUrl());
        if (url.isEmpty()) {
            throw new IOException("请先填写 WebDAV 地址");
        }
        if (trim(config.getCloudBackupUsername()).isEmpty()) {
            throw new IOException("请先填写 WebDAV 用户名");
        }
        String remoteDir = trim(config.getCloudBackupRemoteDir());
        WebDavClient client = new WebDavClient(url, config.getCloudBackupUsername(), config.getCloudBackupPassword());
        Map<String, WebDavClient.Entry> entryMap = new LinkedHashMap<>();
        for (WebDavClient.Entry entry : client.listEntries(remoteDir)) {
            if (entry.name.startsWith(FILE_PREFIX) && entry.name.endsWith(FILE_SUFFIX)
                    && FILE_PATTERN.matcher(entry.name).matches()) {
                entryMap.put(entry.name, entry);
            }
        }
        List<String> sortedNames = WebDavClient.newestFirst(new ArrayList<>(entryMap.keySet()));
        List<RemoteBackup> result = new ArrayList<>();
        for (String name : sortedNames) {
            WebDavClient.Entry entry = entryMap.get(name);
            Matcher matcher = FILE_PATTERN.matcher(name);
            boolean manual = matcher.matches() && matcher.group(2) != null;
            long modified = entry != null && entry.lastModified > 0 ? entry.lastModified : parseFileNameTime(name);
            long size = entry == null ? 0L : entry.size;
            result.add(new RemoteBackup(name, parseDeviceName(name), size, modified, manual));
        }
        return result;
    }

    /** 删除远端某个备份文件（长按确认删除用）；不要求总开关开启 */
    public static Result deleteRemoteBackup(Context context, String remoteName) {
        if (context == null) {
            return new Result(false, false, "上下文为空");
        }
        if (remoteName == null || remoteName.trim().isEmpty()) {
            return new Result(false, false, "未选择备份文件");
        }
        try {
            AppConfig.load();
            AppConfig config = AppConfig.INSTANCE;
            String url = trim(config.getCloudBackupUrl());
            if (url.isEmpty()) {
                return new Result(false, false, "请先填写 WebDAV 地址");
            }
            if (trim(config.getCloudBackupUsername()).isEmpty()) {
                return new Result(false, false, "请先填写 WebDAV 用户名");
            }
            String remoteDir = trim(config.getCloudBackupRemoteDir());
            WebDavClient client = new WebDavClient(url,
                    config.getCloudBackupUsername(), config.getCloudBackupPassword());
            String remotePath = remoteDir.isEmpty() ? remoteName : remoteDir + "/" + remoteName;
            client.delete(remotePath);
            Log.i(TAG, "已删除云端备份: " + remotePath);
            return new Result(true, false, "已删除云端备份");
        } catch (Throwable t) {
            String detail = t.getMessage();
            if (detail == null || detail.isEmpty()) {
                detail = t.getClass().getSimpleName();
            }
            Log.i(TAG, "删除云端备份失败：" + detail);
            Log.printStackTrace(TAG, t);
            return new Result(false, false, "删除失败：" + detail);
        }
    }

    /** 下载并解析备份包，返回可选分类与账号信息（供还原页展示勾选项） */
    public static BackupPreview inspectRemoteBackup(Context context, String remoteName) throws IOException {
        if (context == null || remoteName == null || remoteName.trim().isEmpty()) {
            throw new IOException("未选择备份文件");
        }
        AppConfig.load();
        AppConfig config = AppConfig.INSTANCE;
        String url = trim(config.getCloudBackupUrl());
        if (url.isEmpty()) {
            throw new IOException("请先填写 WebDAV 地址");
        }
        if (trim(config.getCloudBackupUsername()).isEmpty()) {
            throw new IOException("请先填写 WebDAV 用户名");
        }
        String remoteDir = trim(config.getCloudBackupRemoteDir());
        WebDavClient client = new WebDavClient(url, config.getCloudBackupUsername(), config.getCloudBackupPassword());
        String remotePath = remoteDir.isEmpty() ? remoteName : remoteDir + "/" + remoteName;
        byte[] data = client.get(remotePath);
        File temp = new File(context.getCacheDir(), "cloud-restore-inspect.zip");
        try {
            FileUtil.write2FileBytes(data, temp);
            try (ZipFile zip = new ZipFile(temp)) {
                validateZip(zip);
                return buildPreview(zip, remoteName);
            }
        } finally {
            if (temp.exists()) {
                temp.delete();
            }
        }
    }

    private static BackupPreview buildPreview(ZipFile zip, String remoteName) {
        BackupPreview preview = new BackupPreview();
        preview.name = remoteName;
        preview.deviceName = parseDeviceName(remoteName);
        preview.createdAt = parseFileNameTime(remoteName);
        Matcher matcher = FILE_PATTERN.matcher(remoteName);
        preview.manual = matcher.matches() && matcher.group(2) != null;
        ObjectMapper mapper = JsonUtil.copyMapper();
        Set<String> blacklistCodes = null;
        boolean legacy = true;
        ZipEntry manifestEntry = zip.getEntry(MANIFEST_NAME);
        if (manifestEntry != null) {
            try {
                byte[] bytes = readZipEntry(zip, manifestEntry, MAX_SINGLE_FILE);
                JsonNode manifest = mapper.readTree(bytes);
                if (manifest != null && manifest.isObject()) {
                    legacy = false;
                    preview.legacy = false;
                    String device = manifest.path("deviceName").asText("");
                    if (!device.isEmpty()) {
                        preview.deviceName = device;
                    }
                    if (manifest.has("createdAt") && manifest.get("createdAt").canConvertToLong()) {
                        preview.createdAt = manifest.get("createdAt").asLong();
                    }
                    preview.manual = manifest.path("manual").asBoolean(preview.manual);
                    JsonNode accountsNode = manifest.get("accounts");
                    if (accountsNode instanceof ObjectNode) {
                        Iterator<Map.Entry<String, JsonNode>> it = accountsNode.fields();
                        while (it.hasNext()) {
                            Map.Entry<String, JsonNode> entry = it.next();
                            preview.accounts.put(entry.getKey(), entry.getValue().asText(entry.getKey()));
                        }
                    }
                    if (manifest.has("categories") && manifest.get("categories").isArray()) {
                        for (JsonNode node : manifest.get("categories")) {
                            preview.categories.add(node.asText());
                        }
                    }
                }
            } catch (Throwable t) {
                Log.debug(TAG + " 解析 manifest 失败，按旧备份处理: " + t);
            }
        }
        if (legacy) {
            preview.legacy = true;
        }
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (name == null || entry.isDirectory()) {
                continue;
            }
            if ("config/appConfig.json".equals(name) || "config/global_config_v2.json".equals(name)
                    || "config/config_common.json".equals(name) || "config/accountIndex.json".equals(name)) {
                preview.categories.add(CAT_GLOBAL);
            } else if ("config/webdav_settings.json".equals(name)) {
                preview.categories.add(CAT_WEBDAV);
            } else if (name.startsWith("config/") && name.endsWith("/config_v2.json")) {
                String uid = name.substring("config/".length(), name.length() - "/config_v2.json".length());
                if ("default".equals(uid)) {
                    preview.hasDefaultAccountConfig = true;
                } else if (isSafeUid(uid)) {
                    preview.accountConfigUids.add(uid);
                }
                preview.categories.add(CAT_ACCOUNT);
            } else if (name.startsWith("blacklist/") && name.endsWith(".json")) {
                String uid = name.substring("blacklist/".length(), name.length() - ".json".length());
                if ("default".equals(uid)) {
                    preview.hasDefaultBlacklist = true;
                } else if (isSafeUid(uid)) {
                    preview.blacklistUids.add(uid);
                }
                preview.categories.add(CAT_BLACKLIST);
            } else if (name.startsWith("statistics/") && name.endsWith("/statistics.json")) {
                String uid = name.substring("statistics/".length(), name.length() - "/statistics.json".length());
                if (isSafeUid(uid)) {
                    preview.statisticsUids.add(uid);
                }
                preview.categories.add(CAT_STATISTICS);
            } else if (name.startsWith("history/") && name.endsWith(".json")) {
                preview.categories.add(CAT_TREND);
            }
        }
        // 旧版备份没有独立 blacklist 文件：从 config_v2 中检测黑名单列表字段
        if (legacy && preview.accountConfigUids.isEmpty()) {
            // 旧备份可能只有账号配置，上面已收集
        }
        if (legacy) {
            try {
                blacklistCodes = blacklistFieldCodes();
            } catch (Throwable ignored) {
                blacklistCodes = null;
            }
            if (blacklistCodes != null && !blacklistCodes.isEmpty()) {
                for (String uid : new ArrayList<>(preview.accountConfigUids)) {
                    try {
                        byte[] bytes = readZipEntry(zip, zip.getEntry("config/" + uid + "/config_v2.json"), MAX_SINGLE_FILE);
                        if (bytes == null) {
                            continue;
                        }
                        JsonNode root = mapper.readTree(bytes);
                        if (root != null && hasBlacklistFields(extractBlacklist(root, blacklistCodes, mapper))) {
                            preview.blacklistUids.add(uid);
                            preview.categories.add(CAT_BLACKLIST);
                        }
                    } catch (Throwable ignored) {
                        // 单个文件解析失败不影响预览
                    }
                }
                if (preview.hasDefaultAccountConfig) {
                    try {
                        byte[] bytes = readZipEntry(zip, zip.getEntry("config/default/config_v2.json"), MAX_SINGLE_FILE);
                        if (bytes != null) {
                            JsonNode root = mapper.readTree(bytes);
                            if (root != null && hasBlacklistFields(extractBlacklist(root, blacklistCodes, mapper))) {
                                preview.hasDefaultBlacklist = true;
                                preview.categories.add(CAT_BLACKLIST);
                            }
                        }
                    } catch (Throwable ignored) {
                        // 忽略
                    }
                }
            }
        }
        Set<String> allPreviewUids = new LinkedHashSet<>();
        allPreviewUids.addAll(preview.accountConfigUids);
        allPreviewUids.addAll(preview.blacklistUids);
        allPreviewUids.addAll(preview.statisticsUids);
        for (String uid : allPreviewUids) {
            String localLabel = resolveAccountLabel(uid);
            String existing = preview.accounts.get(uid);
            if (!isPlaceholderAccountLabel(localLabel, uid)) {
                preview.accounts.put(uid, localLabel);
            } else if (existing == null || existing.trim().isEmpty()) {
                preview.accounts.put(uid, localLabel == null || localLabel.isEmpty() ? uid : localLabel);
            }
        }
        return preview;
    }

    /**
     * 从云端下载并按勾选分类还原。
     * <p>还原前会先尝试做一份本机全量安全备份；恢复账号配置时若未勾选黑名单列表会保留本机黑名单字段。
     */
    public static Result restoreRemote(Context context, String remoteName, RestoreOptions options) {
        if (context == null) {
            return new Result(false, false, "上下文为空");
        }
        if (remoteName == null || remoteName.trim().isEmpty()) {
            return new Result(false, false, "未选择备份文件");
        }
        if (options == null) {
            return new Result(false, false, "未选择还原内容");
        }
        synchronized (LOCK) {
            if (running) {
                return new Result(false, true, "已有备份/还原任务正在进行");
            }
            running = true;
        }
        File temp = null;
        try {
            AppConfig.load();
            AppConfig config = AppConfig.INSTANCE;
            String url = trim(config.getCloudBackupUrl());
            if (url.isEmpty()) {
                return new Result(false, false, "请先填写 WebDAV 地址");
            }
            if (trim(config.getCloudBackupUsername()).isEmpty()) {
                return new Result(false, false, "请先填写 WebDAV 用户名");
            }
            String remoteDir = trim(config.getCloudBackupRemoteDir());
            WebDavClient client = new WebDavClient(url, config.getCloudBackupUsername(), config.getCloudBackupPassword());
            String remotePath = remoteDir.isEmpty() ? remoteName : remoteDir + "/" + remoteName;
            byte[] data = client.get(remotePath);
            temp = new File(context.getCacheDir(), "cloud-restore.zip");
            FileUtil.write2FileBytes(data, temp);

            // 还原前先尽量做一份本机安全备份
            try {
                io.github.daqinshihuang.sesame.ui.FullBackup.INSTANCE.backup(context);
            } catch (Throwable t) {
                Log.debug(TAG + " 还原前本机安全备份失败（继续还原）: " + t);
            }

            ObjectMapper mapper = JsonUtil.copyMapper();
            Set<String> blacklistCodes = blacklistFieldCodes();
            List<String> done = new ArrayList<>();
            try (ZipFile zip = new ZipFile(temp)) {
                validateZip(zip);

                if (options.globalConfig) {
                    boolean any = false;
                    any |= restoreAppConfigMerge(zip, mapper);
                    any |= restoreFileEntry(zip, "config/global_config_v2.json",
                            new File(FileUtil.MAIN_DIRECTORY_FILE, "global_config_v2.json"));
                    any |= restoreFileEntry(zip, "config/config_common.json",
                            new File(FileUtil.MAIN_DIRECTORY_FILE, "config_common.json"));
                    any |= restoreFileEntry(zip, "config/accountIndex.json",
                            FileUtil.getAccountIndexFile());
                    if (any) {
                        done.add("全局配置");
                    }
                }

                if (options.accountConfig) {
                    int accountCount = 0;
                    if (zip.getEntry("config/default/config_v2.json") != null) {
                        if (restoreAccountConfig(zip, null, null, "config/default/config_v2.json",
                                options, mapper, blacklistCodes)) {
                            accountCount++;
                        }
                    }
                    for (String uid : options.accountConfigUids) {
                        String entryName = "config/" + uid + "/config_v2.json";
                        if (zip.getEntry(entryName) == null) {
                            continue;
                        }
                        String targetUid = options.targetUidFor(uid);
                        if (restoreAccountConfig(zip, uid, targetUid, entryName, options, mapper, blacklistCodes)) {
                            accountCount++;
                        }
                    }
                    if (accountCount > 0) {
                        done.add("账号配置(" + accountCount + ")");
                    }
                }

                if (options.blacklist) {
                    int blacklistCount = 0;
                    if (options.hasDefaultBlacklistSelection
                            && restoreBlacklistOnly(zip, null, null, mapper, blacklistCodes)) {
                        blacklistCount++;
                    }
                    for (String uid : options.blacklistUids) {
                        String targetUid = options.targetUidFor(uid);
                        if (restoreBlacklistOnly(zip, uid, targetUid, mapper, blacklistCodes)) {
                            blacklistCount++;
                        }
                    }
                    if (blacklistCount > 0) {
                        done.add("黑名单列表(" + blacklistCount + ")");
                    }
                }

                if (options.webdavSettings) {
                    if (restoreWebdavSettings(context, zip, mapper)) {
                        done.add("WebDAV 设置");
                    }
                }

                if (options.statistics) {
                    int statsCount = 0;
                    for (String uid : options.statisticsUids) {
                        String entryName = "statistics/" + uid + "/statistics.json";
                        if (zip.getEntry(entryName) == null) {
                            continue;
                        }
                        String targetUid = options.targetUidFor(uid);
                        File target = new File(FileUtil.CONFIG_DIRECTORY_FILE, targetUid + "/statistics.json");
                        if (restoreFileEntry(zip, entryName, target)) {
                            statsCount++;
                        }
                    }
                    if (statsCount > 0) {
                        done.add("能量统计(" + statsCount + ")");
                    }
                }

                if (options.trend) {
                    int trendCount = 0;
                    Enumeration<? extends ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String name = entry.getName();
                        if (entry.isDirectory() || name == null
                                || !name.startsWith("history/") || !name.endsWith(".json")) {
                            continue;
                        }
                        String rest = name.substring("history/".length());
                        int slash = rest.indexOf('/');
                        String sourceUid = slash > 0 ? rest.substring(0, slash) : "";
                        String fileName = slash > 0 ? rest.substring(slash + 1) : rest;
                        String targetUid = options.targetUidFor(sourceUid);
                        if (targetUid == null || targetUid.isEmpty() || fileName.contains("..")) {
                            continue;
                        }
                        File target = new File(FileUtil.MAIN_DIRECTORY_FILE,
                                "history/" + targetUid + "/" + fileName);
                        if (restoreFileEntry(zip, name, target)) {
                            trendCount++;
                        }
                    }
                    if (trendCount > 0) {
                        done.add("趋势历史(" + trendCount + ")");
                    }
                }
            }
            AppConfig.load();
            if (done.isEmpty()) {
                return new Result(false, false, "所选内容在备份包中不存在或还原失败");
            }
            String message = "还原完成：" + String.join("、", done);
            Log.i(TAG, message + " <- " + remoteName);
            return new Result(true, false, message);
        } catch (Throwable t) {
            String detail = t.getMessage();
            if (detail == null || detail.isEmpty()) {
                detail = t.getClass().getSimpleName();
            }
            String message = "还原失败：" + detail;
            Log.i(TAG, message);
            Log.printStackTrace(TAG, t);
            return new Result(false, false, message);
        } finally {
            running = false;
            if (temp != null && temp.exists()) {
                temp.delete();
            }
        }
    }

    /** 还原 appConfig.json：只合并备份中的非 cloudBackup 字段，本机 WebDAV 设置默认保留 */
    private static boolean restoreAppConfigMerge(ZipFile zip, ObjectMapper mapper) throws IOException {
        ZipEntry entry = zip.getEntry("config/appConfig.json");
        if (entry == null) {
            return false;
        }
        byte[] bytes = readZipEntry(zip, entry, MAX_SINGLE_FILE);
        if (bytes == null) {
            return false;
        }
        JsonNode backupNode = mapper.readTree(bytes);
        if (!(backupNode instanceof ObjectNode)) {
            return false;
        }
        ObjectNode backup = (ObjectNode) backupNode;
        Iterator<String> names = backup.fieldNames();
        List<String> remove = new ArrayList<>();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("cloudBackup")) {
                remove.add(name);
            }
        }
        backup.remove(remove);
        File file = new File(FileUtil.MAIN_DIRECTORY_FILE, "appConfig.json");
        String localText = file.exists() ? FileUtil.readFromFile(file) : AppConfig.toSaveStr();
        ObjectNode local;
        try {
            JsonNode localNode = localText == null || localText.trim().isEmpty()
                    ? mapper.createObjectNode() : mapper.readTree(localText);
            local = localNode instanceof ObjectNode ? (ObjectNode) localNode : mapper.createObjectNode();
        } catch (Throwable t) {
            local = mapper.createObjectNode();
        }
        Iterator<Map.Entry<String, JsonNode>> fields = backup.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            local.set(field.getKey(), field.getValue().deepCopy());
        }
        return FileUtil.write2File(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(local), file);
    }

    private static boolean restoreAccountConfig(ZipFile zip, String backupUid, String targetUid,
                                                String entryName, RestoreOptions options,
                                                ObjectMapper mapper, Set<String> blacklistCodes) throws IOException {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return false;
        }
        byte[] bytes = readZipEntry(zip, entry, MAX_SINGLE_FILE);
        if (bytes == null) {
            return false;
        }
        JsonNode backupNode = mapper.readTree(bytes);
        if (!(backupNode instanceof ObjectNode)) {
            return false;
        }
        ObjectNode backupRoot = (ObjectNode) backupNode;
        ObjectNode backupBlacklist = extractBlacklist(backupRoot, blacklistCodes, mapper);
        ObjectNode base = stripBlacklist(backupRoot, blacklistCodes, mapper);
        String writeUid = targetUid == null ? backupUid : targetUid;
        File target = writeUid == null
                ? new File(FileUtil.MAIN_DIRECTORY_FILE, "config_v2.json")
                : new File(FileUtil.CONFIG_DIRECTORY_FILE, writeUid + "/config_v2.json");
        ensureParent(target);
        boolean applyBlacklist = options.blacklist
                && (backupUid == null ? options.hasDefaultBlacklistSelection
                : options.blacklistUids.contains(backupUid));
        if (!applyBlacklist) {
            // 保留本机目标账号的黑名单列表字段
            if (target.exists()) {
                try {
                    JsonNode localNode = mapper.readTree(FileUtil.readFromFile(target));
                    if (localNode != null && localNode.isObject()) {
                        ObjectNode localBlacklist = extractBlacklist(localNode, blacklistCodes, mapper);
                        mergeBlacklist(base, localBlacklist);
                    }
                } catch (Throwable ignored) {
                    // 本机配置损坏时不强行合并
                }
            }
        } else {
            ObjectNode bl = readBlacklistForRestore(zip, backupUid, backupBlacklist, mapper);
            if (hasBlacklistFields(bl)) {
                mergeBlacklist(base, bl);
            } else if (target.exists()) {
                // 备份里没有该账号的黑名单数据时保留本机黑名单，避免误清空
                try {
                    JsonNode localNode = mapper.readTree(FileUtil.readFromFile(target));
                    if (localNode != null && localNode.isObject()) {
                        mergeBlacklist(base, extractBlacklist(localNode, blacklistCodes, mapper));
                    }
                } catch (Throwable ignored) {
                    // 本机配置损坏时不强行合并
                }
            }
        }
        if (writeUid == null) {
            FileUtil.backupConfigV2BeforeWrite(null);
        } else {
            FileUtil.backupConfigV2BeforeWrite(writeUid);
        }
        return FileUtil.write2File(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(base), target);
    }

    private static ObjectNode readBlacklistForRestore(ZipFile zip, String uid,
                                                      ObjectNode fallback, ObjectMapper mapper) {
        String entryName = uid == null ? "blacklist/default.json" : "blacklist/" + uid + ".json";
        try {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry != null) {
                byte[] bytes = readZipEntry(zip, entry, MAX_SINGLE_FILE);
                if (bytes != null) {
                    JsonNode node = mapper.readTree(bytes);
                    if (node instanceof ObjectNode) {
                        return (ObjectNode) node;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 回退到从 config_v2 中抽取的旧版黑名单
        }
        return fallback;
    }

    private static boolean restoreBlacklistOnly(ZipFile zip, String backupUid, String targetUid,
                                                ObjectMapper mapper, Set<String> blacklistCodes) throws IOException {
        ObjectNode blacklist = null;
        String entryName = backupUid == null ? "blacklist/default.json" : "blacklist/" + backupUid + ".json";
        ZipEntry blEntry = zip.getEntry(entryName);
        if (blEntry != null) {
            byte[] bytes = readZipEntry(zip, blEntry, MAX_SINGLE_FILE);
            if (bytes != null) {
                JsonNode node = mapper.readTree(bytes);
                if (node instanceof ObjectNode) {
                    blacklist = (ObjectNode) node;
                }
            }
        }
        if (blacklist == null) {
            String cfgEntryName = backupUid == null
                    ? "config/default/config_v2.json" : "config/" + backupUid + "/config_v2.json";
            ZipEntry cfgEntry = zip.getEntry(cfgEntryName);
            if (cfgEntry != null) {
                byte[] bytes = readZipEntry(zip, cfgEntry, MAX_SINGLE_FILE);
                if (bytes != null) {
                    JsonNode node = mapper.readTree(bytes);
                    if (node != null && node.isObject()) {
                        blacklist = extractBlacklist(node, blacklistCodes, mapper);
                    }
                }
            }
        }
        if (!hasBlacklistFields(blacklist)) {
            return false;
        }
        String writeUid = targetUid == null ? backupUid : targetUid;
        File target = writeUid == null
                ? new File(FileUtil.MAIN_DIRECTORY_FILE, "config_v2.json")
                : new File(FileUtil.CONFIG_DIRECTORY_FILE, writeUid + "/config_v2.json");
        ensureParent(target);
        ObjectNode local;
        if (target.exists()) {
            try {
                JsonNode node = mapper.readTree(FileUtil.readFromFile(target));
                local = node instanceof ObjectNode ? (ObjectNode) node : mapper.createObjectNode();
            } catch (Throwable t) {
                local = mapper.createObjectNode();
            }
        } else {
            local = mapper.createObjectNode();
        }
        mergeBlacklist(local, blacklist);
        if (writeUid == null) {
            FileUtil.backupConfigV2BeforeWrite(null);
        } else {
            FileUtil.backupConfigV2BeforeWrite(writeUid);
        }
        return FileUtil.write2File(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(local), target);
    }

    private static boolean restoreWebdavSettings(Context context, ZipFile zip, ObjectMapper mapper) throws IOException {
        ZipEntry entry = zip.getEntry("config/webdav_settings.json");
        if (entry == null) {
            return false;
        }
        byte[] bytes = readZipEntry(zip, entry, MAX_SINGLE_FILE);
        if (bytes == null) {
            return false;
        }
        JsonNode node = mapper.readTree(bytes);
        if (!(node instanceof ObjectNode)) {
            return false;
        }
        ObjectNode settings = (ObjectNode) node;
        Iterator<String> names = settings.fieldNames();
        List<String> remove = new ArrayList<>();
        while (names.hasNext()) {
            String name = names.next();
            if (!name.startsWith("cloudBackup") || "cloudBackupLastAt".equals(name)
                    || "cloudBackupLastSuccess".equals(name) || "cloudBackupLastMessage".equals(name)) {
                remove.add(name);
            }
        }
        settings.remove(remove);
        mapper.readerForUpdating(AppConfig.INSTANCE).readValue(settings.toString());
        AppConfig.save();
        CloudBackupScheduler.reschedule(context);
        return true;
    }

    private static boolean restoreFileEntry(ZipFile zip, String entryName, File target) throws IOException {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return false;
        }
        byte[] bytes = readZipEntry(zip, entry, MAX_SINGLE_FILE);
        if (bytes == null) {
            return false;
        }
        ensureParent(target);
        return FileUtil.write2FileBytes(bytes, target);
    }

    private static void ensureParent(File file) {
        File parent = file == null ? null : file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
    }

    private static void validateZip(ZipFile zip) throws IOException {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        int count = 0;
        long total = 0L;
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (name == null || name.isEmpty()) {
                continue;
            }
            if (name.startsWith("/") || name.startsWith("\\") || name.contains("..") || name.contains("\\")) {
                throw new IOException("备份包包含非法路径");
            }
            if (entry.isDirectory()) {
                continue;
            }
            count++;
            if (count > MAX_ZIP_ENTRIES) {
                throw new IOException("备份包文件数量过多");
            }
            long size = entry.getSize();
            if (size > 0) {
                total += size;
                if (total > MAX_UNZIP_BYTES) {
                    throw new IOException("备份包解压后过大");
                }
            }
        }
    }

    private static byte[] readZipEntry(ZipFile zip, ZipEntry entry, long maxBytes) throws IOException {
        if (entry == null || entry.isDirectory()) {
            return null;
        }
        long declared = entry.getSize();
        if (declared > maxBytes) {
            throw new IOException("备份内文件过大：" + entry.getName());
        }
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0L;
            int read;
            while ((read = in.read(buffer)) > 0) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("备份内文件过大：" + entry.getName());
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static boolean isSafeUid(String uid) {
        return uid != null && !uid.isEmpty() && USER_ID_PATTERN.matcher(uid).matches();
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] data = new byte[(int) file.length()];
            int offset = 0;
            while (offset < data.length) {
                int read = in.read(data, offset, data.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return data;
        }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
