/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Sesame-GR (Dragon813)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.omegakoiTown;

import org.json.JSONArray;
import org.json.JSONObject;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.util.Log;

public class OmegakoiTown extends ModelTask {
    private static final String TAG = OmegakoiTown.class.getSimpleName();

    public enum RewardType {
        gold, diamond, dyestuff, rubber, glass, certificate, shipping, tpuPhoneCaseCertificate,
        glassPhoneCaseCertificate, canvasBagCertificate, notebookCertificate, box, paper, cotton;

        public static final CharSequence[] rewardNames = {"金币", "钻石", "颜料", "橡胶", "玻璃", "合格证", "包邮券", "TPU手机壳合格证",
                "玻璃手机壳合格证", "帆布袋合格证", "记事本合格证", "快递包装盒", "纸张", "棉花"};

        public CharSequence rewardName() {
            return rewardNames[ordinal()];
        }
    }

    public enum HouseType {
        houseTrainStation, houseStop, houseBusStation, houseGas, houseSchool, houseService, houseHospital, housePolice,
        houseBank, houseRecycle, houseWasteTreatmentPlant, houseMetro, houseKfc, houseManicureShop, housePhoto, house5g,
        houseGame, houseLucky, housePrint, houseBook, houseGrocery, houseScience, housemarket1, houseMcd,
        houseStarbucks, houseRestaurant, houseFruit, houseDessert, houseClothes, zhiketang, houseFlower, houseMedicine,
        housePet, houseChick, houseFamilyMart, houseHouse, houseFlat, houseVilla, houseResident, housePowerPlant,
        houseWaterPlant, houseDailyChemicalFactory, houseToyFactory, houseSewageTreatmentPlant, houseSports,
        houseCinema, houseCotton, houseMarket, houseStadium, houseHotel, housebusiness, houseOrchard, housePark,
        houseFurnitureFactory, houseChipFactory, houseChemicalPlant, houseThermalPowerPlant, houseExpressStation,
        houseDormitory, houseCanteen, houseAdministrationBuilding, houseGourmetPalace, housePaperMill,
        houseAuctionHouse, houseCatHouse, houseStarPickingPavilion;

        public static final CharSequence[] houseNames = {"火车站", "停车场", "公交站", "加油站", "学校", "服务大厅", "医院", "警察局", "银行",
                "回收站", "垃圾处理厂", "地铁站", "快餐店", "美甲店", "照相馆", "移动营业厅", "游戏厅", "运气屋", "打印店", "书店", "杂货店", "科普馆", "菜场",
                "汉堡店", "咖啡厅", "餐馆", "水果店", "甜品店", "服装店", "支课堂", "花店", "药店", "宠物店", "庄园", "全家便利店", "平房", "公寓", "别墅",
                "居民楼", "风力发电站", "自来水厂", "日化厂", "玩具厂", "污水处理厂", "体育馆", "电影院", "新疆棉花厂", "超市", "游泳馆", "酒店", "商场", "果园",
                "公园", "家具厂", "芯片厂", "化工厂", "火电站", "快递驿站", "宿舍楼", "食堂", "行政楼", "美食城", "造纸厂", "拍卖行", "喵小馆", "神秘研究所"};

        public CharSequence houseName() {
            return houseNames[ordinal()];
        }
    }

