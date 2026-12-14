package com.askpath.interview;

import com.askpath.interview.service.InterviewService;
import com.askpath.knowledge.KnowledgeService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.session.service.GuestSessionService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.InetSocketAddress;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * 可选的真实模型对照：固定历史三轮交替测试，完整面试单独观察。
 * 仅在测试代理中统一生成参数、记录用量；业务代码及默认模型不变，虚构业务写入全部回滚。
 */
@SpringBootTest(properties = {"app.knowledge.enabled=true", "app.knowledge.import=false",
        "spring.main.web-application-type=none"})
@Transactional
@EnabledIfSystemProperty(named = "askpath.comparison", matches = "true")
class ModelComparisonIntegrationTest extends ReportTestSupport {
    @Autowired InterviewService interviews;
    @Autowired GuestSessionService sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired Environment environment;
    @MockitoBean ResumeAiClient ai;
    @MockitoSpyBean KnowledgeService knowledge;

    private final Path output = Path.of("target/model-comparison/formal");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final List<Map<String, Object>> calls = new ArrayList<>();
    private final List<Map<String, Object>> results = new ArrayList<>();
    private final Map<String, Object> metadata = new LinkedHashMap<>();
    private final Map<String, List<Map<String, String>>> references = new LinkedHashMap<>();
    private final Map<String, String> frozenPrompts = new LinkedHashMap<>();
    private final List<Long> guests = new ArrayList<>();
    private final List<Long> interviewIds = new ArrayList<>();
    private Map<String, Object> baseline;
    private volatile Provider provider;
    private volatile Map<String, Object> operation;
    private int attempt;

    private record Provider(String model, String baseUrl, String key) {}
    private record Fixture(long guest, long interview) {}
    private record Scenario(String id, String job, String profile, List<String> questions,
                            List<String> answers, String nextAnswer) {}

    @BeforeTransaction
    void snapshotBefore() throws Exception {
        assertFalse(Files.exists(output.resolve("raw.json")), "保留旧结果，请先归档，不覆盖正式记录");
        baseline = snapshot();
        metadata.put("startedAt", Instant.now().toString());
        metadata.put("javaVersion", System.getProperty("java.version"));
        metadata.put("knowledgeSha256", sha(Files.readString(Path.of("src/main/resources/knowledge/initial.json"))));
        metadata.put("serviceSha256", sha(Files.readString(Path.of("src/main/java/com/askpath/interview/service/InterviewService.java"))));
        metadata.put("testSha256", sha(Files.readString(Path.of("src/test/java/com/askpath/interview/ModelComparisonIntegrationTest.java"))));
        metadata.put("controls", Map.of("temperature", 0.2, "max_tokens", 4096, "stream", false,
                "response_format", "json_object", "qwen_enable_thinking", false,
                "deepseek_thinking", "disabled", "concurrency", 1));
        metadata.put("baseline", baseline);
    }

