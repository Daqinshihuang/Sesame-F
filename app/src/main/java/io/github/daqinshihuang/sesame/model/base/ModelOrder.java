package io.github.daqinshihuang.sesame.model.base;

import java.util.ArrayList;
import java.util.List;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.model.extensions.ExtensionsHandle;
import io.github.daqinshihuang.sesame.model.normal.answerAI.AnswerAI;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.model.task.ancientTree.AncientTree;
import io.github.daqinshihuang.sesame.model.task.antAnimalGuess.AntAnimalGuess;
import io.github.daqinshihuang.sesame.model.task.antBookRead.AntBookRead;
import io.github.daqinshihuang.sesame.model.task.antDodo.AntDodo;
import io.github.daqinshihuang.sesame.model.task.antFarm.AntFarm;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestV2;
import io.github.daqinshihuang.sesame.model.task.friend.FriendAddModel;
import io.github.daqinshihuang.sesame.model.task.friend.FriendCleanupModel;
import io.github.daqinshihuang.sesame.model.task.antMember.AntMember;
import io.github.daqinshihuang.sesame.model.task.antOcean.AntOcean;
import io.github.daqinshihuang.sesame.model.task.antOrchard.AntOrchard;
import io.github.daqinshihuang.sesame.model.task.antSports.AntSports;
import io.github.daqinshihuang.sesame.model.task.antStall.AntStall;
import io.github.daqinshihuang.sesame.model.task.consumeGold.ConsumeGold;
import io.github.daqinshihuang.sesame.model.task.dailyCash.DailyCash;
import io.github.daqinshihuang.sesame.model.task.dayDaySave.DayDaySave;
import io.github.daqinshihuang.sesame.model.task.goldenbeans.goldenbeans;
import io.github.daqinshihuang.sesame.model.task.greenFinance.GreenFinance;
import io.github.daqinshihuang.sesame.model.task.healthIslandRewards.HealthIslandRewards;
import io.github.daqinshihuang.sesame.model.task.localTheme.LocalTheme;
import io.github.daqinshihuang.sesame.model.task.luckCard.LuckCardStatus;
import io.github.daqinshihuang.sesame.model.task.manual.ManualTaskModel;
import io.github.daqinshihuang.sesame.model.task.omegakoiTown.OmegakoiTown;
import io.github.daqinshihuang.sesame.model.task.other.OtherTask;
import io.github.daqinshihuang.sesame.model.task.friendManage.FriendManage;
import io.github.daqinshihuang.sesame.model.task.plantingFlowers.PlantingFlowers;
import io.github.daqinshihuang.sesame.model.task.promoprodRewards.PromoprodRewards;
import io.github.daqinshihuang.sesame.model.task.protectEcology.ProtectEcology;
import io.github.daqinshihuang.sesame.model.task.sesameDog.SesameDog;
import io.github.daqinshihuang.sesame.model.task.sesameSports.SesameSports;
import io.github.daqinshihuang.sesame.model.task.videoRewards.VideoRewards;
import io.github.daqinshihuang.sesame.model.task.youthPrivilege.YouthPrivilege;
import lombok.Getter;

public class ModelOrder {

    @Getter
    private static final List<Class<? extends Model>> clazzList = new ArrayList<>();

    static {
        clazzList.add(BaseModel.class);
        clazzList.add(AntForestV2.class);
        clazzList.add(FriendCleanupModel.class);
        clazzList.add(AncientTree.class);
        clazzList.add(AntFarm.class);
        clazzList.add(AntStall.class);
        clazzList.add(AntOrchard.class);
        clazzList.add(ProtectEcology.class);
        clazzList.add(AntDodo.class);
        clazzList.add(AntAnimalGuess.class);
        clazzList.add(PlantingFlowers.class);
        clazzList.add(AntOcean.class);
        clazzList.add(AntSports.class);
        clazzList.add(SesameDog.class);
        clazzList.add(SesameSports.class);
        clazzList.add(AntMember.class);
        clazzList.add(GreenFinance.class);
        clazzList.add(ConsumeGold.class);
        clazzList.add(goldenbeans.class);
        clazzList.add(OtherTask.class);
        clazzList.add(ManualTaskModel.class);
        clazzList.add(FriendManage.class);
        clazzList.add(FriendAddModel.class);
        clazzList.add(VideoRewards.class);
        clazzList.add(YouthPrivilege.class);
        clazzList.add(DayDaySave.class);
        clazzList.add(DailyCash.class);
        clazzList.add(LocalTheme.class);
        clazzList.add(LuckCardStatus.class);
        clazzList.add(PromoprodRewards.class);
        clazzList.add(HealthIslandRewards.class);
        clazzList.add(AntBookRead.class);
        clazzList.add(OmegakoiTown.class);
        clazzList.add(AnswerAI.class);

        ExtensionsHandle.handleAlphaRequest("ModelOrder", "addExtensionsClass", clazzList);
    }
}
