package io.github.daqinshihuang.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.data.AppConfig;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 支付宝侧能量明细日志：分页拉取能量动态，按天写入 LOG 目录的 energy.yyyy-MM-dd.log。
 *
 * <p>移植自 GR AntForestV2.recordEnergyDynamic。写入文件同时供钉钉侧
 * DdEnergyLogSync/DdEnergySummary 对账读取，因此行格式与 GR 保持一致：
 * 时间 | 能量g | bizType | 说明 | 昵称 | UID。
 *
 * <p>翻页时一旦翻到已写入的记录即停止（接口按时间倒序），写入按"时间+能量+类型+说明"去重。
 */
public final class AntForestEnergyLog {

    private static final String TAG = "AntForestEnergyLog";

    /** 与 FileUtil.clearLog 相同的默认保留天数；实际值读取 F 的全局日志设置。 */
    private static final int DEFAULT_KEEP_DAYS = 3;

    private AntForestEnergyLog() {
    }

    public static void record(String selfId) {
        try {
            int keepDays = getKeepDays();
            long windowStart = getDayStartMillis(-keepDays);
            SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault());
            // 已写入的记录按日期建索引, 一旦翻到已有记录即可停止(接口按时间倒序返回)
            Map<String, Set<String>> existingKeysByDate = loadExistingEnergyKeys(keepDays, dateFormat);
            List<JSONObject> windowRecords = new ArrayList<>();
            boolean reachedExisting = false;
            long nextId = 0;
            for (int page = 0; page < 100; page++) {
                JSONObject jo = new JSONObject(AntForestRpcCall.pagingQueryEnergyRecord(nextId, 15));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                JSONArray records = jo.optJSONArray("records");
                if (records == null) {
                    records = jo.optJSONArray("recordVOList");
                }
                if (records == null) {
                    break;
                }
                boolean hasInWindow = false;
                for (int i = 0; i < records.length(); i++) {
                    JSONObject record = records.optJSONObject(i);
                    if (record == null) {
                        continue;
                    }
                    long bizDate = record.optLong("bizDate");
                    String date = dateFormat.format(new Date(bizDate));
                    Set<String> existingKeys = existingKeysByDate.get(date);
                    if (existingKeys != null && existingKeys.contains(energyRecordKey(record, timeFormat))) {
                        reachedExisting = true;
                        break;
                    }
                    if (bizDate >= windowStart) {
                        windowRecords.add(record);
                        hasInWindow = true;
                    }
                }
                if (reachedExisting) {
                    break;
                }
                long newNextId = jo.optLong("nextId");
                if (!jo.optBoolean("hasMore") || newNextId <= 0 || newNextId == nextId || !hasInWindow) {
                    break;
                }
                nextId = newNextId;
            }
            if (windowRecords.isEmpty()) {
                return;
            }
            Collections.sort(windowRecords, (a, b) -> Long.compare(a.optLong("bizDate"), b.optLong("bizDate")));
            Map<String, List<String>> linesByDate = new LinkedHashMap<>();
            // 这些都是当前账号的能量流水, 统一记录当前账号的昵称和 UID
            String currentUid = StringUtil.isEmpty(selfId) ? UserIdMap.getCurrentUid() : selfId;
            String currentName = UserIdMap.getShowName(currentUid);
            for (JSONObject record : windowRecords) {
                String date = dateFormat.format(new Date(record.optLong("bizDate")));
                linesByDate.computeIfAbsent(date, k -> new ArrayList<>())
                        .add(buildEnergyRecordLine(record, timeFormat, currentName, currentUid));
            }
            synchronized (AntForestEnergyLog.class) {
                for (Map.Entry<String, List<String>> entry : linesByDate.entrySet()) {
                    appendEnergyRecordLines(entry.getKey(), entry.getValue());
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "获取能量动态失败:", t);
        }
    }

