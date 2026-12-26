package io.github.daqinshihuang.sesame.data.modelFieldExt;


import android.content.Context;
import android.view.View;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.daqinshihuang.sesame.data.ModelField;

public class ChoiceModelField extends ModelField<Integer> {

    private String[] choiceArray;

    /** 每个选项的补充说明；未提供时界面只显示选项名。 */
    private String[] choiceDescriptionArray;

    public ChoiceModelField(String code, String name, Integer value) {
        super(code, name, value);
    }

    public ChoiceModelField(String code, String name, Integer value, String[] choiceArray) {
        super(code, name, value);
        this.choiceArray = choiceArray;
    }

    public ChoiceModelField(String code, String name, Integer value, String[] choiceArray,
                            String[] choiceDescriptionArray) {
        super(code, name, value);
        this.choiceArray = choiceArray;
        this.choiceDescriptionArray = choiceDescriptionArray;
    }

    @Override
    public String getType() {
        return "CHOICE";
    }

    public String[] getExpandKey() {
        return choiceArray;
    }

    @JsonIgnore
    public String[] getChoiceDescriptionArray() {
        return choiceDescriptionArray;
    }

    @Override
    public void clampValue() {
        // 越界选项回退默认值，避免运行期拿到非法下标
        if (value != null && choiceArray != null && choiceArray.length > 0
                && (value < 0 || value >= choiceArray.length)) {
            value = defaultValue;
        }
    }

    @Override
    public View getView(Context context) {
        return null;
    }

}
