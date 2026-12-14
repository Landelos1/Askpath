package com.askpath.interview;

import com.askpath.interview.service.InterviewReportTasks;
import com.askpath.interview.service.InterviewService;
import com.askpath.knowledge.KnowledgeService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.session.config.SessionProperties;
import com.askpath.session.service.GuestSessionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 使用已提交的虚构数据和真实后台线程验证异步边界；结束后删除本测试数据并核对原记录摘要。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfSystemProperty(named = "askpath.integration", matches = "true")
class AsyncReportIntegrationTest {
    @Autowired InterviewService interviews;
    @Autowired InterviewReportTasks tasks;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired GuestSessionService sessions;
    @Autowired SessionProperties sessionProperties;
    @Autowired ObjectMapper json;
    @Autowired Environment environment;
    @MockitoSpyBean ResumeAiClient ai;
    @MockitoBean KnowledgeService knowledge;
    private final List<Long> guests = new ArrayList<>();
    private final List<CountDownLatch> releases = new ArrayList<>();
    private Map<String, Object> baseline;

    @BeforeEach
    void prepare() throws Exception {
        baseline = snapshot();
        doAnswer(call -> report(call.getArgument(0), 80)).when(ai).generateJson(anyString());
    }

    @AfterEach
    void restore() throws Exception {
        releases.forEach(CountDownLatch::countDown);
        awaitIdle();
        transactions.executeWithoutResult(status -> {
            for (long guest : guests) {
                jdbc.update("DELETE FROM interview_message WHERE interview_id IN (SELECT id FROM interview WHERE guest_id=?)", guest);
                jdbc.update("DELETE FROM interview WHERE guest_id=?", guest);
                jdbc.update("DELETE FROM resume WHERE guest_id=?", guest);
                jdbc.update("DELETE FROM guest_session WHERE id=?", guest);
            }
        });
        assertEquals(baseline, snapshot(), "测试前后原有业务数据必须一致");
    }