    private static String buildEnergyRecordLine(JSONObject record, SimpleDateFormat timeFormat, String currentName, String currentUid) {
        long bizDate = record.optLong("bizDate");
        double energy = record.optDouble("energy", 0);
        String energyText = energy == Math.floor(energy) ? String.valueOf((long) energy) : String.valueOf(energy);
        String detail = getEnergyRecordDetail(record);
        return (timeFormat.format(new Date(bizDate)) + " | " + energyText + "g | " + record.optString("bizType")
                + (StringUtil.isEmpty(detail) ? "" : " | " + detail)
                + " | " + currentName
                + " | " + currentUid).replace("\r", " ").replace("\n", " ");
    }

    private static String getEnergyRecordDetail(JSONObject record) {
        try {
            JSONObject extendInfo = new JSONObject(record.optString("extendInfo", "{}"));
            String detail = extendInfo.optString("taskTitle");
            if (StringUtil.isEmpty(detail)) {
                detail = extendInfo.optString("subBizType");
            }
            if (StringUtil.isEmpty(detail)) {
                detail = extendInfo.optString("channel");
            }
            return detail;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int getKeepDays() {
        try {
            Integer configured = AppConfig.INSTANCE.getLogKeepDays();
            if (configured != null && configured > 0) {
                return configured;
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_KEEP_DAYS;
    }

    /** 读取保留窗口内各日期 energy 文件已有的记录键, 用于翻页时提前停止和去重 */
    private static Map<String, Set<String>> loadExistingEnergyKeys(int keepDays, SimpleDateFormat dateFormat) {
        Map<String, Set<String>> result = new HashMap<>();
        Calendar calendar = Calendar.getInstance();
        for (int i = 0; i <= keepDays; i++) {
            calendar.setTimeInMillis(System.currentTimeMillis());
            calendar.add(Calendar.DAY_OF_YEAR, -i);
            String date = dateFormat.format(calendar.getTime());
            File logFile = getEnergyRecordLogFile(date);
            if (!logFile.exists()) {
                continue;
            }
            Set<String> keys = new HashSet<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(logFile), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        keys.add(energyRecordKey(line));
                    }
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
            result.put(date, keys);
        }
        return result;
    }

    private static String energyRecordKey(JSONObject record, SimpleDateFormat timeFormat) {
        double energy = record.optDouble("energy", 0);
        String energyText = energy == Math.floor(energy) ? String.valueOf((long) energy) : String.valueOf(energy);
        return timeFormat.format(new Date(record.optLong("bizDate"))) + "|" + energyText + "g|"
                + record.optString("bizType") + "|" + getEnergyRecordDetail(record);
    }

    private static long getDayStartMillis(int offsetDays) {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_YEAR, offsetDays);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }

    private static File getEnergyRecordLogFile(String date) {
        return new File(FileUtil.LOG_DIRECTORY_FILE, "energy." + date + ".log");
    }

    private static void appendEnergyRecordLines(String date, List<String> lines) {
        File logFile = getEnergyRecordLogFile(date);
        Set<String> existing = new HashSet<>();
        if (logFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(logFile), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        existing.add(energyRecordKey(line));
                    }
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
        }
        try (FileWriter writer = new FileWriter(logFile, true)) {
            for (String line : lines) {
                if (existing.add(energyRecordKey(line))) {
                    writer.write(line);
                    writer.write("\n");
                }
            }
            writer.flush();
        } catch (Throwable t) {
            Log.err(TAG, "写入能量动态日志失败:", t);
        }
    }

    /** 去重键与行格式解耦: 时间(不含日期) + 能量 + 类型 + 说明，兼容旧行(带日期)与新行 */
    private static String energyRecordKey(String line) {
        String[] parts = line.split(" \\| ");
        if (parts.length < 4) {
            return line;
        }
        String time = parts[0];
        int space = time.indexOf(' ');
        if (space > 0) {
            time = time.substring(space + 1);
        }
        StringBuilder detail = new StringBuilder();
        for (int i = 3; i < parts.length - 2; i++) {
            if (detail.length() > 0) {
                detail.append(" | ");
            }
            detail.append(parts[i]);
        }
        return time + "|" + parts[1] + "|" + parts[2] + "|" + detail;
    }
}
