package com.askpath.interview.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.Set;

/** 模型判断回答是否带来新信息，后端维护覆盖次数并阻止无效追问循环。 */
final class InterviewPace {
    private static final Set<String> ACTIONS = Set.of("FOLLOW_UP", "NEXT_TOPIC", "SUGGEST_FINISH");
    private static final Set<String> SIGNALS = Set.of("NEW_INFO", "NO_PROGRESS", "UNKNOWN", "OFF_TOPIC");
    private static final Set<String> QUALITIES = Set.of("STRONG", "ADEQUATE", "WEAK");

    static boolean suggestFinish(JsonNode plan, int answered) {
        if (answered == 0 || !"SUGGEST_FINISH".equals(plan.path("action").asText())) return false;
        JsonNode topics = plan.path("topics");
        if (!topics.isArray() || topics.isEmpty()) return false;
        for (JsonNode topic : topics) if (!"DISCUSSED".equals(topic.path("status").asText())) return false;
        return true;
    }

    /** 首轮确定方向，后续不得不断追加或改名；旧面试在下一次回答时补齐计数。 */
    static JsonNode advance(JsonNode proposed, JsonNode previous, int answered, boolean repeatedAnswer) {
        if (!proposed.isObject() || !ACTIONS.contains(proposed.path("action").asText())
                || !SIGNALS.contains(proposed.path("answerSignal").asText())
                || !QUALITIES.contains(proposed.path("assessmentQuality").asText())
                || proposed.path("question").asText("").isBlank() || proposed.path("question").asText().length() > 5000) {
            invalid("必须提供合法 action、answerSignal、assessmentQuality 和非空 question");
        }
        boolean established = previous.path("topics").isArray() && !previous.path("topics").isEmpty();
        JsonNode source = established ? previous.path("topics") : proposed.path("topics");
        if (!source.isArray() || source.isEmpty() || source.size() > 20) invalid("考察方向应为非空数组，最多20项");
        ArrayNode topics = ((ObjectNode) proposed).arrayNode();
        Set<String> names = new HashSet<>();
        String oldTopic = previous.path("topic").asText("");
        String nextTopic = proposed.path("topic").asText("");
        String signal = repeatedAnswer ? "NO_PROGRESS" : proposed.path("answerSignal").asText();
        String quality = repeatedAnswer ? "WEAK" : proposed.path("assessmentQuality").asText();
        boolean exhausted = false;
        boolean firstEvidence = false;
        for (JsonNode item : source) {
            String name = item.path("name").asText("").trim();
            if (name.isBlank() || name.length() > 80 || !names.add(name)) invalid("方向名称为空、重复或过长");
            // 不接受模型自行填写的次数，避免把下一道尚未作答的问题算作已考察。
            ObjectNode topic = topics.addObject().put("name", name);
            int count = established ? item.path("answers").asInt("DISCUSSED".equals(item.path("status").asText()) ? 1 : 0) : 0;
            int stalled = established ? item.path("stalled").asInt(0) : 0;
            boolean closed = established && item.path("closed").asBoolean(false);
            if (name.equals(oldTopic)) {
                count++;
                firstEvidence = count == 1;
                stalled = "NEW_INFO".equals(signal) ? 0 : stalled + 1;
                exhausted = stalled >= 2;
                closed = closed || exhausted || !name.equals(nextTopic);
            }
            topic.put("answers", count).put("stalled", stalled).put("closed", closed)
                    .put("status", count > 0 ? "DISCUSSED" : "PENDING");
        }
        if (!names.contains(nextTopic)) invalid("下一题 topic 必须使用本场已确定的方向名称");
        boolean covered = true;
        boolean allClosed = true;
        for (JsonNode topic : topics) {
            covered &= topic.path("answers").asInt() > 0;
            allClosed &= topic.path("closed").asBoolean();
        }
        String action = proposed.path("action").asText();
        // 除明显薄弱的首答外，至少用第二道问题验证后再判断该方向。
        if (firstEvidence && !"WEAK".equals(quality) && !oldTopic.equals(nextTopic)) {
            invalid("本方向只有一道回答，请先在当前方向再问一道简短验证题后再切换");
        }
        // 连续无进展且已覆盖所有方向时可提前收束，无须为了凑题数继续追问。
        if (covered && (allClosed || answered >= 24 && !"NEW_INFO".equals(signal))) action = "SUGGEST_FINISH";
        if ("SUGGEST_FINISH".equals(action) && !covered) invalid("尚有未讨论方向，应先切换到待讨论方向");
        if ("SUGGEST_FINISH".equals(action) && answered < 15 && "NEW_INFO".equals(signal)
                && !"SUGGEST_FINISH".equals(previous.path("action").asText())) {
            invalid("回答仍在提供切题的新信息，尚不足15次，请在当前方向继续有价值的考察，避免过早结束");
        }
        if (!"SUGGEST_FINISH".equals(action)) {
            if (exhausted && oldTopic.equals(nextTopic)) invalid("本方向连续两次没有新信息，必须换到其他方向");
            for (JsonNode topic : topics) {
                if (nextTopic.equals(topic.path("name").asText()) && topic.path("closed").asBoolean()) {
                    invalid("该方向已收束，请选择尚未收束的方向");
                }
            }
        }
        ObjectNode result = (ObjectNode) proposed;
        result.put("action", action).put("answerSignal", signal).put("assessmentQuality", quality);
        result.set("topics", topics);
        return result;
    }

    private static void invalid(String reason) {
        throw new IllegalStateException("面试计划校验失败：" + reason);
    }
}