    @Test
    void httpReturnsBeforeModelAndDuplicateFinishOnlyGeneratesOnce() throws Exception {
        Fixture f = fixture();
        CountDownLatch entered = new CountDownLatch(1), release = release();
        doAnswer(call -> {
            assertTrue(Thread.currentThread().getName().startsWith("interview-report-"));
            entered.countDown(); assertTrue(release.await(15, TimeUnit.SECONDS));
            return report(call.getArgument(0), 80);
        }).when(ai).generateJson(anyString());
        long started = System.nanoTime();
        var accepted = http(f, "POST", "/finish");
        assertEquals("REPORT_GENERATING", accepted.path("status").asText());
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3), "结束接口不应等待模型");
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        try (ExecutorService callers = Executors.newFixedThreadPool(8)) {
            List<Future<Map<String, Object>>> requests = new ArrayList<>();
            for (int n = 0; n < 20; n++) requests.add(callers.submit(() -> interviews.finish(f.guest(), f.id())));
            for (var result : requests) assertEquals("REPORT_GENERATING", result.get(5, TimeUnit.SECONDS).get("status"));
        }
        verify(ai, times(1)).generateJson(anyString());
        assertThrows(IllegalArgumentException.class, () -> interviews.answer(f.guest(), f.id(), "不能再作答"));
        assertThrows(IllegalArgumentException.class, () -> interviews.finish(-1L, f.id()));
        assertThrows(IllegalArgumentException.class, () -> interviews.detail(-1L, f.id()));
        assertEquals("REPORT_GENERATING", http(f, "GET", "").path("status").asText());
        release.countDown(); awaitStatus(f, "FINISHED");
        assertTrue(http(f, "GET", "").path("report").path("overallScore").isNull());
        assertEquals(1, http(f, "GET", "").path("report").path("insufficientDimensions").size());
        assertEquals(5, ((List<?>) interviews.detail(f.guest(), f.id()).get("messages")).size());
    }

    @Test
    void failureKeepsAnswersAndRetryIsIdempotent() throws Exception {
        Fixture f = fixture();
        doThrow(new IllegalStateException("上游敏感响应不应出现在接口中")).when(ai).generateJson(anyString());
        interviews.finish(f.guest(), f.id()); awaitStatus(f, "REPORT_FAILED");
        var failed = http(f, "GET", "");
        assertFalse(failed.toString().contains("上游敏感"));
        assertTrue(failed.path("report").isNull());
        assertEquals(2, failed.path("answered").asInt());
        doAnswer(call -> report(call.getArgument(0), 90)).when(ai).generateJson(anyString());
        interviews.finish(f.guest(), f.id()); awaitStatus(f, "FINISHED");
        assertEquals("FINISHED", interviews.finish(f.guest(), f.id()).get("status"));
        verify(ai, times(2)).generateJson(anyString());
    }

    @Test
    void timedOutOldWorkerCannotOverwriteRetriedReport() throws Exception {
        Fixture f = fixture();
        CountDownLatch entered = new CountDownLatch(1), release = release();
        AtomicInteger calls = new AtomicInteger();
        doAnswer(call -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown(); assertTrue(release.await(15, TimeUnit.SECONDS));
                return report(call.getArgument(0), 80);
            }
            return report(call.getArgument(0), 95);
        }).when(ai).generateJson(anyString());
        interviews.finish(f.guest(), f.id()); assertTrue(entered.await(3, TimeUnit.SECONDS));
        jdbc.update("UPDATE interview SET updated_at=DATE_SUB(NOW(), INTERVAL 6 MINUTE) WHERE id=?", f.id());
        interviews.recoverInterruptedReports(); awaitStatus(f, "REPORT_FAILED");
        interviews.finish(f.guest(), f.id()); awaitStatus(f, "FINISHED");
        release.countDown(); awaitIdle();
        assertTrue(((JsonNode) interviews.detail(f.guest(), f.id()).get("report")).path("overallScore").isNull());
    }

    @Test
    void fullThreadPoolPersistsFailureAndAllowsRetry() throws Exception {
        Fixture first = fixture(), second = fixture(), rejected = fixture();
        CountDownLatch entered = new CountDownLatch(2), release = release();
        doAnswer(call -> {
            entered.countDown(); assertTrue(release.await(15, TimeUnit.SECONDS));
            return report(call.getArgument(0), 80);
        }).when(ai).generateJson(anyString());
        interviews.finish(first.guest(), first.id()); interviews.finish(second.guest(), second.id());
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        assertEquals("REPORT_FAILED", interviews.finish(rejected.guest(), rejected.id()).get("status"));
        assertEquals("REPORT_FAILED", http(rejected, "GET", "").path("status").asText(), "拒绝状态必须已提交");
        release.countDown(); awaitIdle();
        interviews.finish(rejected.guest(), rejected.id()); awaitStatus(rejected, "FINISHED");
        verify(ai, times(3)).generateJson(anyString());
    }

    @Test
    void dispatchWaitsForCommitAndRollbackDoesNotStartWorker() throws Exception {
        Fixture f = fixture();
        transactions.executeWithoutResult(status -> {
            assertEquals("REPORT_GENERATING", interviews.finish(f.guest(), f.id()).get("status"));
            verify(ai, never()).generateJson(anyString());
            status.setRollbackOnly();
        });
        assertEquals("IN_PROGRESS", interviews.detail(f.guest(), f.id()).get("status"));
        transactions.executeWithoutResult(status -> {
            interviews.finish(f.guest(), f.id());
            verify(ai, never()).generateJson(anyString());
        });
        awaitStatus(f, "FINISHED"); verify(ai, times(1)).generateJson(anyString());
    }

    @Test
    void interruptedPersistedTaskBecomesRetryable() throws Exception {
        Fixture f = fixture();
        jdbc.update("UPDATE interview SET status='REPORT_GENERATING',updated_at=DATE_SUB(NOW(), INTERVAL 6 MINUTE) WHERE id=?", f.id());
        interviews.recoverInterruptedReports(); awaitStatus(f, "REPORT_FAILED");
        interviews.finish(f.guest(), f.id()); awaitStatus(f, "FINISHED");
    }

    @Test
    @EnabledIfSystemProperty(named = "askpath.async.live", matches = "true")
    void realModelGeneratesReportInBackground() throws Exception {
        Fixture f = fixture();
        doCallRealMethod().when(ai).generateJson(anyString());
        long started = System.nanoTime();
        var accepted = http(f, "POST", "/finish");
        long acceptedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(Set.of("REPORT_GENERATING", "FINISHED").contains(accepted.path("status").asText()));
        awaitCondition(() -> !"REPORT_GENERATING".equals(interviews.detail(f.guest(), f.id()).get("status")), Duration.ofMinutes(4));
        var completed = http(f, "GET", "");
        assertEquals("FINISHED", completed.path("status").asText());
        assertEquals(1, completed.path("report").path("assessments").size());
        System.out.printf("async_live acceptedMs=%d completedMs=%d score=%s%n", acceptedMs,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), completed.path("report").path("overallScore").asText("insufficient evidence"));
    }

    private Fixture fixture() {
        var guest = sessions.resolve(null); guests.add(guest.id());
        return transactions.execute(status -> {
            jdbc.update("INSERT INTO resume (guest_id,file_name,raw_text,profile_json,confirmed) VALUES (?,'async-test.txt','虚构资料','{}',1)", guest.id());
            long resume = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            long job = jdbc.queryForObject("SELECT id FROM job WHERE enabled=1 ORDER BY id LIMIT 1", Long.class);
            long id = ((Number) interviews.start(guest.id(), resume, job).get("id")).longValue();
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?, 'USER', '我是虚构候选人，做过购票练习项目。'),(?, 'INTERVIEWER','Lua原子性是否覆盖MySQL事务？'),(?, 'PROGRESS','{\"topic\":\"项目实践\"}'),(?, 'USER','不能，Lua只保证Redis脚本内操作原子执行，MySQL需要自己的事务和失败补偿。'),(?, 'INTERVIEWER','这道题未作答，不应被评分。')", id, id, id, id, id);
            jdbc.update("UPDATE interview SET version=2 WHERE id=?", id);
            return new Fixture(guest.id(), id, guest.token());
        });
    }

    private JsonNode report(String prompt, int score) {
        var history = json.readTree(prompt.substring(prompt.indexOf("；问答：") + 4, prompt.indexOf("。只返回 JSON 对象")));
        var assessments = json.createArrayNode();
        for (var question : history) if (question.path("scored").asBoolean()) {
            assessments.addObject().put("answerIndex", question.path("answerIndex").asInt()).put("verdict", "CORRECT")
                    .put("score", score).put("reason", "正确区分了Redis和MySQL的事务边界").put("quote", question.path("answer").asText());
        }
        return json.valueToTree(Map.of("assessments", assessments, "strengths", List.of("原子性边界清楚"), "improvements", List.of("可拓展补偿设计")));
    }

    private JsonNode http(Fixture f, String method, String suffix) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + environment.getRequiredProperty("local.server.port") + "/api/interviews/" + f.id() + suffix))
                .header("Cookie", sessionProperties.getCookieName() + "=" + f.token()).timeout(Duration.ofSeconds(10))
                .method(method, HttpRequest.BodyPublishers.noBody()).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return json.readTree(response.body());
    }

    private CountDownLatch release() { var latch = new CountDownLatch(1); releases.add(latch); return latch; }
    private void awaitStatus(Fixture f, String expected) throws Exception {
        awaitCondition(() -> expected.equals(interviews.detail(f.guest(), f.id()).get("status")), Duration.ofSeconds(10));
    }
    private void awaitIdle() throws Exception {
        var executor = (ThreadPoolTaskExecutor) ReflectionTestUtils.getField(tasks, "executor");
        awaitCondition(() -> executor.getActiveCount() == 0, Duration.ofSeconds(15));
    }
    private void awaitCondition(BooleanSupplier condition, Duration timeout) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean(), "等待异步状态超时");
    }
    private Map<String, Object> snapshot() throws Exception {
        Map<String, Object> state = new LinkedHashMap<>();
        for (String table : List.of("guest_session", "resume", "interview", "interview_message", "resume_advice_message", "job")) {
            var rows = jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id");
            state.put(table, Map.of("count", rows.size(), "sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(rows).getBytes(StandardCharsets.UTF_8)))));
        }
        return state;
    }
    private record Fixture(long guest, long id, String token) { }
}
