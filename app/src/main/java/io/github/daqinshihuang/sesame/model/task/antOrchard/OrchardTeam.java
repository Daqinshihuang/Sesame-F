package io.github.daqinshihuang.sesame.model.task.antOrchard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 芭芭农场合种组队（普通合种 - 亲情树/家庭树）。
 *
 * <p>在农场任务执行前同步：队长负责创建队伍并向配置的好友发邀请，队友负责解析好友消息里的
 * 官方邀请链接并自动加入。不新开线程，完全复用宿主已有 RPC 与好友聊天能力。
 *
 * <p>“保持上次队伍”按最新快照优先：
 * <ul>
 *   <li>队伍每次存在时都记录最新真实队伍快照（不要求满员）；</li>
 *   <li>队伍在收获后自动解散时，把上一轮最后一次看到的队伍提升为本周期“保持目标”；</li>
 *   <li>快照数据不全（缺类型/队长/成员，或成员不足 2 人）直接回退手动配置；</li>
 *   <li>快照有效但尚未凑齐时，等待期（默认 24 小时，可配置）内快照优先于手动配置；</li>
 *   <li>等待超时后本周期回退手动配置补齐，不会退出/解散当前队伍，也不清空手动配置。</li>
 * </ul>
 */
public final class OrchardTeam {

    private static final String TAG = "OrchardTeam";
    private static final String STATE_FILE = "orchardTeamState.json";

    /** 与配置字段 ChoiceModelField 下标一致：0=队长，1=队友 */
    public static final int ROLE_CAPTAIN = 0;
    public static final int ROLE_TEAMMATE = 1;

    private static final String TEAM_TYPE_FAMILY = "family";
    private static final String TEAM_NAME_FAMILY = "相亲相爱一家人";
    private static final int DEFAULT_WAIT_HOURS = 24;
    private static final long HOUR_MS = 3600_000L;

    private static final long SEND_FAIL_RETRY_MS = 30 * 60_000L;
    private static final long JOIN_RETRY_MS = 10 * 60_000L;
    /** 同一支队伍里每个目标最多成功发几次邀请，可由用户配置；默认 3 次 */
    private static final int DEFAULT_MAX_INVITE_SENDS = 3;
    private static final int MAX_INVITE_SENDS_LIMIT = 10;
    /**
     * 邀请码刷新周期。服务端不给 TTL，且队长自查只会返回 InviteSelfError（无法判断是否过期），
     * 所以队长侧按固定周期换码；真正的有效性由队友加入前调用校验接口判定。
     */
    private static final long INVITE_REFRESH_MS = 24 * HOUR_MS;

    private static final Pattern INVITE_CODE_PATTERN = Pattern.compile("inviteCode=([A-Za-z0-9_-]+)");
    private static final Pattern INVITE_USER_PATTERN = Pattern.compile("[?&]userId=(\\d+)");

    private static final Object LOCK = new Object();

    private OrchardTeam() {
    }

    // ================= 对外入口 =================

