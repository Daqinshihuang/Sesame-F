package io.github.daqinshihuang.sesame.data.modelFieldExt;


import android.content.Context;
import android.view.View;


import io.github.daqinshihuang.sesame.data.ModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.common.SelectModelFieldFunc;
import io.github.daqinshihuang.sesame.entity.IdAndName;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据结构说明
 * Map<String, Integer> 表示已选择的数据与已经设置的数量映射关系
 * List<? extends IdAndName> 需要选择的数据
 */
public class SelectAndCountModelField extends ModelField<Map<String, Integer>> implements SelectModelFieldFunc {

    private SelectListFunc selectListFunc;

    private List<? extends IdAndName> expandValue;

    /** 滑块数值范围，默认 0..100 */
    public final float valueRangeMin;
    public final float valueRangeMax;

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue) {
        this(code, name, value, expandValue, "SELECT_AND_COUNT", 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc) {
        this(code, name, value, selectListFunc, "SELECT_AND_COUNT", 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue, String description) {
        this(code, name, value, expandValue, description, 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc, String description) {
        this(code, name, value, selectListFunc, description, 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue, String description, int min, int max) {
        super(code, name, value, description);
        this.valueRangeMin = (float) min;
        this.valueRangeMax = (float) max;
        this.expandValue = expandValue;
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc, String description, int min, int max) {
        super(code, name, value, description);
        this.valueRangeMin = (float) min;
        this.valueRangeMax = (float) max;
        this.selectListFunc = selectListFunc;
    }

    @Override
    public String getType() {
        return "SELECT_AND_COUNT";
    }

    @Override
    public void setObjectValue(Object objectValue) {
        // 兼容历史配置：该字段曾以 Set/数组形式持久化（老版本或其它上游分支），
        // 当前版本改为 Map<id, count>。把数组里的每个 id 迁移为 {id: 默认次数}，
        // 保住用户勾选，而不是直接丢弃；默认次数取本字段允许的最小值 valueRangeMin。
        if (objectValue instanceof Collection<?> || objectValue instanceof Object[]) {
            Map<String, Integer> migrated = new LinkedHashMap<>();
            int def = (int) valueRangeMin;
            if (objectValue instanceof Collection<?>) {
                for (Object o : (Collection<?>) objectValue) {
                    if (o != null) {
                        migrated.put(String.valueOf(o), def);
                    }
                }
            } else {
                for (Object o : (Object[]) objectValue) {
                    if (o != null) {
                        migrated.put(String.valueOf(o), def);
                    }
                }
            }
            super.setObjectValue(migrated);
            return;
        }
        super.setObjectValue(objectValue);
    }

    public List<? extends IdAndName> getExpandValue() {
        return selectListFunc == null ? expandValue : selectListFunc.getList();
    }

    @Override
    public View getView(Context context) {
        return null;
    }

    @Override
    public void clear() {
        getValue().clear();
    }

    @Override
    public Integer get(String id) {
        return getValue().get(id);
    }

    @Override
    public void add(String id, Integer count) {
        getValue().put(id, count);
    }

    @Override
    public void remove(String id) {
        getValue().remove(id);
    }

    @Override
    public Boolean contains(String id) {
        return getValue().containsKey(id);
    }

        
        
        public interface SelectListFunc {
        List<? extends IdAndName> getList();
    }
}
