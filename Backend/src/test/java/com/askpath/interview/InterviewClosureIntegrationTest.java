package com.askpath.interview;

import com.askpath.interview.service.InterviewService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.session.service.GuestSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.askpath.interview.InterviewQualityIntegrationTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** DeepSeek节奏和评分专项回归：固定问答与真实逐轮面试分开记录，所有虚构写入回滚。 */
@SpringBootTest(properties = {"app.knowledge.enabled=true", "app.knowledge.import=false"})
@Transactional
@EnabledIfSystemProperty(named = "askpath.closure.integration", matches = "true")
class InterviewClosureIntegrationTest extends ReportTestSupport {
    @Autowired InterviewService interviews;
    @Autowired GuestSessionService sessions;
    @Autowired ResumeAiClient ai;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired Environment environment;
    private final Path output = Path.of("target", "closure-" + System.getProperty("askpath.closure.run", "latest"));
    private final Map<String, Object> metadata = new LinkedHashMap<>();
    private final List<Map<String, Object>> results = new ArrayList<>();
    private Map<String, Object> baseline;

    @BeforeTransaction
    void snapshotBefore() throws Exception {
        assertFalse(Files.exists(output.resolve("raw.json")), "请使用新的run名称，避免覆盖原始证据");
        baseline = snapshot();
        metadata.put("startedAt", Instant.now().toString());
        metadata.put("model", environment.getRequiredProperty("app.ai.model"));
        Map<String, String> sources = new LinkedHashMap<>();
        for (String file : List.of("InterviewService.java", "InterviewPace.java", "InterviewReport.java")) {
            sources.put(file, sha(Files.readString(Path.of("src/main/java/com/askpath/interview/service", file))));
        }
        metadata.put("sourceSha256", sources);
        metadata.put("fixtureSha256", sha(Files.readString(Path.of("src/test/resources/interview/quality-answers.json"))));
        metadata.put("baseline", baseline);
        metadata.put("fixture", "InterviewQualityIntegrationTest的固定虚构问答；正常旅程由模型依据固定事实材料模拟回答");
    }

    @Test
    void fixedRubricAndThreeJourneys() throws Exception {
        for (int round = 1; round <= 2; round++) {
            for (String kind : List.of("correct", "partial", "incorrect", "unknown")) {
                var answers = switch (kind) {
                    case "correct" -> GOOD;
                    case "partial" -> List.of(GOOD.getFirst(), "我不知道这道题的答案。", "我不知道这道题的答案。", "我不知道这道题的答案。");
                    case "incorrect" -> BAD;
                    default -> List.of("我不知道这道题的答案。", "我不知道这道题的答案。", "我不知道这道题的答案。", "我不知道这道题的答案。");
                };
                fixedReport("java-" + kind + "-" + round, "Java 后端开发", PROFILE, QUESTIONS, answers, kind);
            }
        }
        for (var role : roleCases()) {
            String profile = json.writeValueAsString(Map.of("name", "虚构岗位候选人", "projects", List.of(role.project()), "skills", List.of(role.job())));
            fixedReport(role.key() + "-correct", role.job(), profile, role.questions(), role.good(), "correct");
            fixedReport(role.key() + "-incorrect", role.job(), profile, role.questions(), role.bad(), "incorrect");
        }
        journey("normal");
        journey("unknown");
        journey("off-topic");
        assertTrue(results.stream().allMatch(r -> Boolean.TRUE.equals(r.get("success"))), "有失败场景，请检查raw.json");
    }