    /**
     * 农场任务执行前调用。
     *
     * @param uid            当前账号 uid
     * @param roleValue      配置身份下标（0 队长 / 1 队友）
     * @param friends        手动配置的好友 uid 集合（队长=要邀请的队友，队友=允许发邀请的队长）
     * @param keepLast       是否保持上次合种队伍
     * @param waitHours      保持队伍优先等待小时数（1-72，默认 24）
     * @param maxInvites     同一支队伍每个目标最多邀请次数（1-10，默认 3）
     */
    public static void sync(String uid, Integer roleValue, Set<String> friends,
                            boolean keepLast, int waitHours, int maxInvites) {
        if (StringUtil.isEmpty(uid)) {
            return;
        }
        int effectiveWaitHours = waitHours <= 0 ? DEFAULT_WAIT_HOURS : Math.min(72, Math.max(1, waitHours));
        int effectiveMaxInvites = maxInvites <= 0 ? DEFAULT_MAX_INVITE_SENDS
                : Math.min(MAX_INVITE_SENDS_LIMIT, maxInvites);
        synchronized (LOCK) {
            try {
                JSONObject state = loadState(uid);
                long now = System.currentTimeMillis();
                int manualRole = roleValue != null && roleValue == ROLE_TEAMMATE ? ROLE_TEAMMATE : ROLE_CAPTAIN;
                Set<String> manualFriends = new LinkedHashSet<>();
                if (friends != null) {
                    for (String id : friends) {
                        if (!StringUtil.isEmpty(id) && !id.equals(uid)) {
                            manualFriends.add(id);
                        }
                    }
                }

                String infoRaw = AntOrchardRpcCall.orchardGetTeamInfo();
                JSONObject infoResp = parseJson(infoRaw);
                TeamInfo team = parseTeamInfo(infoResp, uid);

                if (team != null) {
                    state.put("wasInTeam", true);
                    JSONObject snap = buildSnapshot(team, uid, now);
                    state.put("lastTeam", snap);
                    saveState(uid, state);
                    Plan plan = choosePlan(state, uid, manualRole, manualFriends, keepLast, effectiveWaitHours, effectiveMaxInvites, now);
                    handleInTeam(uid, state, team, plan, now);
                    return;
                }
                if (!isNotInTeam(infoResp)) {
                    Log.i(TAG, "队伍查询失败[" + safeResult(infoResp) + "]");
                    return;
                }

                // 不在队伍里：若上一轮在队伍里，则把收获前最后一次真实队伍提升为保持目标
                boolean wasInTeam = state.optBoolean("wasInTeam", false);
                if (wasInTeam) {
                    promoteKeepTarget(state, now);
                    state.put("wasInTeam", false);
                    state.remove("invite");
                    saveState(uid, state);
                } else if (keepLast && state.optJSONObject("keepTarget") == null) {
                    // 进程重启/刚启用时也可能已经处于新一轮无队伍状态
                    promoteKeepTarget(state, now);
                    saveState(uid, state);
                }

                Plan plan = choosePlan(state, uid, manualRole, manualFriends, keepLast, effectiveWaitHours, effectiveMaxInvites, now);
                handleNotInTeam(uid, state, plan, now);
            } catch (Throwable t) {
                Log.err(TAG, "sync err:", t);
            }
        }
    }

    /**
     * 宿主聊天消息钩子解析到官方合种邀请链接后调用，把邀请码记到当前账号收件箱。
     *
     * @param senderUid 消息发送者 uid（取不到时用链接里的 userId）
     * @param text        消息文本，需包含 source=teamShare 与 inviteCode
     * @param messageTime 宿主消息时间戳（毫秒，取不到为 0），仅用于判断收件箱里的新旧，不当作有效期
     */
    public static void recordReceivedInvite(String senderUid, String text, long messageTime) {
        try {
            InviteLink link = parseInviteLink(text);
            if (link == null) {
                return;
            }
            String uid = UserIdMap.getCurrentUid();
            if (StringUtil.isEmpty(uid)) {
                return;
            }
            // 官方邀请链接里带的就是队长 uid，优先用它当收件箱键；
            // 聊天消息里的 sender 字段可能是登录名/昵称而不是 uid，拿它当键会跟配置的好友列表对不上
            String from = !StringUtil.isEmpty(link.userId) ? link.userId : senderUid;
            if (StringUtil.isEmpty(from) || from.equals(uid)) {
                // 自己发出的分享消息也会落本地库，忽略自己的消息
                return;
            }
            long now = System.currentTimeMillis();
            long effectiveTime = messageTime > 0L ? Math.min(messageTime, now) : now;
            synchronized (LOCK) {
                JSONObject state = loadState(uid);
                JSONObject inbox = state.optJSONObject("inbox");
                if (inbox == null) {
                    inbox = new JSONObject();
                }
                JSONObject old = inbox.optJSONObject(from);
                if (old != null && link.code.equals(old.optString("code"))
                        && old.optLong("receivedAt", 0) >= now - 60_000L) {
                    return;
                }
                JSONObject item = new JSONObject();
                item.put("code", link.code);
                item.put("captainUid", link.userId != null ? link.userId : "");
                item.put("scheme", link.scheme);
                item.put("receivedAt", now);
                item.put("messageTime", effectiveTime);
                inbox.put(from, item);
                state.put("inbox", inbox);
                saveState(uid, state);
                String showName = UserIdMap.getShowName(from);
                Log.farm("农场合种👥收到好友邀请[来自" + (StringUtil.isEmpty(showName) ? from : showName) + "]");
            }
        } catch (Throwable t) {
            Log.i(TAG, "recordReceivedInvite err: " + t);
        }
    }

