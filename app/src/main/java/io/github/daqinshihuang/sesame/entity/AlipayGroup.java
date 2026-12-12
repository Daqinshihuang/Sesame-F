package io.github.daqinshihuang.sesame.entity;

import java.util.List;

/**
 * 支付宝「群」的轻量描述，供自动加好友的"群好友"来源在设置页勾选。
 *
 * <p>只保存设置页需要的三项：群ID、群名称、群成员数，避免把整个 GroupInfo 带出去。
 */
public class AlipayGroup extends IdAndName {

    private final int memberCount;

    public AlipayGroup(String id, String name, int memberCount) {
        this.id = id;
        this.name = name;
        this.memberCount = memberCount;
    }

    public int getMemberCount() {
        return memberCount;
    }

    /** 设置页显示用：群名相同时带上人数，方便区分。 */
    public String describe() {
        return memberCount > 0 ? name + "(" + memberCount + "人)" : name;
    }

    public static AlipayGroup of(String id, String name, List<String> memberIds) {
        return new AlipayGroup(id, name, memberIds == null ? 0 : memberIds.size());
    }
}