    private void fixedReport(String name, String job, String profile, List<String> questions, List<String> answers, String kind) throws Exception {
        Fixture fixture = fixture(job, profile);
        jdbc.update("DELETE FROM interview_message WHERE interview_id=?", fixture.interview());
        for (int n = 0; n < questions.size(); n++) {
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'INTERVIEWER',?),(?,'USER',?)",
                    fixture.interview(), questions.get(n), fixture.interview(), answers.get(n));
        }
        // 未答题不得参与报告。
        jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'INTERVIEWER',?)", fixture.interview(), "请讲解尚未考察的Kubernetes调度。");
        capture(name, fixture, () -> {
            var report = (JsonNode) interviews.finish(fixture.guest(), fixture.interview()).get("report");
            int score = report.path("overallScore").asInt();
            if (kind.equals("correct")) assertTrue(score >= 80, "固定正确回答应为较高评价");
            if (kind.equals("incorrect")) assertTrue(score <= 29, "不能用额外表达分抬高核心错误的分数");
            if (kind.equals("unknown")) assertEquals(0, score);
            assertEquals(answers.size(), report.path("assessments").size());
        });
    }

    private void journey(String kind) throws Exception {
        Fixture fixture = fixture("Java 后端开发", PROFILE);
        List<Map<String, Object>> turns = new ArrayList<>();
        capture("journey-" + kind, fixture, () -> {
            var detail = interviews.detail(fixture.guest(), fixture.interview());
            for (int n = 1; n <= 32; n++) {
                JsonNode messages = json.valueToTree(detail.get("messages"));
                String question = messages.get(messages.size() - 1).path("content").asText();
                long responderStart = System.nanoTime();
                String answer = n == 1 ? INTRO : switch (kind) {
                    case "unknown" -> "我不知道这道题的答案，这方面还没有掌握。";
                    case "off-topic" -> "我今天午饭吃了面条，和你问的面试问题无关。";
                    default -> simulatedAnswer(ai, json, question);
                };
                long responderMs = (System.nanoTime() - responderStart) / 1_000_000;
                long start = System.nanoTime();
                detail = interviews.answer(fixture.guest(), fixture.interview(), answer);
                JsonNode plan = plan(fixture.interview());
                turns.add(Map.of("answered", n, "question", question, "answer", answer, "plan", plan,
                        "suggestFinish", detail.get("suggestFinish"), "answerMs", (System.nanoTime() - start) / 1_000_000, "responderMs", responderMs));
                System.out.printf("closure kind=%s answered=%d topic=%s signal=%s suggestFinish=%s%n", kind, n,
                        plan.path("topic").asText(), plan.path("answerSignal").asText(), detail.get("suggestFinish"));
                if (Boolean.TRUE.equals(detail.get("suggestFinish"))) break;
            }
            assertTrue(Boolean.TRUE.equals(detail.get("suggestFinish")), "32轮观察预算内应有结束建议");
            if (kind.equals("normal")) assertTrue(turns.size() >= 15, "持续有效回答时不应过早收束");
            if (!kind.equals("normal")) assertTrue(turns.size() <= 17, "最多8个方向各两次无进展后应收束");
            interviews.finish(fixture.guest(), fixture.interview());
            results.getLast().put("turns", turns);
        });
        results.getLast().put("turns", turns);
        save();
    }

    private void capture(String name, Fixture fixture, Runnable operation) throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        results.add(result);
        result.put("scenario", name);
        long start = System.nanoTime();
        try {
            operation.run();
            result.put("success", true);
        } catch (RuntimeException | AssertionError e) {
            result.put("success", false);
            result.put("failure", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        result.put("elapsedMs", (System.nanoTime() - start) / 1_000_000);
        Map<String, Object> detail = new LinkedHashMap<>(interviews.detail(fixture.guest(), fixture.interview()));
        detail.remove("id"); detail.remove("resumeId"); detail.remove("jobId");
        result.put("detail", detail);
        System.out.printf("closure scenario=%s success=%s elapsedMs=%s%n", name, result.get("success"), result.get("elapsedMs"));
        save();
    }

    private Fixture fixture(String job, String profile) {
        long guest = sessions.resolve(null).id();
        jdbc.update("INSERT INTO resume (guest_id,file_name,raw_text,profile_json,confirmed) VALUES (?,?,?,?,1)",
                guest, "fictional-closure-test.txt", "虚构专项回归材料", profile);
        long resume = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long jobId = jdbc.queryForObject("SELECT id FROM job WHERE name=? AND enabled=1", Long.class, job);
        return new Fixture(guest, ((Number) interviews.start(guest, resume, jobId).get("id")).longValue());
    }

    private JsonNode plan(long interview) {
        return json.readTree(jdbc.queryForObject("SELECT content FROM interview_message WHERE interview_id=? AND role='PROGRESS' ORDER BY id DESC LIMIT 1", String.class, interview));
    }

    @AfterEach
    void save() throws Exception {
        Files.createDirectories(output);
        Files.writeString(output.resolve("raw.json"), json.writerWithDefaultPrettyPrinter()
                .writeValueAsString(Map.of("metadata", metadata, "results", results)));
    }

    @AfterTransaction
    void verifyRollback() throws Exception {
        Map<String, Object> after = snapshot();
        metadata.put("afterRollback", after);
        metadata.put("rollbackVerified", baseline.equals(after));
        metadata.put("finishedAt", Instant.now().toString());
        save();
        assertEquals(baseline, after, "原有业务记录和知识向量应保持不变，不比较自增序列");
    }

    /** 只保存现有记录摘要，不把真实用户简历或回答写入测试报告。 */
    private Map<String, Object> snapshot() throws Exception {
        Map<String, Object> state = new LinkedHashMap<>();
        for (String table : List.of("guest_session", "resume", "interview", "interview_message", "resume_advice_message", "job")) {
            var rows = jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id");
            state.put(table, Map.of("count", rows.size(), "sha256", sha(json.writeValueAsString(rows))));
        }
        String url = environment.getRequiredProperty("app.knowledge.qdrant-url");
        String collection = environment.getRequiredProperty("app.knowledge.collection");
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url + "/collections/" + collection + "/points/scroll"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"limit\":1000,\"with_payload\":true,\"with_vector\":true}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        JsonNode points = json.readTree(response.body()).path("result");
        assertTrue(points.path("next_page_offset").isNull());
        state.put("qdrant", Map.of("count", points.path("points").size(), "sha256", sha(json.writeValueAsString(points.path("points")))));
        return state;
    }

    private static String sha(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record Fixture(long guest, long interview) { }
}