    /** 把宿主聊天里解析到的文本转成邀请码；没有合法链接返回 null */
    public static InviteLink parseInviteLink(String text) {
        if (text == null || text.isEmpty() || !text.contains("source=teamShare") || !text.contains("inviteCode=")) {
            return null;
        }
        Matcher cm = INVITE_CODE_PATTERN.matcher(text);
        if (!cm.find()) {
            return null;
        }
        String code = cm.group(1);
        if (StringUtil.isEmpty(code)) {
            return null;
        }
        String userId = "";
        Matcher um = INVITE_USER_PATTERN.matcher(text);
        if (um.find()) {
            userId = um.group(1);
        }
        String scheme = "";
        int start = text.indexOf("alipays://");
        if (start >= 0) {
            int end = text.indexOf(' ', start);
            scheme = end > start ? text.substring(start, end) : text.substring(start);
        }
        return new InviteLink(code, userId, scheme);
    }

    public static final class InviteLink {
        public final String code;
        public final String userId;
        public final String scheme;

        InviteLink(String code, String userId, String scheme) {
            this.code = code;
            this.userId = userId == null ? "" : userId;
            this.scheme = scheme == null ? "" : scheme;
        }
    }

    /** 生成官方合种邀请链接 */
    public static String buildInviteScheme(String inviteCode, String captainUid) {
        return "alipays://platformapi/startapp?appId=68687599&source=teamShare&inviteCode="
                + (inviteCode == null ? "" : inviteCode) + "&userId=" + (captainUid == null ? "" : captainUid);
    }

    // ================= 队伍状态解析 =================

    private static final class Member {
        String uid;
        String name;
        boolean captain;
    }

    private static final class TeamInfo {
        String teamId;
        String teamName;
        String teamType;
        int memberCount;
        int memberSize;
        boolean selfCaptain;
        String captainUid;
        final List<Member> members = new ArrayList<>();
    }

