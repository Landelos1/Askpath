package com.askpath.interview.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 校验逐题评分；同一方向至少两道回答才形成维度分并参与综合分。 */
final class InterviewReport {
    private static final Map<String, int[]> BANDS = Map.of("CORRECT", new int[]{80, 100},
            "PARTIAL", new int[]{30, 79}, "INCORRECT", new int[]{0, 29},
            "UNKNOWN", new int[]{0, 0}, "OFF_TOPIC", new int[]{0, 0});

    /** 题号、所属方向和是否计分由后端固定，模型只能评价实际回答。 */
    static void validateAndScore(JsonNode report, List<Map<String, Object>> questions) {
        JsonNode assessments = report.path("assessments");
        if (!report.isObject() || !assessments.isArray()
                || !textArray(report.path("strengths")) || !textArray(report.path("improvements"))) invalid("报告结构无效");
        List<Map<String, Object>> scored = questions.stream().filter(q -> Boolean.TRUE.equals(q.get("scored"))).toList();
        if (assessments.size() != scored.size()) invalid("必须逐题评价全部计分回答，不得遗漏或增加题目");
        if (scored.isEmpty()) {
            finishWithoutEvidence((ObjectNode) report);
            return;
        }

        Set<Integer> indices = new HashSet<>();
        Map<String, List<JsonNode>> groups = new LinkedHashMap<>();
        for (Map<String, Object> question : scored) {
            int index = ((Number) question.get("answerIndex")).intValue();
            JsonNode assessment = null;
            for (JsonNode candidate : assessments) {
                if (candidate.path("answerIndex").isIntegralNumber() && candidate.path("answerIndex").canConvertToInt()
                        && candidate.path("answerIndex").asInt() == index) {
                    if (!indices.add(index)) invalid("题号重复");
                    assessment = candidate;
                }
            }
            if (assessment == null) invalid("缺少题号" + index + "的评价");
            int[] band = BANDS.get(assessment.path("verdict").asText());
            JsonNode score = assessment.path("score");
            if (band == null || !score.isIntegralNumber() || !score.canConvertToInt()
                    || score.asInt() < band[0] || score.asInt() > band[1] || !text(assessment.path("reason"))) invalid("逐题结论与分数区间不一致");
            if (!text(assessment.path("quote")) || !question.get("answer").toString().contains(assessment.path("quote").asText())) {
                invalid("第" + index + "题引用不是该用户回答的连续原文");
            }
            String dimension = question.get("dimension").toString();
            ((ObjectNode) assessment).put("dimension", dimension);
            if (question.containsKey("question")) ((ObjectNode) assessment).put("question", question.get("question").toString());
            groups.computeIfAbsent(dimension, ignored -> new ArrayList<>()).add(assessment);
        }

        ObjectNode result = (ObjectNode) report;
        ArrayNode dimensions = result.arrayNode();
        ArrayNode insufficient = result.arrayNode();
        int sum = 0;
        for (var group : groups.entrySet()) {
            List<JsonNode> evidence = group.getValue();
            if (evidence.size() < 2) {
                ObjectNode item = insufficient.addObject().put("name", group.getKey()).put("answerCount", evidence.size())
                        .put("reason", "该方向目前只有1道已答题，不纳入能力维度分和综合分；至少需要两道回答综合判断。");
                addEvidence(item.putArray("evidence"), evidence);
                continue;
            }
            int score = (int) Math.round(evidence.stream().mapToInt(a -> a.path("score").asInt()).average().orElseThrow());
            ObjectNode dimension = dimensions.addObject().put("name", group.getKey()).put("score", score)
                    .put("weight", 1).put("answerCount", evidence.size());
            addEvidence(dimension.putArray("evidence"), evidence);
            dimension.put("reason", "基于本方向" + evidence.size() + "道已答题等权计算，具体结论见逐题评价。");
            sum += score;
        }
        result.set("dimensions", dimensions);
        result.set("insufficientDimensions", insufficient);
        if (dimensions.isEmpty()) result.putNull("overallScore");
        else result.put("overallScore", Math.round((float) sum / dimensions.size()));
        result.put("scoreMethod", "question-v2：方向内至少两道回答才计分，方向内题目等权、合格方向等权");
        result.put("summary", summary(scored.size(), assessments, dimensions.size(), insufficient.size()));
    }

    private static void finishWithoutEvidence(ObjectNode report) {
        report.set("dimensions", report.arrayNode());
        report.set("insufficientDimensions", report.arrayNode());
        report.putNull("overallScore");
        report.put("scoreMethod", "question-v2：方向内至少两道回答才计分，方向内题目等权、合格方向等权");
        report.put("summary", "本次仅完成自我介绍，未进入能力问答，因此未形成能力评分。");
    }

    private static void addEvidence(ArrayNode target, List<JsonNode> assessments) {
        for (JsonNode assessment : assessments) {
            target.addObject().put("answerIndex", assessment.path("answerIndex").asInt())
                    .put("quote", assessment.path("quote").asText());
        }
    }

    private static String summary(int answered, JsonNode assessments, int dimensions, int insufficient) {
        String[] verdicts = {"CORRECT", "PARTIAL", "INCORRECT", "UNKNOWN", "OFF_TOPIC"};
        String[] labels = {"正确完整", "部分正确", "核心错误", "未答出", "偏离问题"};
        List<String> counts = new ArrayList<>();
        for (int n = 0; n < verdicts.length; n++) {
            int count = 0;
            for (JsonNode assessment : assessments) if (verdicts[n].equals(assessment.path("verdict").asText())) count++;
            if (count > 0) counts.add(labels[n] + count + "题");
        }
        if (dimensions == 0) return "本次评价" + answered + "道已答题（" + String.join("、", counts)
                + "），但没有方向达到两道回答，未形成能力评分。";
        return "本次评价" + answered + "道已答题：" + String.join("、", counts) + "。"
                + (insufficient > 0 ? insufficient + "个方向证据不足，未计入评分。" : "")
                + "结果仅代表本次练习，未考察方向不作推断。";
    }

    private static boolean text(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank();
    }

    private static boolean textArray(JsonNode node) {
        if (!node.isArray()) return false;
        for (JsonNode item : node) if (!text(item)) return false;
        return true;
    }

    private static void invalid(String reason) {
        throw new IllegalStateException("模型报告校验失败：" + reason + "，请重试");
    }
}