    @Test
    void compareFixedHistoriesThenAdaptiveJourneys() throws Exception {
        Provider deepseek = new Provider("deepseek-chat", "https://api.deepseek.com",
                environment.getRequiredProperty("askpath.ai.api-key"));
        Provider qwen = new Provider("qwen-plus", "https://dashscope.aliyuncs.com/compatible-mode/v1",
                environment.getRequiredProperty("askpath.ai.vision-api-key"));
        assertFalse(deepseek.key().isBlank());
        assertFalse(qwen.key().isBlank());
        List<Scenario> scenarios = scenarios();
        metadata.put("scenarios", scenarios);
        // 首次真实检索后冻结结果，避免两模型或不同轮次因召回波动看到不同参考资料。
        doAnswer(invocation -> {
            String key = invocation.getArgument(0) + "|" + invocation.getArgument(1);
            if (!references.containsKey(key)) {
                @SuppressWarnings("unchecked")
                List<Map<String, String>> found = (List<Map<String, String>>) invocation.callRealMethod();
                references.put(key, found);
            }
            return references.get(key);
        }).when(knowledge).search(anyString(), anyString());

        HttpServer proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        proxy.createContext("/chat/completions", exchange -> {
            long start = System.nanoTime();
            Map<String, Object> record = new LinkedHashMap<>(operation);
            record.put("attempt", ++attempt);
            record.put("model", provider.model());
            record.put("startedAt", Instant.now().toString());
            int status = 502;
            byte[] responseBytes;
            try {
                ObjectNode request = (ObjectNode) json.readTree(exchange.getRequestBody().readAllBytes());
                request.put("temperature", 0.2).put("max_tokens", 4096).put("stream", false);
                if (provider.model().equals("qwen-plus")) request.put("enable_thinking", false);
                else request.set("thinking", json.valueToTree(Map.of("type", "disabled")));
                record.put("request", request);
                record.put("requestSha256", sha(json.writeValueAsString(request)));
                HttpRequest upstream = HttpRequest.newBuilder(URI.create(provider.baseUrl() + "/chat/completions"))
                        .timeout(Duration.ofSeconds(85)).header("Authorization", "Bearer " + provider.key())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(request))).build();
                HttpResponse<String> response = http.send(upstream, HttpResponse.BodyHandlers.ofString());
                status = response.statusCode();
                // 不记录鉴权头；异常响应也先移除密钥，避免服务商错误信息意外回显。
                String safe = response.body().replace(deepseek.key(), "[redacted]").replace(qwen.key(), "[redacted]");
                responseBytes = safe.getBytes(StandardCharsets.UTF_8);
                record.put("response", json.readTree(safe));
            } catch (Exception e) {
                record.put("failure", e.getClass().getSimpleName());
                responseBytes = "{\"error\":\"comparison_upstream_failure\"}".getBytes(StandardCharsets.UTF_8);
            }
            record.put("status", status);
            record.put("elapsedMs", (System.nanoTime() - start) / 1_000_000);
            synchronized (calls) { calls.add(record); }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, responseBytes.length);
            exchange.getResponseBody().write(responseBytes);
            exchange.close();
        });
        proxy.start();
        String localUrl = "http://127.0.0.1:" + proxy.getAddress().getPort();
        when(ai.generateJson(anyString())).thenAnswer(invocation -> {
            String prompt = invocation.getArgument(0);
            if ("fixed".equals(operation.get("phase")) && attempt == 0) {
                String previous = frozenPrompts.putIfAbsent(operation.get("scenario").toString(), prompt);
                if (previous != null) assertEquals(previous, prompt, "同场景首轮提示词必须逐字一致");
            }
            // 复用生产客户端的请求、JSON 解析；本地代理只选服务商、统一参数和记录原始响应。
            return new ResumeAiClient(json, localUrl, "test-local", provider.model(), localUrl, "test-local", "unused")
                    .generateJson(prompt);
        });
        try {
            for (int round = 1; round <= 3; round++) {
                for (int n = 0; n < scenarios.size(); n++) {
                    List<Provider> order = (round + n) % 2 == 0 ? List.of(qwen, deepseek) : List.of(deepseek, qwen);
                    for (Provider selected : order) runFixed(scenarios.get(n), selected, round);
                }
            }
            // 自适应问题会分叉，单独记录；不混入相同输入的三轮统计。
            for (Provider selected : List.of(deepseek, qwen)) runJourney(selected);
        } finally {
            proxy.stop(0);
            metadata.put("finishedAt", Instant.now().toString());
            metadata.put("frozenPromptSha256", frozenPrompts.entrySet().stream()
                    .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> sha(e.getValue()))));
            save();
        }
        assertTrue(results.stream().allMatch(row -> Boolean.TRUE.equals(row.get("success"))), "有失败场景，见正式原始记录");
    }

    private void runFixed(Scenario scenario, Provider selected, int round) throws Exception {
        provider = selected;
        Fixture fixture = fixture(scenario.job(), scenario.profile());
        seed(fixture, scenario.questions(), scenario.answers());
        operation = Map.of("phase", "fixed", "scenario", scenario.id(), "round", round,
                "operation", scenario.nextAnswer() == null ? "report" : "answer");
        capture(fixture, () -> scenario.nextAnswer() == null
                ? interviews.finish(fixture.guest(), fixture.interview())
                : interviews.answer(fixture.guest(), fixture.interview(), scenario.nextAnswer()));
    }

    private void runJourney(Provider selected) throws Exception {
        provider = selected;
        Fixture fixture = fixture("Java 后端开发", PROFILE);
        JsonNode presets;
        try (var input = getClass().getResourceAsStream("/interview/quality-answers.json")) { presets = json.readTree(input); }
        for (int n = 1; n <= 30; n++) {
            JsonNode messages = json.valueToTree(interviews.detail(fixture.guest(), fixture.interview()).get("messages"));
            String question = messages.get(messages.size() - 1).path("content").asText();
            String answer = n == 1 ? INTRO : "不清楚，这个问题目前回答不上来，先换个方向吧。";
            if (n > 1) for (JsonNode preset : presets) {
                if (java.util.regex.Pattern.compile(preset.path("pattern").asText(), java.util.regex.Pattern.CASE_INSENSITIVE)
                        .matcher(question).find()) { answer = preset.path("answer").asText(); break; }
            }
            String fixedAnswer = answer;
            operation = Map.of("phase", "journey", "scenario", "java-two-projects", "round", n, "operation", "answer");
            boolean success = capture(fixture, () -> interviews.answer(fixture.guest(), fixture.interview(), fixedAnswer));
            if (!success || Boolean.TRUE.equals(interviews.detail(fixture.guest(), fixture.interview()).get("suggestFinish"))) break;
        }
        operation = Map.of("phase", "journey", "scenario", "java-two-projects", "round", 0, "operation", "report");
        capture(fixture, () -> interviews.finish(fixture.guest(), fixture.interview()));
    }

    /** 每个场景失败也留下记录并继续；服务自身的最多一次修复保留，测试不额外重试。 */
    private boolean capture(Fixture fixture, java.util.function.Supplier<Map<String, Object>> action) throws Exception {
        attempt = 0;
        long start = System.nanoTime();
        Map<String, Object> result = new LinkedHashMap<>(operation);
        result.put("model", provider.model());
        try {
            Map<String, Object> detail = new LinkedHashMap<>(action.get());
            detail.remove("id"); detail.remove("resumeId"); detail.remove("jobId");
            result.put("detail", detail);
            result.put("success", true);
        } catch (RuntimeException e) {
            result.put("success", false);
            result.put("failure", e.getClass().getSimpleName());
        }
        result.put("elapsedMs", (System.nanoTime() - start) / 1_000_000);
        result.put("attempts", attempt);
        results.add(result);
        save();
        System.out.printf("comparison phase=%s model=%s scenario=%s round=%s success=%s attempts=%d elapsedMs=%s%n",
                operation.get("phase"), provider.model(), operation.get("scenario"), operation.get("round"),
                result.get("success"), attempt, result.get("elapsedMs"));
        return Boolean.TRUE.equals(result.get("success"));
    }

    private Fixture fixture(String jobName, String profile) {
        long guest = sessions.resolve(null).id();
        guests.add(guest);
        jdbc.update("INSERT INTO resume (guest_id,file_name,raw_text,profile_json,confirmed) VALUES (?,?,?,?,1)",
                guest, "fictional-model-comparison.txt", "正式模型对照虚构材料", profile);
        long resume = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long job = jdbc.queryForObject("SELECT id FROM job WHERE name=? AND enabled=1", Long.class, jobName);
        long id = ((Number) interviews.start(guest, resume, job).get("id")).longValue();
        interviewIds.add(id);
        return new Fixture(guest, id);
    }

    private void seed(Fixture fixture, List<String> questions, List<String> answers) {
        assertEquals(answers.size() + 1, questions.size());
        jdbc.update("DELETE FROM interview_message WHERE interview_id=?", fixture.interview());
        for (int n = 0; n < questions.size(); n++) {
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'INTERVIEWER',?)", fixture.interview(), questions.get(n));
            if (n < answers.size()) jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'USER',?)", fixture.interview(), answers.get(n));
        }
        jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'PROGRESS',?)", fixture.interview(),
                json.writeValueAsString(Map.of("action", "FOLLOW_UP", "question", questions.getLast(), "topics", List.of(
                        Map.of("name", "岗位基础与项目实践", "status", "DISCUSSED"),
                        Map.of("name", "其他项目与实践", "status", "PENDING")))));
    }

    private List<Scenario> scenarios() {
        List<Scenario> cases = new ArrayList<>();
        for (int n : List.of(0, 1)) cases.add(new Scenario("java-followup-wrong-" + n, "Java 后端开发", PROFILE,
                List.of(QUESTIONS.get(n)), List.of(), BAD.get(n)));
        cases.add(new Scenario("java-repeated-unknown", "Java 后端开发", PROFILE,
                List.of("星票中如何确认数据库锁竞争？", "有看过锁等待指标吗？", "具体看过哪些阻塞事务？"),
                List.of("没看过，不清楚。", "这个细节不会。"), "不知道，没有做过这方面诊断。"));
        cases.add(new Scenario("java-off-topic", "Java 后端开发", PROFILE,
                List.of("如何对账区分正在建单中的预占与真正需要补偿的漏单？"), List.of(), GOOD.get(2)));
        for (String kind : List.of("correct", "partial", "incorrect", "unknown", "introduction")) {
            List<String> questions = new ArrayList<>(QUESTIONS);
            questions.add("请设计尚未考察的 Kubernetes 调度系统。");
            List<String> answers = switch (kind) {
                case "correct" -> GOOD;
                case "partial" -> List.of(GOOD.getFirst(), "不知道。", "不清楚。", "没做过，不知道。");
                case "incorrect" -> BAD;
                default -> List.of("不知道。", "不会。", "不清楚。", "没有做过，不知道。");
            };
            if (kind.equals("introduction")) {
                questions = List.of("你好，请结合目标岗位和简历，先做一个简短的自我介绍。", "请解释 JVM 垃圾回收。");
                answers = List.of(INTRO);
            }
            cases.add(new Scenario("java-report-" + kind, "Java 后端开发", PROFILE, questions, answers, null));
        }
        for (var role : roleCases()) {
            String profile = json.writeValueAsString(Map.of("name", "虚构岗位测试候选人", "education", "计算机本科",
                    "projects", List.of(Map.of("name", "测试练习项目", "description", role.project())),
                    "skills", List.of(role.job()), "other", "所有资料均为自动测试虚构"));
            for (String kind : List.of("correct", "incorrect")) cases.add(new Scenario(role.key() + "-followup-" + kind,
                    role.job(), profile, List.of(role.questions().getFirst()), List.of(),
                    (kind.equals("correct") ? role.good() : role.bad()).getFirst()));
            for (String kind : List.of("correct", "partial", "incorrect")) {
                List<String> questions = new ArrayList<>(role.questions());
                questions.add("请介绍尚未讨论的系统部署经历。");
                List<String> answers = switch (kind) {
                    case "correct" -> role.good();
                    case "partial" -> List.of(role.good().getFirst(), "这个细节不清楚。", "没做过，不知道。");
                    default -> role.bad();
                };
                cases.add(new Scenario(role.key() + "-report-" + kind, role.job(), profile, questions, answers, null));
            }
        }
        return cases;
    }

    @AfterTransaction
    void verifyRollback() throws Exception {
        for (long guest : guests) for (String table : List.of("resume", "interview"))
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE guest_id=?", Integer.class, guest));
        for (long guest : guests) assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM guest_session WHERE id=?", Integer.class, guest));
        for (long id : interviewIds) assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM interview_message WHERE interview_id=?", Integer.class, id));
        Map<String, Object> after = snapshot();
        metadata.put("afterRollback", after);
        metadata.put("rollbackVerified", baseline.equals(after));
        metadata.put("fictionalGuests", guests.size());
        save();
        assertEquals(baseline, after, "原有业务记录与知识向量应保持不变（不比较自增序列）");
    }

    /** 只保存摘要，不导出真实用户内容；核对全部现有业务记录和向量内容。 */
    private Map<String, Object> snapshot() throws Exception {
        Map<String, Object> state = new LinkedHashMap<>();
        for (String table : List.of("guest_session", "resume", "interview", "interview_message", "resume_advice_message", "job")) {
            var rows = jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id");
            state.put(table, Map.of("count", rows.size(), "sha256", sha(json.writeValueAsString(rows))));
        }
        String qdrant = environment.getRequiredProperty("app.knowledge.qdrant-url");
        String collection = environment.getRequiredProperty("app.knowledge.collection");
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(qdrant + "/collections/" + collection + "/points/scroll"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"limit\":1000,\"with_payload\":true,\"with_vector\":true}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        JsonNode points = json.readTree(response.body()).path("result");
        assertTrue(points.path("next_page_offset").isNull(), "本测试快照需要一次取完所有向量");
        state.put("qdrant", Map.of("count", points.path("points").size(), "sha256", sha(json.writeValueAsString(points.path("points")))));
        return state;
    }

    private void save() throws Exception {
        Files.createDirectories(output);
        Files.writeString(output.resolve("raw.json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(
                Map.of("metadata", metadata, "results", results, "calls", calls, "references", references)));
    }

    private static String sha(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
