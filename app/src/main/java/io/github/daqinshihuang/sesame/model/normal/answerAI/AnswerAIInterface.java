/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Sesame-GR (Dragon813)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.normal.answerAI;

import java.util.List;

public interface AnswerAIInterface {

    /**
     * 获取AI回答结果
     *
     * @param text 问题内容
     * @return AI回答结果
     */
    String getAnswerStr(String text);

    /**
     * 获取AI答案
     */
    Integer getAnswer(String title, List<String> answerList);

    static AnswerAIInterface getInstance() {
        return new AnswerAIInterface() {
            @Override
            public String getAnswerStr(String text) {
                return "";
            }

            @Override
            public Integer getAnswer(String title, List<String> answerList) {
                return -1;
            }
        };
    }
}
