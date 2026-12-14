package com.askpath.interview.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class InterviewPaceTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void coverageComesFromAnswersAndPlanCannotGrow() {
        var first = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        assertEquals("PENDING", first.path("topics").get(0).path("status").asText());
        var proposed = plan("基础", "NEW_INFO", "WEAK");
        ((tools.jackson.databind.node.ArrayNode) proposed.path("topics")).addObject().put("name", "部署");
        var next = InterviewPace.advance(proposed, first, 2, false);
        assertEquals(2, next.path("topics").size());
        assertEquals("DISCUSSED", next.path("topics").get(0).path("status").asText());
        assertEquals("PENDING", next.path("topics").get(1).path("status").asText());
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(plan("新方向", "NEW_INFO"), next, 3, false));
    }

    @Test
    void projectCanContinueWhileNewInformationIsProvided() {
        var previous = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        for (int n = 2; n <= 12; n++) previous = InterviewPace.advance(plan("项目", "NEW_INFO"), previous, n, false);
        assertEquals(11, previous.path("topics").get(0).path("answers").asInt());
        assertFalse(InterviewPace.suggestFinish(previous, 12));
    }

    @Test
    void twoStalledAnswersRequireSwitchAndCannotReopenClosedDirection() {
        var first = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        var one = InterviewPace.advance(plan("项目", "UNKNOWN"), first, 2, false);
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(plan("项目", "OFF_TOPIC"), one, 3, false));
        var switched = InterviewPace.advance(plan("基础", "OFF_TOPIC"), one, 3, false);
        assertTrue(switched.path("topics").get(0).path("closed").asBoolean());
        // 已覆盖全部方向且没有可继续的信息时建议收束，而不是为凑题数重复问。
        var done = InterviewPace.advance(plan("项目", "UNKNOWN", "WEAK"), switched, 4, false);
        assertTrue(InterviewPace.suggestFinish(done, 4));
        assertDoesNotThrow(() -> InterviewPace.advance(plan("项目", "NEW_INFO"), done, 5, false), "提前建议后用户仍可继续补充");
    }

    @Test
    void repeatedTextOverridesModelNewInformationClaim() {
        var first = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        var one = InterviewPace.advance(plan("项目", "NEW_INFO"), first, 2, true);
        assertEquals("NO_PROGRESS", one.path("answerSignal").asText());
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(plan("项目", "NEW_INFO"), one, 3, true));
    }

    @Test
    void adequateOrStrongFirstAnswerRequiresASecondQuestionButWeakAnswerCanSwitch() {
        var first = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        for (String quality : java.util.List.of("STRONG", "ADEQUATE")) {
            assertThrows(IllegalStateException.class,
                    () -> InterviewPace.advance(plan("基础", "NEW_INFO", quality), first, 2, false));
        }
        assertDoesNotThrow(() -> InterviewPace.advance(plan("基础", "OFF_TOPIC", "WEAK"), first, 2, false));
    }

    @Test
    void rejectsPrematureFinishAndMalformedResult() {
        var suggestion = (tools.jackson.databind.node.ObjectNode) plan("项目", "NEW_INFO");
        suggestion.put("action", "SUGGEST_FINISH");
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(suggestion, json.nullNode(), 1, false));
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(json.readTree("{}"), json.nullNode(), 1, false));
        var first = InterviewPace.advance(plan("项目", "NEW_INFO"), json.nullNode(), 1, false);
        var switched = InterviewPace.advance(plan("基础", "NEW_INFO", "WEAK"), first, 2, false);
        var early = (tools.jackson.databind.node.ObjectNode) plan("基础", "NEW_INFO");
        early.put("action", "SUGGEST_FINISH");
        assertThrows(IllegalStateException.class, () -> InterviewPace.advance(early, switched, 3, false));
        assertTrue(InterviewPace.suggestFinish(InterviewPace.advance(early, switched, 15, false), 15));
    }

    private tools.jackson.databind.JsonNode plan(String topic, String signal) {
        return plan(topic, signal, "ADEQUATE");
    }

    private tools.jackson.databind.JsonNode plan(String topic, String signal, String quality) {
        return json.valueToTree(java.util.Map.of("action", "FOLLOW_UP", "topic", topic, "answerSignal", signal,
                "assessmentQuality", quality,
                "question", "请介绍下一处细节？", "topics", java.util.List.of(
                        java.util.Map.of("name", "项目"), java.util.Map.of("name", "基础"))));
    }
}