    private static TeamInfo parseTeamInfo(JSONObject resp, String selfUid) {
        if (resp == null || !resp.optBoolean("success", false)) {
            return null;
        }
        JSONObject data = parseJson(resp.optString("taobaoData", ""));
        if (data == null) {
            return null;
        }
        TeamInfo info = new TeamInfo();
        info.teamId = data.optString("teamId", "");
        info.teamName = data.optString("teamName", "");
        JSONObject features = data.optJSONObject("features");
        info.teamType = features != null ? features.optString("teamType", "") : "";
        if (StringUtil.isEmpty(info.teamType)) {
            info.teamType = data.optString("teamType", "");
        }
        info.memberCount = data.optInt("memberCount", 0);
        info.memberSize = data.optInt("memberSize", 0);
        info.selfCaptain = data.optBoolean("captain", false);
        String captainUid = "";
        JSONArray arr = data.optJSONArray("teammates");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject jo = arr.optJSONObject(i);
                if (jo == null) {
                    continue;
                }
                Member m = new Member();
                m.uid = jo.optString("alipayId", jo.optString("userId", ""));
                m.name = jo.optString("name", jo.optString("nickName", ""));
                m.captain = jo.optBoolean("captain", false);
                if (StringUtil.isEmpty(m.uid)) {
                    continue;
                }
                if (m.captain && StringUtil.isEmpty(captainUid)) {
                    captainUid = m.uid;
                }
                info.members.add(m);
            }
        }
        if (StringUtil.isEmpty(captainUid) && info.selfCaptain) {
            captainUid = selfUid;
        }
        info.captainUid = captainUid;
        if (info.memberCount <= 0) {
            info.memberCount = 5;
        }
        if (info.memberSize <= 0) {
            info.memberSize = info.members.size();
        }
        return info;
    }

    private static JSONObject buildSnapshot(TeamInfo info, String selfUid, long now) {
        JSONObject snap = new JSONObject();
        try {
            snap.put("teamId", info.teamId);
            snap.put("teamName", info.teamName);
            snap.put("teamType", info.teamType);
            snap.put("memberCount", info.memberCount);
            snap.put("memberSize", info.memberSize);
            snap.put("selfCaptain", info.selfCaptain);
            snap.put("captainUid", StringUtil.isEmpty(info.captainUid) ? (info.selfCaptain ? selfUid : "") : info.captainUid);
            JSONArray members = new JSONArray();
            for (Member m : info.members) {
                JSONObject jo = new JSONObject();
                jo.put("uid", m.uid);
                jo.put("name", m.name == null ? "" : m.name);
                jo.put("captain", m.captain);
                members.put(jo);
            }
            snap.put("members", members);
            snap.put("capturedAt", now);
        } catch (Throwable ignored) {
        }
        return snap;
    }

    private static void promoteKeepTarget(JSONObject state, long now) {
        JSONObject last = state.optJSONObject("lastTeam");
        if (last == null) {
            return;
        }
        try {
            JSONObject target = new JSONObject(last.toString());
            target.put("startedAt", now);
            target.put("capturedAt", last.optLong("capturedAt", now));
            state.put("keepTarget", target);
        } catch (Throwable ignored) {
        }
    }

    private static boolean validSnapshot(JSONObject snap, String selfUid) {
        if (snap == null) {
            return false;
        }
        String type = snap.optString("teamType", "");
        String captainUid = snap.optString("captainUid", "");
        if (StringUtil.isEmpty(type) || StringUtil.isEmpty(captainUid)) {
            return false;
        }
        JSONArray members = snap.optJSONArray("members");
        if (members == null || members.length() < 2) {
            return false;
        }
        boolean selfCaptain = snap.optBoolean("selfCaptain", false);
        boolean hasCaptain = false;
        boolean hasSelf = false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m == null) {
                return false;
            }
            String mu = m.optString("uid", "");
            if (StringUtil.isEmpty(mu)) {
                return false;
            }
            if (mu.equals(captainUid)) {
                hasCaptain = true;
            }
            if (mu.equals(selfUid)) {
                hasSelf = true;
                if (selfCaptain != m.optBoolean("captain", false)) {
                    // 快照记录的身份与成员标记不一致，视为不完整
                    return false;
                }
            }
        }
        if (!hasCaptain || !hasSelf) {
            return false;
        }
        return selfCaptain ? captainUid.equals(selfUid) : !captainUid.equals(selfUid);
    }

    // ================= 计划选择（快照优先 / 手动回退） =================

    private static final class Plan {
        boolean fromSnapshot;
        boolean captain;
        int maxInvites = DEFAULT_MAX_INVITE_SENDS;
        String teamType = TEAM_TYPE_FAMILY;
        String teamName = TEAM_NAME_FAMILY;
        /** 队友身份：允许接受哪些队长的邀请 */
        final Set<String> captainUids = new LinkedHashSet<>();
        final List<String> targets = new ArrayList<>();
    }

    private static Plan choosePlan(JSONObject state, String selfUid, int manualRole,
                                   Set<String> manualFriends,
                                   boolean keepLast, int waitHours, int maxInvites, long now) {
        if (keepLast) {
            JSONObject snap = state.optJSONObject("keepTarget");
            if (snap != null) {
                if (!validSnapshot(snap, selfUid)) {
                    logOnce(state, "snapshotInvalid", "农场合种👥上次队伍快照不完整，改用手动配置");
                } else {
                    long startedAt = snap.optLong("startedAt", 0L);
                    if (startedAt <= 0L) {
                        startedAt = now;
                        try {
                            snap.put("startedAt", startedAt);
                        } catch (Throwable ignored) {
                        }
                    }
                    long waitMs = waitHours * HOUR_MS;
                    if (now - startedAt <= waitMs) {
                        Plan p = new Plan();
                        p.fromSnapshot = true;
                        p.captain = snap.optBoolean("selfCaptain", false);
                        p.maxInvites = maxInvites;
                        p.teamType = snap.optString("teamType", TEAM_TYPE_FAMILY);
                        p.teamName = chooseTeamName(p.teamType, snap.optString("teamName", ""));
                        String snapCaptain = snap.optString("captainUid", "");
                        JSONArray members = snap.optJSONArray("members");
                        if (members != null) {
                            for (int i = 0; i < members.length(); i++) {
                                JSONObject m = members.optJSONObject(i);
                                if (m == null) {
                                    continue;
                                }
                                String mu = m.optString("uid", "");
                                boolean mc = m.optBoolean("captain", false);
                                // 目标列表只放需要邀请/等待的对方：队长放所有非自己成员，队友只需等队长
                                if (p.captain) {
                                    if (!StringUtil.isEmpty(mu) && !mu.equals(selfUid)) {
                                        p.targets.add(mu);
                                    }
                                } else if (mc && !StringUtil.isEmpty(mu)) {
                                    snapCaptain = mu;
                                }
                            }
                        }
                        if (!p.captain && !StringUtil.isEmpty(snapCaptain)) {
                            p.captainUids.add(snapCaptain);
                        }
                        return p;
                    }
                    logOnce(state, "snapshotExpired",
                            "农场合种👥保持队伍等待已超时(" + waitHours + "小时)，本周期改用手动配置");
                }
            }
        }

        Plan p = new Plan();
        p.fromSnapshot = false;
        p.captain = manualRole != ROLE_TEAMMATE;
        p.maxInvites = maxInvites;
        p.teamType = TEAM_TYPE_FAMILY;
        p.teamName = TEAM_NAME_FAMILY;
        if (p.captain) {
            p.targets.addAll(manualFriends);
        } else {
            p.captainUids.addAll(manualFriends);
        }
        return p;
    }

    private static String chooseTeamName(String teamType, String snapshotName) {
        if (!StringUtil.isEmpty(snapshotName)) {
            return snapshotName;
        }
        if (TEAM_TYPE_FAMILY.equals(teamType)) {
            return TEAM_NAME_FAMILY;
        }
        if ("friend".equals(teamType)) {
            return "同心协力好朋友";
        }
        if ("love".equals(teamType)) {
            return "甜蜜的我们";
        }
        return TEAM_NAME_FAMILY;
    }

    // ================= 在队伍中 =================

    private static void handleInTeam(String uid, JSONObject state, TeamInfo team,
                                     Plan plan, long now) throws Exception {
        if (!team.selfCaptain) {
            // 已经是队友：不退出、不改队伍；若快照目标是自己当队长但实际已是别人队里的成员，只记录不折腾
            logOnce(state, "inTeamMember_" + (team.teamId == null ? "" : team.teamId),
                    "农场合种👥已在合种队伍中[队友][" + safe(team.teamName, "家庭树") + "]");
            saveState(uid, state);
            return;
        }
        if (!plan.captain) {
            // 实际已是队长，但当前计划是队友（例如快照/手动身份不一致）：不退出，保持当前队伍
            logOnce(state, "inTeamCaptainSkip_" + safe(team.teamId, ""),
                    "农场合种👥当前已是队长，保持现有队伍不重建");
            saveState(uid, state);
            return;
        }
        if (!StringUtil.isEmpty(plan.teamType) && !StringUtil.isEmpty(team.teamType)
                && !plan.teamType.equals(team.teamType)) {
            logOnce(state, "teamTypeMismatch_" + safe(team.teamId, ""),
                    "农场合种👥当前队伍类型[" + team.teamType + "]与目标[" + plan.teamType + "]不同，不主动退出");
            saveState(uid, state);
            return;
        }
        if (team.memberSize >= team.memberCount) {
            logOnce(state, "teamFull_" + safe(team.teamId, ""),
                    "农场合种👥队伍已满员[" + team.memberSize + "/" + team.memberCount + "]");
            saveState(uid, state);
            return;
        }
        inviteTargets(uid, state, team, plan, now);
    }

    // ================= 不在队伍中 =================

    private static void handleNotInTeam(String uid, JSONObject state, Plan plan, long now) throws Exception {
        if (plan.captain) {
            if (plan.targets.isEmpty()) {
                logOnce(state, "captainNoTarget",
                        "农场合种👥队长未配置可邀请队友，跳过创建队伍");
                saveState(uid, state);
                return;
            }
            String raw = AntOrchardRpcCall.orchardCreateTeam(plan.teamName, plan.teamType);
            JSONObject jo = parseJson(raw);
            boolean success = jo != null && jo.optBoolean("success", false);
            String code = jo == null ? "" : jo.optString("resultCode", "");
            if (!success && !"H54".equals(code)) {
                logOnce(state, "createFail_" + safeResult(jo),
                        "农场合种⚠️创建队伍失败[" + safeResult(jo) + "]");
                saveState(uid, state);
                return;
            }
            Log.farm("农场合种👥已创建" + typeLabel(plan.teamType) + "队伍");
            state.remove("invite");
            state.remove("notice");
            // 重新拿队伍信息（teamId/成员），随后继续发邀请
            JSONObject infoResp = parseJson(AntOrchardRpcCall.orchardGetTeamInfo());
            TeamInfo team = parseTeamInfo(infoResp, uid);
            if (team == null) {
                saveState(uid, state);
                Log.i(TAG, "create ok but query team info failed");
                return;
            }
            state.put("wasInTeam", true);
            state.put("lastTeam", buildSnapshot(team, uid, now));
            saveState(uid, state);
            inviteTargets(uid, state, team, plan, now);
            return;
        }

        // 队友：只接受配置好友列表里队长发来的邀请
        if (plan.captainUids.isEmpty()) {
            logOnce(state, "mateNoCaptain", "农场合种👥队友身份未配置可接受邀请的好友，跳过");
            saveState(uid, state);
            return;
        }
        JSONObject inbox = state.optJSONObject("inbox");
        String captainUid = "";
        JSONObject item = null;
        long newest = -1L;
        for (String allowed : plan.captainUids) {
            JSONObject cand = inbox == null ? null : inbox.optJSONObject(allowed);
            if (cand != null && !StringUtil.isEmpty(cand.optString("code", ""))) {
                long at = inviteTime(cand);
                if (at >= newest) {
                    newest = at;
                    captainUid = allowed;
                    item = cand;
                }
            }
        }
        if (item == null) {
            for (String allowed : plan.captainUids) {
                OrchardTeamChat.scanLatestInvite(allowed);
                // scanLatestInvite 里的 recordReceivedInvite 是另起一次 loadState/saveState 写到文件的，
                // 本轮的 state 还是旧快照，必须重新读一遍才看得见刚记下的邀请
                JSONObject refreshed = loadState(uid);
                state = refreshed;
                inbox = state.optJSONObject("inbox");
                JSONObject cand = inbox == null ? null : inbox.optJSONObject(allowed);
                if (cand != null && !StringUtil.isEmpty(cand.optString("code", ""))) {
                    captainUid = allowed;
                    item = cand;
                    break;
                }
            }
        }
        if (item == null || StringUtil.isEmpty(captainUid)) {
            logOnce(state, "waitInvite_" + String.join(",", plan.captainUids),
                    "农场合种👥等待队长邀请[" + friendNames(plan.captainUids) + "]");
            saveState(uid, state);
            return;
        }
        String inviteCode = item.optString("code", "");
        long lastAttempt = item.optLong("lastAttemptAt", 0L);
        if (lastAttempt > 0 && now - lastAttempt < JOIN_RETRY_MS) {
            return;
        }

        // 先校验邀请是否仍然有效，避免过期短码反复加入
        JSONObject check = parseJson(AntOrchardRpcCall.orchardGetTeamInviteInfo(inviteCode));
        if (check == null || !check.optBoolean("success", false)) {
            String desc = safeResult(check);
            String checkCode = check == null ? "" : check.optString("resultCode", "");
            if ("H66".equals(checkCode) || desc.contains("明天才能")) {
                item.put("lastAttemptAt", now + 12 * HOUR_MS - JOIN_RETRY_MS);
                saveState(uid, state);
                logOnce(state, "joinCooldown_" + captainUid,
                        "农场合种👥队友退队冷却中，稍后重试加入[" + UserIdMap.getShowName(captainUid) + "]");
                return;
            }
            Log.farm("农场合种⚠️邀请校验失败[" + UserIdMap.getShowName(captainUid) + "][" + desc + "]");
            removeInbox(state, captainUid);
            saveState(uid, state);
            return;
        }

        JSONObject join = parseJson(AntOrchardRpcCall.orchardJoinTeam(inviteCode));
        boolean joined = join != null && join.optBoolean("success", false);
        String joinCode = join == null ? "" : join.optString("resultCode", "");
        if (!joined && ("H62".equals(joinCode) || "H54".equals(joinCode))) {
            joined = true;
        }
        if (!joined) {
            String desc = safeResult(join);
            item.put("lastAttemptAt", now);
            Log.farm("农场合种⚠️加入队伍失败[" + UserIdMap.getShowName(captainUid) + "][" + desc + "]");
            // 明确失效类错误：清掉旧邀请，等待队长下个 24 小时周期重新生成
            if (isInviteExpired(joinCode, desc)) {
                removeInbox(state, captainUid);
            }
            saveState(uid, state);
            return;
        }
        removeInbox(state, captainUid);
        state.remove("notice");
        state.put("wasInTeam", true);
        JSONObject after = parseJson(AntOrchardRpcCall.orchardGetTeamInfo());
        TeamInfo team = parseTeamInfo(after, uid);
        if (team != null) {
            state.put("lastTeam", buildSnapshot(team, uid, now));
            removeKeepTargetIfJoined(state, team, uid);
        }
        saveState(uid, state);
        Log.farm("农场合种👥已自动加入[" + UserIdMap.getShowName(captainUid) + "]的队伍");
    }

    private static boolean isInviteExpired(String code, String desc) {
        if ("HA3".equals(code) || "HA52".equals(code) || "HA25".equals(code) || "HA26".equals(code)) {
            return true;
        }
        return desc != null && (desc.contains("过期") || desc.contains("失效") || desc.contains("不存在"));
    }

    /** 收件箱条目按消息时间（取不到时按接收时间）比较新旧 */
    private static long inviteTime(JSONObject item) {
        long t = item.optLong("messageTime", 0L);
        return t > 0L ? t : item.optLong("receivedAt", 0L);
    }

    private static String friendNames(Set<String> uids) {
        StringBuilder sb = new StringBuilder();
        for (String u : uids) {
            if (sb.length() > 0) sb.append("、");
            sb.append(UserIdMap.getShowName(u));
        }
        return sb.toString();
    }

    private static void removeKeepTargetIfJoined(JSONObject state, TeamInfo team, String selfUid) throws Exception {
        // 加入的是快照目标队伍后，快照使命完成；释放等待状态，避免下次不相关周期误用
        JSONObject target = state.optJSONObject("keepTarget");
        if (target == null) {
            return;
        }
        if (StringUtil.isEmpty(target.optString("captainUid", ""))
                || target.optString("captainUid", "").equals(team.captainUid)
                || target.optBoolean("selfCaptain", false)) {
            state.remove("keepTarget");
            state.remove("notice");
        }
    }

    private static void removeInbox(JSONObject state, String fromUid) {
        JSONObject inbox = state.optJSONObject("inbox");
        if (inbox == null) {
            return;
        }
        inbox.remove(fromUid);
        if (inbox.length() == 0) {
            state.remove("inbox");
        } else {
            try {
                state.put("inbox", inbox);
            } catch (Throwable ignored) {
            }
        }
    }

    // ================= 邀请码生成与发送 =================

    private static void inviteTargets(String uid, JSONObject state, TeamInfo team, Plan plan, long now) throws Exception {
        if (plan.targets.isEmpty()) {
            saveState(uid, state);
            return;
        }
        Set<String> memberUids = new LinkedHashSet<>();
        for (Member m : team.members) {
            if (!StringUtil.isEmpty(m.uid)) {
                memberUids.add(m.uid);
            }
        }
        int room = Math.max(0, team.memberCount - team.memberSize);
        // 同一支队伍每个目标的累计成功邀请次数（换邀请码不重置，换队伍才另算）
        JSONObject attemptsRoot = state.optJSONObject("inviteAttempts");
        if (attemptsRoot == null) {
            attemptsRoot = new JSONObject();
        }
        JSONObject attempts = attemptsRoot.optJSONObject(safe(team.teamId, ""));
        if (attempts == null) {
            attempts = new JSONObject();
        }
        List<String> missing = new ArrayList<>();
        List<String> capped = new ArrayList<>();
        for (String target : plan.targets) {
            if (StringUtil.isEmpty(target) || target.equals(uid) || memberUids.contains(target)) {
                continue;
            }
            if (attempts.optInt(target, 0) >= plan.maxInvites) {
                capped.add(target);
                continue;
            }
            missing.add(target);
        }
        if (missing.isEmpty() && !capped.isEmpty()) {
            logOnce(state, "inviteCapped_" + safe(team.teamId, ""),
                    "农场合种👥目标已邀请" + plan.maxInvites + "次仍未加入，不再重复发送["
                            + friendNames(new LinkedHashSet<>(capped)) + "]");
            saveState(uid, state);
            return;
        }
        if (missing.isEmpty()) {
            logOnce(state, "targetsAllIn_" + safe(team.teamId, ""),
                    "农场合种👥目标队友已在队伍中");
            saveState(uid, state);
            return;
        }
        if (!capped.isEmpty()) {
            logOnce(state, "inviteCapPartial_" + safe(team.teamId, ""),
                    "农场合种👥部分目标已邀请" + plan.maxInvites + "次仍未加入，本次不再发送["
                            + friendNames(new LinkedHashSet<>(capped)) + "]");
        }
        if (room <= 0) {
            logOnce(state, "teamFull_" + safe(team.teamId, ""),
                    "农场合种👥队伍已满员[" + team.memberSize + "/" + team.memberCount + "]");
            saveState(uid, state);
            return;
        }
        if (missing.size() > room) {
            missing = missing.subList(0, room);
        }

        JSONObject invite = state.optJSONObject("invite");
        boolean needNewCode = invite == null
                || !safe(team.teamId, "").equals(invite.optString("teamId", ""))
                || StringUtil.isEmpty(invite.optString("code", ""))
                || now - invite.optLong("createdAt", 0L) >= INVITE_REFRESH_MS;
        if (needNewCode) {
            JSONObject resp = parseJson(AntOrchardRpcCall.orchardStartInvite());
            String inviteCode = "";
            if (resp != null && resp.optBoolean("success", false)) {
                JSONObject data = parseJson(resp.optString("taobaoData", ""));
                if (data != null) {
                    inviteCode = data.optString("inviteCode", "");
                }
            }
            if (StringUtil.isEmpty(inviteCode)) {
                logOnce(state, "startInviteFail_" + safeResult(resp),
                        "农场合种⚠️生成邀请失败[" + safeResult(resp) + "]");
                saveState(uid, state);
                return;
            }
            invite = new JSONObject();
            invite.put("teamId", safe(team.teamId, ""));
            invite.put("code", inviteCode);
            invite.put("createdAt", now);
            invite.put("sent", new JSONObject());
            state.put("invite", invite);
        }

        String inviteCode = invite.optString("code", "");
        JSONObject sent = invite.optJSONObject("sent");
        if (sent == null) {
            sent = new JSONObject();
            invite.put("sent", sent);
        }
        int sentCount = 0;
        int failedCount = 0;
        for (String target : missing) {
            JSONObject rec = sent.optJSONObject(target);
            if (rec != null) {
                long at = rec.optLong("at", 0L);
                boolean ok = rec.optBoolean("ok", false);
                // 同一邀请码发送成功就不再重发；只有失败才按 30 分钟节流重试
                if (ok || (at > 0 && now - at < SEND_FAIL_RETRY_MS)) {
                    continue;
                }
            }
            boolean ok = OrchardTeamChat.sendInvite(target, inviteCode, uid);
            JSONObject nr = new JSONObject();
            nr.put("at", now);
            nr.put("ok", ok);
            sent.put(target, nr);
            if (ok) {
                sentCount++;
                attempts.put(target, attempts.optInt(target, 0) + 1);
                Log.farm("农场合种👥已发送邀请给[" + UserIdMap.getShowName(target) + "]");
            } else {
                failedCount++;
                Log.farm("农场合种⚠️发送邀请失败[" + UserIdMap.getShowName(target) + "]");
            }
        }
        invite.put("sent", sent);
        state.put("invite", invite);
        // 只保留当前队伍的次数，避免历史队伍越积越多
        JSONObject latestAttempts = new JSONObject();
        latestAttempts.put(safe(team.teamId, ""), attempts);
        state.put("inviteAttempts", latestAttempts);
        state.remove("notice");
        saveState(uid, state);
        if (sentCount == 0 && failedCount == 0) {
            Log.i(TAG, "invite already sent, skip: " + missing);
        }
    }

    // ================= 工具与持久化 =================

    private static String typeLabel(String teamType) {
        if (TEAM_TYPE_FAMILY.equals(teamType)) {
            return "亲情树(家庭树)";
        }
        if ("friend".equals(teamType)) {
            return "友情树";
        }
        if ("love".equals(teamType)) {
            return "爱情树";
        }
        return "合种";
    }

    private static JSONObject parseJson(String raw) {
        if (StringUtil.isEmpty(raw)) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isNotInTeam(JSONObject resp) {
        if (resp == null) {
            return false;
        }
        String orchardCode = resp.optString("orchardResultCode", "");
        String code = resp.optString("resultCode", "");
        String desc = resp.optString("resultDesc", "");
        return "NotInTeamPlantError".equals(orchardCode)
                || "H70".equals(code)
                || desc.contains("不在合种");
    }

    private static String safeResult(JSONObject jo) {
        if (jo == null) {
            return "无返回";
        }
        String code = jo.optString("resultCode", "");
        String desc = jo.optString("resultDesc", "");
        if (StringUtil.isEmpty(desc)) {
            desc = jo.optString("memo", "");
        }
        if (StringUtil.isEmpty(desc)) {
            desc = jo.optString("orchardResultCode", "");
        }
        if (StringUtil.isEmpty(code) && StringUtil.isEmpty(desc)) {
            desc = "未知";
        }
        return (code.isEmpty() ? "" : code + " ") + desc;
    }

    private static String safe(String s, String def) {
        return s == null || s.isEmpty() ? def : s;
    }

    private static void logOnce(JSONObject state, String key, String message) {
        if (key != null && key.equals(state.optString("notice", ""))) {
            return;
        }
        try {
            state.put("notice", key);
        } catch (Throwable ignored) {
        }
        Log.farm(message);
    }

    private static File stateFile(String uid) {
        return new File(FileUtil.getUserConfigDirectoryFile(uid), STATE_FILE);
    }

    private static JSONObject loadState(String uid) {
        try {
            File f = stateFile(uid);
            if (f.exists()) {
                String body = FileUtil.readFromFile(f);
                JSONObject jo = parseJson(body);
                if (jo != null) {
                    return jo;
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "loadState err: " + t);
        }
        return new JSONObject();
    }

    private static void saveState(String uid, JSONObject state) {
        try {
            state.put("updatedAt", System.currentTimeMillis());
            FileUtil.write2File(state.toString(), stateFile(uid));
        } catch (Throwable t) {
            Log.i(TAG, "saveState err: " + t);
        }
    }
}
