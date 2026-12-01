package io.github.daqinshihuang.sesame.model.base;

import java.util.ArrayList;
import java.util.List;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.model.extensions.ExtensionsHandle;
import io.github.daqinshihuang.sesame.model.normal.answerAI.AnswerAI;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.model.task.antDodo.AntDodo;
import io.github.daqinshihuang.sesame.model.task.antFarm.AntFarm;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestV2;
import io.github.daqinshihuang.sesame.model.task.antMember.AntMember;
import io.github.daqinshihuang.sesame.model.task.antOcean.AntOcean;
import io.github.daqinshihuang.sesame.model.task.antOrchard.AntOrchard;
import io.github.daqinshihuang.sesame.model.task.antSports.AntSports;
import io.github.daqinshihuang.sesame.model.task.antStall.AntStall;
import io.github.daqinshihuang.sesame.model.task.greenFinance.GreenFinance;
import io.github.daqinshihuang.sesame.model.task.other.OtherTask;
import io.github.daqinshihuang.sesame.model.task.protectEcology.ProtectEcology;
import lombok.Getter;

public class ModelOrder {

    @Getter
    private static final List<Class<? extends Model>> clazzList = new ArrayList<>();

    static {
        clazzList.add(BaseModel.class);
        clazzList.add(AntForestV2.class);
        clazzList.add(AntFarm.class);
        clazzList.add(AntStall.class);
        clazzList.add(AntOrchard.class);
        clazzList.add(ProtectEcology.class);
        clazzList.add(AntDodo.class);
        clazzList.add(AntOcean.class);
        clazzList.add(AntSports.class);
        clazzList.add(AntMember.class);
        clazzList.add(GreenFinance.class);
        clazzList.add(AnswerAI.class);
        clazzList.add(OtherTask.class);

        ExtensionsHandle.handleAlphaRequest("ModelOrder", "addExtensionsClass", clazzList);
    }
}