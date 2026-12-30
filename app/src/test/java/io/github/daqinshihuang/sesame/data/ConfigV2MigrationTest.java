package io.github.daqinshihuang.sesame.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.Test;

import io.github.daqinshihuang.sesame.util.JsonUtil;

public class ConfigV2MigrationTest {
    @org.junit.Test public void existingResponsesUrlRespectsExplicitChoice() {
        String old = "{\"modelFieldsMap\":{\"AnswerAI\":{\"customAIUrl\":{\"value\":\"http://localhost:8000/v1/responses/?a=1\"}}}}";
        String updated = ConfigV2.migrateAiProtocol(old);
        org.junit.Assert.assertTrue(updated.contains("\"customAIProtocol\":{\"value\":1}"));
        String manual = updated.replace("\"value\":1", "\"value\":0");
        org.junit.Assert.assertEquals(manual, ConfigV2.migrateAiProtocol(manual));
    }

    private final ObjectMapper mapper = new ObjectMapper();

    /** pvpQuiz 旧键搬成 pvpQuizMode（数字值直接搬），布尔旧值语义不符，丢弃走默认 */
    @Test
    public void migratesLegacyPvpQuizKey() throws Exception {
        String numeric = "{\"modelFieldsMap\":{\"AntForestV2\":{\"pvpQuiz\":{\"value\":2}}}}";
        JsonNode forest = mapper.readTree(ConfigV2.migrateModelConfigJson(numeric))
                .path("modelFieldsMap").path("AntForestV2");
        org.junit.Assert.assertEquals(2, forest.path("pvpQuizMode").path("value").asInt());
        assertFalse(forest.has("pvpQuiz"));

        String bool = "{\"modelFieldsMap\":{\"AntForestV2\":{\"pvpQuiz\":{\"value\":true}}}}";
        JsonNode dropped = mapper.readTree(ConfigV2.migrateModelConfigJson(bool))
                .path("modelFieldsMap").path("AntForestV2");
        assertFalse(dropped.has("pvpQuiz"));
        assertFalse(dropped.has("pvpQuizMode"));
    }

    @Test
    public void copiesLegacyParcelJourneyValueAndEnableState() throws Exception {
        String legacy = "{\"modelFieldsMap\":{\"AntMember\":{"
                + "\"enable\":{\"value\":true},\"parcelJourney\":{\"value\":true}}}}";

        JsonNode migrated = mapper.readTree(ConfigV2.migrateModelConfigJson(legacy));
        JsonNode target = migrated.path("modelFieldsMap").path("ParcelJourney");

        assertTrue(target.path("parcelJourney").path("value").asBoolean());
        assertTrue(target.path("enable").path("value").asBoolean());
    }

    @Test
    public void keepsExistingStandaloneConfigurationAuthoritative() throws Exception {
        String current = "{\"modelFieldsMap\":{"
                + "\"AntMember\":{\"parcelJourney\":{\"value\":true}},"
                + "\"ParcelJourney\":{\"enable\":{\"value\":false},"
                + "\"parcelJourney\":{\"value\":false}}}}";

        JsonNode migrated = mapper.readTree(ConfigV2.migrateModelConfigJson(current));
        JsonNode target = migrated.path("modelFieldsMap").path("ParcelJourney");

        assertFalse(target.path("parcelJourney").path("value").asBoolean());
        assertFalse(target.path("enable").path("value").asBoolean());
    }

    @Test
    public void movesLegacyForestReadIntoBookReadAndEnablesIt() throws Exception {
        String legacy = "{\"modelFieldsMap\":{"
                + "\"AntForestV2\":{\"readForest\":{\"value\":true}},"
                + "\"AntBookRead\":{\"enable\":{\"value\":false},\"bookRead\":{\"value\":false}}}}";

        JsonNode migrated = mapper.readTree(ConfigV2.migrateModelConfigJson(legacy));
        JsonNode groups = migrated.path("modelFieldsMap");
        JsonNode target = groups.path("AntBookRead");

        assertFalse(groups.path("AntForestV2").has("readForest"));
        assertTrue(target.path("readForest").path("value").asBoolean());
        assertTrue(target.path("enable").path("value").asBoolean());
        assertFalse(target.path("bookRead").path("value").asBoolean());
    }

    @Test
    public void keepsExistingBookReadConfigurationAuthoritative() throws Exception {
        String current = "{\"modelFieldsMap\":{"
                + "\"AntForestV2\":{\"readForest\":{\"value\":true}},"
                + "\"AntBookRead\":{\"enable\":{\"value\":false},"
                + "\"readForest\":{\"value\":false},\"bookRead\":{\"value\":true}}}}";

        JsonNode migrated = mapper.readTree(ConfigV2.migrateModelConfigJson(current));
        JsonNode groups = migrated.path("modelFieldsMap");
        JsonNode target = groups.path("AntBookRead");

        assertFalse(groups.path("AntForestV2").has("readForest"));
        assertFalse(target.path("readForest").path("value").asBoolean());
        assertFalse(target.path("enable").path("value").asBoolean());
        assertTrue(target.path("bookRead").path("value").asBoolean());
    }

    @Test
    public void bookReadModelRegistersMergedFields() {
        assertTrue(io.github.daqinshihuang.sesame.model.base.ModelOrder.getClazzList()
                .contains(io.github.daqinshihuang.sesame.model.task.antBookRead.AntBookRead.class));
        ModelConfig config = new ModelConfig(
                new io.github.daqinshihuang.sesame.model.task.antBookRead.AntBookRead());
        assertTrue(config.hasModelField("readForest"));
        assertTrue(config.hasModelField("bookRead"));
    }

    @Test
    public void ignoresFormattingOnlyDifferences() {
        String compact = "{\"modelFieldsMap\":{\"AntFarm\":{\"enable\":{\"value\":true}}}}";
        String formatted = "{\n  \"modelFieldsMap\" : {\n    \"AntFarm\" : {\n"
                + "      \"enable\" : { \"value\" : true }\n    }\n  }\n}";

        assertTrue(JsonUtil.isSameData(compact, formatted));
    }
}
