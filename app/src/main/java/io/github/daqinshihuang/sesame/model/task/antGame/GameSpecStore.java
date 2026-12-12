package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/** 按账号保存抓包学习到的游戏协议模板。 */
public final class GameSpecStore {

    private static final String TAG = "GameSpecStore";

    private static final List<GameSpec> specs = new ArrayList<>();
    private static String loadedUid;

    private GameSpecStore() {
    }

    private static synchronized void ensureLoaded() {
        String uid = UserIdMap.getCurrentUid();
        if (StringUtil.isEmpty(uid)) {
            specs.clear();
            loadedUid = null;
            return;
        }
        if (uid.equals(loadedUid)) {
            return;
        }
        specs.clear();
        loadedUid = uid;
        try {
            String body = FileUtil.readFromFile(FileUtil.getGameSpecsFile(uid));
            if (StringUtil.isEmpty(body)) {
                return;
            }
            JSONArray array = new JSONObject(body).optJSONArray("specs");
            if (array == null) {
                return;
            }
            for (int i = 0; i < array.length(); i++) {
                GameSpec spec = GameSpec.fromJson(array.optJSONObject(i));
                if (spec != null) {
                    specs.add(spec);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "load err:", t);
        }
    }

    public static synchronized void upsert(GameSpec spec) {
        if (spec == null || !spec.replaySafe()) {
            return;
        }
        ensureLoaded();
        String uid = loadedUid;
        if (uid == null) {
            return;
        }
        boolean replaced = false;
        for (int i = 0; i < specs.size(); i++) {
            GameSpec old = specs.get(i);
            if (old.key().equals(spec.key())) {
                if (old.channel.equals(spec.channel) && old.version.equals(spec.version)
                        && old.host.equals(spec.host)) {
                    return;
                }
                specs.set(i, spec);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            specs.add(spec);
        }
        save(uid);
        Log.record("游戏抓包🎮已学习[" + (StringUtil.isEmpty(spec.title) ? spec.appId : spec.title)
                + "]#appId=" + spec.appId + "#gid=" + spec.gid);
    }

    private static void save(String uid) {
        try {
            JSONArray array = new JSONArray();
            for (GameSpec spec : specs) {
                array.put(spec.toJson());
            }
            JSONObject root = new JSONObject();
            root.put("specs", array);
            FileUtil.write2File(root.toString(), FileUtil.getGameSpecsFile(uid));
        } catch (Throwable t) {
            Log.err(TAG, "save err:", t);
        }
    }

    public static synchronized GameSpec matchAppId(String appId) {
        if (StringUtil.isEmpty(appId)) {
            return null;
        }
        ensureLoaded();
        for (GameSpec spec : specs) {
            if (appId.equals(spec.appId) && spec.replaySafe()) {
                return spec;
            }
        }
        return null;
    }
}
