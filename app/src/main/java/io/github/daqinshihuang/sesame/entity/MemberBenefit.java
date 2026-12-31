package io.github.daqinshihuang.sesame.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberGrabRules;
import io.github.daqinshihuang.sesame.util.idMap.MemberBenefitIdMap;

public class MemberBenefit extends IdAndName {

    public MemberBenefit(String i, String n) {
        id = i;
        name = n;
    }

    /**
     * 整点秒杀的可选权益列表。
     *
     * <p>只收录带开抢整点的限量商品（10 点 / 20 点放量、需要抢的纯积分或积分+X元商品）；
     * 随时都能兑换的普通商品在这里没有意义，到点去抢只会占用首枪名额，因此直接过滤。
     * 展示名带上价格与整点，勾选顺序由配置页保存。
     */
    public static List<MemberBenefit> getList() {
        return build(true);
    }

    /**
     * 全部已收录权益：供「额外兑换商品」使用。
     * <p>这里不过滤普通商品，因为额外兑换本来就是给权益列表兜底的，
     * 用户需要能看到完整权益库再挑。
     */
    public static List<MemberBenefit> getAllList() {
        return build(false);
    }

    private static List<MemberBenefit> build(boolean grabOnly) {
        List<MemberBenefit> list = new ArrayList<>();
        for (Map.Entry<String, String> entry : MemberBenefitIdMap.getMap().entrySet()) {
            String benefitId = entry.getKey();
            String grabHour = MemberBenefitIdMap.getGrabHour(benefitId);
            // 服务端已不返回整点，未知整点也要收录，否则整个权益列表会是空的
            if (grabOnly && !MemberGrabRules.listInGrabList(grabHour)) {
                continue;
            }
            String rawName = entry.getValue();
            if (rawName == null || rawName.trim().isEmpty()) {
                rawName = benefitId;
            }
            // 用户在配置页选过的场次优先展示，没选过才显示服务端开抢整点
            String chosen = MemberBenefitIdMap.getChosenHours(benefitId);
            String hoursRaw = chosen == null || chosen.isEmpty() ? grabHour : chosen;
            list.add(new MemberBenefit(benefitId, MemberGrabRules.displayName(
                    rawName,
                    MemberBenefitIdMap.getPoint(benefitId),
                    MemberBenefitIdMap.getYuan(benefitId),
                    hoursRaw)));
        }
        // 按开抢整点、积分从低到高排列，同价按名称，方便一屏内比对
        list.sort(Comparator
                .comparingInt((MemberBenefit b) -> MemberGrabRules.earliestHour(
                        MemberBenefitIdMap.getChosenHours(b.id), MemberBenefitIdMap.getGrabHour(b.id)))
                .thenComparingInt(b -> parsePoint(MemberBenefitIdMap.getPoint(b.id)))
                .thenComparing((MemberBenefit b) -> b.name == null ? "" : b.name));
        return list;
    }

    private static int parsePoint(String raw) {
        if (raw == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