    @Override
    public String getName() {
        return "小镇";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }


    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        return modelFields;
    }

    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            return false;
        }
        long executeTime = RuntimeInfo.getInstance().getLong("omegakoiTown", 0);
        return System.currentTimeMillis() - executeTime >= 21600000;
    }

    public void run() {
        try {
            RuntimeInfo.getInstance().put("omegakoiTown", System.currentTimeMillis());
            getUserTasks();
            getSignInStatus();
            houseProduct();
        } catch (Throwable t) {
            Log.err(TAG, "start.run err:", t);
        }
    }

    private void getUserTasks() {
        try {
            String s = OmegakoiTownRpcCall.getUserTasks();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject result = jo.optJSONObject("result");
                JSONArray tasks = result == null ? null : result.optJSONArray("tasks");
                if (tasks == null) {
                    Log.i(TAG, "getUserTasks: success 但无任务数据");
                    return;
                }
                for (int i = 0; i < tasks.length(); i++) {
                    jo = tasks.getJSONObject(i);
                    boolean done = jo.getBoolean("done");
                    boolean hasRewarded = jo.getBoolean("hasRewarded");
                    if (done && !hasRewarded) {
                        JSONObject task = jo.getJSONObject("task");
                        String name = task.getString("name");
                        String taskId = task.getString("taskId");
                        if ("dailyBuild".equals(taskId))
                            continue;
                        int amount = task.getJSONObject("reward").getInt("amount");
                        String itemId = task.getJSONObject("reward").getString("itemId");
                        try {
                            RewardType rewardType = RewardType.valueOf(itemId);
                            jo = new JSONObject(OmegakoiTownRpcCall.triggerTaskReward(taskId));
                            if (jo.optBoolean("success")) {
                                Log.other("小镇任务🌇[" + name + "]#" + amount + "[" + rewardType.rewardName() + "]");
                            }
                        } catch (Throwable th) {
                            Log.i(TAG, "spec RewardType:" + itemId + ";未知的类型");
                        }
                    }
                }
            } else {
                Log.record(jo.optString("resultDesc", ""));
                Log.i(s);
            }
        } catch (Throwable t) {
            Log.err(TAG, "getUserTasks err:", t);
        }
    }

    private void getSignInStatus() {
        try {
            String s = OmegakoiTownRpcCall.getSignInStatus();
            if (s == null || s.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(s);
            JSONObject result = jo.optJSONObject("result");
            if (jo.optBoolean("success") && result != null) {
                boolean signed = result.optBoolean("signed");
                if (!signed) {
                    jo = new JSONObject(OmegakoiTownRpcCall.signIn());
                    JSONObject signResult = jo.optJSONObject("result");
                    JSONArray diffItems = signResult == null ? null : signResult.optJSONArray("diffItems");
                    JSONObject diffItem = diffItems == null ? null : diffItems.optJSONObject(0);
                    if (diffItem != null) {
                        int amount = diffItem.optInt("amount");
                        String itemId = diffItem.optString("itemId", "");
                        try {
                            RewardType rewardType = RewardType.valueOf(itemId);
                            Log.other("小镇签到[" + rewardType.rewardName() + "]#" + amount);
                        } catch (IllegalArgumentException e) {
                            Log.i(TAG, "小镇签到未知奖励类型: " + itemId);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "getSignInStatus err:", t);
        }
    }

    private void houseProduct() {
        try {
            String s = OmegakoiTownRpcCall.houseProduct();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject result = jo.optJSONObject("result");
                JSONArray userHouses = result == null ? null : result.optJSONArray("userHouses");
                if (userHouses == null) {
                    Log.i(TAG, "houseProduct: success 但无房屋数据");
                    return;
                }
                for (int i = 0; i < userHouses.length(); i++) {
                    jo = userHouses.getJSONObject(i);
                    JSONObject extraInfo = jo.getJSONObject("extraInfo");
                    if (!extraInfo.has("toBeCollected"))
                        continue;
                    JSONArray toBeCollected = extraInfo.optJSONArray("toBeCollected");
                    if (toBeCollected != null && toBeCollected.length() > 0) {
                        double amount = toBeCollected.getJSONObject(0).getDouble("amount");
                        if (amount < 500)
                            continue;
                        String houseId = jo.getString("houseId");
                        long id = jo.getLong("id");
                        jo = new JSONObject(OmegakoiTownRpcCall.collect(houseId, id));
                        if (jo.optBoolean("success")) {
                            JSONObject collectResult = jo.optJSONObject("result");
                            JSONArray rewards = collectResult == null ? null : collectResult.optJSONArray("rewards");
                            JSONObject reward = rewards == null ? null : rewards.optJSONObject(0);
                            String itemId = reward == null ? "" : reward.optString("itemId", "");
                            if (itemId.isEmpty()) {
                                continue;
                            }
                            try {
                                HouseType houseType = HouseType.valueOf(houseId);
                                RewardType rewardType = RewardType.valueOf(itemId);
                                Log.other("小镇收金🌇[" + houseType.houseName() + "]#" + String.format("%.2f", amount)
                                        + rewardType.rewardName());
                            } catch (IllegalArgumentException e) {
                                Log.i(TAG, "小镇收金未知类型: houseId=" + houseId + ", itemId=" + itemId);
                            }
                        }
                    }
                }
            } else {
                Log.record(jo.optString("resultDesc", ""));
                Log.i(s);
            }
        } catch (Throwable t) {
            Log.err(TAG, "getUserTasks err:", t);
        }
    }

}
