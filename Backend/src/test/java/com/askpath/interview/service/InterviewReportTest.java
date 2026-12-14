package com.askpath.interview.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InterviewReportTest {
    private final ObjectMapper json = new ObjectMapper();
    private final List<java.util.Map<String, Object>> questions = List.of(
            question(1, "边界", "Lua 只保证 Redis 内原子执行。", true),
            question(2, "原子性", "count++ 不是原子操作。", true));

    @Test
    void derivesTotalFromAllQuestionsAndFixedDirections() {
        JsonNode report = report();
        InterviewReport.validateAndScore(report, questions);
        assertEquals(80, report.path("overallScore").asInt());
        assertEquals("并发与一致性", report.path("dimensions").get(0).path("name").asText());
        assertEquals(2, report.path("dimensions").get(0).path("answerCount").asInt());
        assertTrue(report.path("insufficientDimensions").isEmpty());
    }

    @Test
    void rejectsMissingOrFabricatedEvidenceAndInvalidScores() {
        for (String quote : List.of(" ", "未回答的问题", "count++")) {
            JsonNode report = report();
            ((ObjectNode) report.path("assessments").get(0)).put("quote", quote);
            assertThrows(IllegalStateException.class, () -> InterviewReport.validateAndScore(report, questions));
        }
        JsonNode report = report();
        ((ObjectNode) report.path("assessments").get(0)).put("score", 101);
        assertThrows(IllegalStateException.class, () -> InterviewReport.validateAndScore(report, questions));
        for (int invalid : List.of(0, 2, 3)) {
            JsonNode duplicate = report();
            ((ObjectNode) duplicate.path("assessments").get(0)).put("answerIndex", invalid);
            assertThrows(IllegalStateException.class, () -> InterviewReport.validateAndScore(duplicate, questions));
        }
    }

    @Test
    void unknownAndOffTopicMustReceiveZeroAndCannotInflateWithExpression() {
        for (String verdict : List.of("UNKNOWN", "OFF_TOPIC", "INCORRECT")) {
            JsonNode report = report();
            ((ObjectNode) report.path("assessments").get(0)).put("verdict", verdict);
            assertThrows(IllegalStateException.class, () -> InterviewReport.validateAndScore(report, questions));
        }
        JsonNode unknown = report();
        for (JsonNode a : unknown.path("assessments")) ((ObjectNode) a).put("verdict", "UNKNOWN").put("score", 0);
        InterviewReport.validateAndScore(unknown, questions);
        assertEquals(0, unknown.path("overallScore").asInt());
    }

    @Test
    void introductionIsExcludedAndSummaryUsesVerifiedQuestionCounts() {
        var all = new java.util.ArrayList<>(questions);
        all.add(question(3, "自我介绍表达", "学习 Java", false));
        JsonNode report = report();
        InterviewReport.validateAndScore(report, all);
        assertEquals(1, report.path("dimensions").size());
        ((ObjectNode) report).put("summary", "总分为99分");
        InterviewReport.validateAndScore(report, all);
        assertFalse(report.path("summary").asText().contains("99"));
        ((ObjectNode) report).put("summary", "本次考察了8道题");
        InterviewReport.validateAndScore(report, all);
        assertTrue(report.path("summary").asText().contains("评价2道已答题"));
        assertTrue(report.path("summary").asText().contains("正确完整1题、部分正确1题"));
    }

    @Test
    void introductionIsUnscoredAndUnevenDirectionsRequireTwoAnswers() {
        JsonNode report = json.readTree("""
                {"summary":"仅评价表达","strengths":[],"improvements":[],"assessments":[]}
                """);
        InterviewReport.validateAndScore(report, List.of(question(1, "自我介绍表达", "我是应届生，学习 Java。", false)));
        assertTrue(report.path("overallScore").isNull());
        var uneven = new java.util.ArrayList<>(questions);
        uneven.add(question(3, "缓存设计", "不清楚", true));
        JsonNode weighted = report();
        ((tools.jackson.databind.node.ArrayNode) weighted.path("assessments")).addObject().put("answerIndex", 3)
                .put("verdict", "UNKNOWN").put("score", 0).put("reason", "未展示").put("quote", "不清楚");
        InterviewReport.validateAndScore(weighted, uneven);
        assertEquals(80, weighted.path("overallScore").asInt());
        assertEquals(1, weighted.path("insufficientDimensions").size());
        assertEquals("缓存设计", weighted.path("insufficientDimensions").get(0).path("name").asText());
    }

    @Test
    void oneWrongAnswerIsLabeledAsLimitedEvidenceRatherThanOverallAbility() {
        JsonNode report = json.readTree("""
                {"strengths":[],"improvements":[],"assessments":[
                  {"answerIndex":1,"verdict":"INCORRECT","score":0,"reason":"未说明 Kafka key 的分区作用","quote":"不清楚"}]}
                """);
        InterviewReport.validateAndScore(report, List.of(question(1, "Kafka 消息与分区", "不清楚", true)));
        assertTrue(report.path("overallScore").isNull());
        assertTrue(report.path("dimensions").isEmpty());
        JsonNode limited = report.path("insufficientDimensions").get(0);
        assertEquals(1, limited.path("answerCount").asInt());
        assertFalse(limited.has("score"));
        assertTrue(limited.path("reason").asText().contains("不纳入能力维度分和综合分"));
    }

    @Test
    void evenAnExcellentSingleAnswerNeedsASecondQuestionForAbilityScoring() {
        JsonNode report = json.readTree("""
                {"strengths":[],"improvements":[],"assessments":[
                  {"answerIndex":1,"verdict":"CORRECT","score":98,"reason":"回答准确完整","quote":"Lua只保证Redis脚本内操作原子执行"}]}
                """);
        InterviewReport.validateAndScore(report, List.of(question(1, "事务边界", "Lua只保证Redis脚本内操作原子执行", true)));
        assertTrue(report.path("overallScore").isNull());
        assertTrue(report.path("dimensions").isEmpty());
        assertEquals("事务边界", report.path("insufficientDimensions").get(0).path("name").asText());
    }

    @Test
    void introductionAndOneQuestionNeverProduceAnAbilityScore() {
        JsonNode report = json.readTree("""
                {"strengths":[],"improvements":[],"assessments":[]}
                """);
        InterviewReport.validateAndScore(report, List.of(question(1, "自我介绍表达", "学习 Java", false)));
        assertTrue(report.path("overallScore").isNull());
        assertTrue(report.path("dimensions").isEmpty());
        assertTrue(report.path("summary").asText().contains("未形成能力评分"));
    }

    private java.util.Map<String, Object> question(int index, String dimension, String answer, boolean scored) {
        String fixedDimension = dimension.equals("边界") || dimension.equals("原子性") ? "并发与一致性" : dimension;
        return java.util.Map.of("answerIndex", index, "dimension", fixedDimension, "answer", answer, "scored", scored);
    }

    private JsonNode report() {
        return json.readTree("""
                {"overallScore":99,"summary":"本次表现","strengths":[],"improvements":[],"assessments":[
                  {"answerIndex":1,"verdict":"PARTIAL","score":70,"reason":"指出了范围","quote":"只保证 Redis 内原子执行"},
                  {"answerIndex":2,"verdict":"CORRECT","score":90,"reason":"结论正确","quote":"不是原子操作"}]}
                """);
    }
}
