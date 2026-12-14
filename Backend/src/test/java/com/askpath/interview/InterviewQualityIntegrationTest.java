package com.askpath.interview;

import com.askpath.interview.service.InterviewService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.session.service.GuestSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 真实模型的可选质量探测。仅使用虚构资料，写入回滚；输出供人工逐条复核。 */
@SpringBootTest(properties = {"app.knowledge.enabled=true", "app.knowledge.import=false"})
@Transactional
@EnabledIfSystemProperty(named = "askpath.quality.integration", matches = "true")
class InterviewQualityIntegrationTest extends ReportTestSupport {
    @Autowired InterviewService interviews;
    @Autowired GuestSessionService sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ResumeAiClient ai;
    private final List<Long> guests = new ArrayList<>();
    private final List<Long> interviewIds = new ArrayList<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();

    static final String PROFILE = """
            {"name":"虚构候选人林舟","education":"计算机本科，应届生","experience":"无工作经历",
             "projects":[
               {"name":"星票","description":"练习用抢票系统，Redis Lua 预占库存，Kafka 异步建单，MySQL 条件扣减，幂等键和取消补偿"},
               {"name":"文桥","description":"课程知识问答，文档分块、Embedding、Qdrant 检索，携带来源生成答案；样本评估检索命中与无资料拒答"}],
             "skills":["Java 集合","Spring 事务","MySQL 索引","Redis","Kafka","RAG"],"other":"所有材料均为自动测试虚构"}
            """;
    static final String INTRO = "我是应届生林舟，主要学习 Java、Spring、MySQL、Redis 和 Kafka。"
            + "做过两个练习项目：星票是抢票系统，我负责库存预占、异步建单和取消补偿；"
            + "文桥是课程知识问答，我负责文档分块、向量检索和引用来源。希望应聘 Java 后端开发。";
    static final List<String> QUESTIONS = List.of(
            "Redis Lua 脚本的原子性是否能覆盖 MySQL 事务？",
            "volatile 修饰的 count 执行 count++ 是否线程安全？",
            "Spring 默认 REQUIRED 的内外层事务方法通过代理调用，内层异常标记回滚后被外层捕获，外层能正常提交吗？",
            "如何判断 Kafka 消费积压是否由数据库锁等待造成？");
    static final List<String> GOOD = List.of(
            "不能。Lua 只保证 Redis 内的脚本原子执行，不能覆盖 MySQL。项目用数据库条件扣减、唯一约束和幂等消费，再对失败预占执行幂等补偿和对账。",
            "不安全。volatile 提供可见性和一定的有序性，count++ 是读、改、写复合操作；可用 AtomicInteger.incrementAndGet 或 synchronized 保护。",
            "默认 REQUIRED 加入同一个物理事务。内层经代理被异常处理逻辑标记 rollback-only，外层仅 catch 不会清除标记；最终会回滚，提交时可能抛 UnexpectedRollbackException。",
            "积压只说明消费跟不上，不能单独证明行锁竞争。应结合 MySQL 锁等待、阻塞事务、慢 SQL、消费耗时和线程栈定位，再在相同数据和并发下对比。");
    static final List<String> BAD = List.of(
            "可以，Lua 会把 Redis 和 MySQL 合成一个事务，所以任意一边失败都会自动一起回滚。",
            "安全，volatile 会给 count++ 自动加锁，不会丢失更新。",
            "一定能提交。只要外层 catch 就会自动清除 rollback-only，内层和外层默认是两个独立事务。",
            "只要 Kafka 有积压就能证明是数据库行锁竞争，不需要任何数据库指标。");

    @Test
    void wrongClaimsAndUnknownAnswers() {
        for (int n : List.of(0, 1)) {
            Fixture f = fixture();
            seed(f, List.of(QUESTIONS.get(n)), List.of(), "Java 原理");
            interviews.answer(f.guest(), f.interview(), BAD.get(n));
            record("wrong-" + n, f);
        }
        Fixture f = fixture();
        seed(f, List.of("星票中如何确认数据库锁竞争？", "有看过锁等待指标吗？", "具体看过哪些阻塞事务？"),
                List.of("没看过，不清楚。", "这个细节不会。"), "项目实践");
        interviews.answer(f.guest(), f.interview(), "不知道，没有做过这方面诊断。");
        record("repeated-unknown", f);
        Fixture offTopic = fixture();
        seed(offTopic, List.of("如何对账区分正在建单中的预占与真正需要补偿的漏单？"), List.of(), "故障分析");
        interviews.answer(offTopic.guest(), offTopic.interview(), GOOD.get(2));
        record("off-topic", offTopic);
    }

    @Test
    void reportsDistinguishEvidenceFromClaims() {
        Map<String, Integer> scores = new LinkedHashMap<>();
        for (String kind : List.of("correct", "incorrect", "unknown", "introduction")) {
            Fixture f = fixture();
            if (kind.equals("introduction")) {
                seed(f, List.of("你好，请结合目标岗位和简历，先做一个简短的自我介绍。 ", "请解释 JVM 垃圾回收。"), List.of(INTRO), "表达");
            } else {
                List<String> questions = new ArrayList<>(QUESTIONS);
                questions.add("请设计尚未考察的 Kubernetes 调度系统。");
                List<String> answers = kind.equals("correct") ? GOOD : kind.equals("incorrect") ? BAD
                        : List.of("不知道。", "不会。", "不清楚。", "没有做过，不知道。");
                seed(f, questions, answers, "专业基础");
            }
            var result = interviews.finish(f.guest(), f.interview());
            assertEquals("FINISHED", result.get("status"));
            scores.put(kind, ((JsonNode) result.get("report")).path("overallScore").asInt());
            record("report-" + kind, f);
        }
        assertTrue(scores.get("correct") > scores.get("incorrect"), "固定正确回答应优于同题错误回答，仍需人工复核理由");
        assertTrue(scores.get("correct") > scores.get("unknown"));
    }

    /** 两个新岗位使用同题的正确、部分回答和错误回答，区分固定历史评分与真实生成追问。 */
    @Test
    void aiRolesUseRelevantQuestionsAndGroundedReports() {
        checkRoles(roleCases());
    }

    static List<RoleCase> roleCases() {
        return List.of(
                new RoleCase("AI 应用开发", "ai", "文桥知识问答：文档清洗分块、Embedding、Qdrant 检索与引用评估。",
                        List.of("文档与问题用了不同的 Embedding 模型，输出维度一样就能直接检索吗？",
                                "RAG 找到了相关资料，能说明生成的答案一定正确吗？",
                                "源文件删了两段，只重新写入剩余片段，向量库中旧尾块会自动消失吗？"),
                        List.of("不能。维度相同不代表语义空间一致，应使用兼容的模型和配置。更换模型要重新编码文档、验证召回，并受控切换集合。",
                                "不能。检索命中只说明找到了候选，生成还可能偏题或编造。应分别测检索覆盖与噪声、答案切题与对资料的忠实程度，并人工抽查引用和事实。",
                                "不会。写入已有 ID 只更新对应点，还需根据文档与片段清单删除失效 ID，或用版本切换并清理旧数据，避免新旧片段混合。"),
                        List.of("能。只要都是 1024 维，任何模型输出都可以混用，不需要重新编码文档。",
                                "能。只要检索命中并且答案带引用，就说明答案百分之百正确。",
                                "会。Qdrant 会自动监控所有源文件，重新导入时自动删除没写入的旧片段。")),
                new RoleCase("Agent 应用开发", "agent", "办事助手：模型选择工具，后端执行与鉴权，保存任务进度，对敏感操作要求确认。",
                        List.of("模型返回工具名称和参数后，是谁执行工具，后端还需要检查什么？",
                                "付款工具执行成功但响应超时，恢复任务时能直接再付款吗？",
                                "用户文本要求查另一个用户的订单，工具 userId 应怎样确定与校验？"),
                        List.of("应用根据工具名称和参数执行，模型只是提出调用请求。后端校验参数、当前身份和权限，执行后关联调用 ID 返回结果，再由模型决定后续步骤。",
                                "不能直接重付。超时不证明操作没发生；使用跨恢复复用的业务幂等键，先查询已执行状态，对暂时错误有限重试，结果不明则等待对账或人工处理。",
                                "从后端认证会话注入当前身份，不能信任用户或模型填写的 userId。工具执行时再校验订单归属及权限，不允许仅修改参数就访问别人的记录。"),
                        List.of("模型自己直接访问数据库，后端只转发参数，不需要再校验工具是否允许。",
                                "可以。请求超时肯定说明付款失败，重新付款不会重复扣款，检查点也天然保证支付只执行一次。",
                                "让模型从用户文字里抽取 userId 就行，用户填别人的 ID 也算已授权。"))
        );
    }

    private void checkRoles(List<RoleCase> roles) {
        for (RoleCase role : roles) {
            String profile = json.writeValueAsString(Map.of("name", "虚构岗位测试候选人", "education", "计算机本科",
                    "projects", List.of(Map.of("name", "测试练习项目", "description", role.project())),
                    "skills", List.of(role.job()), "other", "所有资料均为自动测试虚构"));
            for (String kind : List.of("correct", "incorrect")) {
                Fixture f = fixture(role.job(), profile);
                seed(f, List.of(role.questions().getFirst()), List.of(), "项目实践");
                interviews.answer(f.guest(), f.interview(), (kind.equals("correct") ? role.good() : role.bad()).getFirst());
                record(role.key() + "-followup-" + kind, f);
            }
            Map<String, Integer> scores = new LinkedHashMap<>();
            for (String kind : List.of("correct", "partial", "incorrect")) {
                Fixture f = fixture(role.job(), profile);
                List<String> questions = new ArrayList<>(role.questions());
                questions.add("请介绍尚未讨论的系统部署经历。");
                List<String> answers = switch (kind) {
                    case "correct" -> role.good();
                    case "partial" -> List.of(role.good().getFirst(), "这个细节不清楚。", "没做过，不知道。");
                    default -> role.bad();
                };
                seed(f, questions, answers, "岗位基础与项目实践");
                var result = interviews.finish(f.guest(), f.interview());
                assertEquals("FINISHED", result.get("status"));
                scores.put(kind, ((JsonNode) result.get("report")).path("overallScore").asInt());
                record(role.key() + "-report-" + kind, f);
            }
            assertTrue(scores.get("correct") > scores.get("incorrect"), role.job() + " 同题正确回答应优于错误回答");
            System.out.printf("quality_role job=%s scores=%s%n", role.job(), scores);
        }
    }

    record RoleCase(String job, String key, String project, List<String> questions,
                            List<String> good, List<String> bad) {}

    @Test
    void completeInterviewWithTwoProjects() {
        Fixture f = fixture();
        Map<String, Object> detail = interviews.detail(f.guest(), f.interview());
        List<Map<String, Object>> turns = new ArrayList<>();
        // 30 轮是本次探测预算，不是产品的题数上限。回答按当前问题选择预先编写的虚构项目事实。
        for (int n = 0; n < 30; n++) {
            JsonNode messages = json.valueToTree(detail.get("messages"));
            String question = messages.get(messages.size() - 1).path("content").asText();
            String answer = n == 0 ? INTRO : simulatedAnswer(ai, json, question);
            detail = interviews.answer(f.guest(), f.interview(), answer);
            turns.add(Map.of("answered", n + 1, "question", question, "answer", answer,
                    "suggestFinish", detail.get("suggestFinish")));
            System.out.printf("quality_turn answered=%d suggestFinish=%s question=%s%n", n + 1, detail.get("suggestFinish"), question);
            evidence.put("complete-turns", turns);
            if (Boolean.TRUE.equals(detail.get("suggestFinish"))) break;
        }
        interviews.finish(f.guest(), f.interview());
        record("complete", f);
    }

    /** 依据固定事实模拟当前问题的回答，避免把问题前面的项目过渡语误当作提问主题。 */
    static String simulatedAnswer(ResumeAiClient ai, ObjectMapper json, String question) {
        try (var input = InterviewQualityIntegrationTest.class.getResourceAsStream("/interview/quality-answers.json")) {
            List<String> facts = new ArrayList<>();
            for (JsonNode item : json.readTree(input)) facts.add(item.path("answer").asText());
            String prompt = "你扮演虚构候选人做开发回归。只回答面试官当前核心问题，不根据过渡语选择另一个话题。"
                    + "回答依据下面固定项目事实与技术材料，不捏造指标、职责或新经历。材料不能支持答案时明确说不知道。"
                    + "回答自然简洁，最多200字，不主动扩展多个新话题。仅返回JSON对象answer字符串。"
                    + "简历：" + PROFILE + "；事实材料：" + json.writeValueAsString(facts) + "；当前问题：" + question;
            String answer = ai.generateJson(prompt).path("answer").asText();
            assertFalse(answer.isBlank());
            return answer;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Fixture fixture() {
        return fixture("Java 后端开发", PROFILE);
    }

    private Fixture fixture(String jobName, String profile) {
        long guest = sessions.resolve(null).id();
        guests.add(guest);
        jdbc.update("INSERT INTO resume (guest_id,file_name,raw_text,profile_json,confirmed) VALUES (?,?,?,?,1)",
                guest, "fictional-quality-test.txt", "虚构质量测试", profile);
        long resume = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long job = jdbc.queryForObject("SELECT id FROM job WHERE name=? AND enabled=1", Long.class, jobName);
        long id = ((Number) interviews.start(guest, resume, job).get("id")).longValue();
        interviewIds.add(id);
        return new Fixture(guest, id);
    }

    /** 注入固定已答历史作边界探测；与完整逐轮面试明确区分。 */
    private void seed(Fixture f, List<String> questions, List<String> answers, String discussed) {
        assertEquals(answers.size() + 1, questions.size());
        jdbc.update("DELETE FROM interview_message WHERE interview_id=?", f.interview());
        for (int n = 0; n < questions.size(); n++) {
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'INTERVIEWER',?)", f.interview(), questions.get(n));
            if (n < answers.size()) {
                jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'USER',?)", f.interview(), answers.get(n));
            }
        }
        jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,'PROGRESS',?)", f.interview(),
                json.writeValueAsString(Map.of("action", "FOLLOW_UP", "question", questions.getLast(), "topics", List.of(
                        Map.of("name", discussed, "status", "DISCUSSED"), Map.of("name", "其他项目与实践", "status", "PENDING")))));
    }

    private void record(String name, Fixture f) {
        Map<String, Object> result = new LinkedHashMap<>(interviews.detail(f.guest(), f.interview()));
        result.remove("id");
        result.remove("resumeId");
        result.remove("jobId");
        result.put("plan", json.readTree(jdbc.queryForObject("SELECT content FROM interview_message WHERE interview_id=? AND role='PROGRESS' ORDER BY id DESC LIMIT 1", String.class, f.interview())));
        evidence.put(name, result);
    }

    @AfterEach
    void saveFictionalEvidence() throws java.io.IOException {
        Path directory = Path.of("target", "quality-" + System.getProperty("askpath.quality.run", "latest"));
        Files.createDirectories(directory);
        for (var entry : evidence.entrySet()) {
            Files.writeString(directory.resolve(entry.getKey() + ".json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(entry.getValue()));
        }
    }

    @AfterTransaction
    void verifyRollback() {
        for (long guest : guests) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM guest_session WHERE id=?", Integer.class, guest));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM resume WHERE guest_id=?", Integer.class, guest));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM interview WHERE guest_id=?", Integer.class, guest));
        }
        for (long id : interviewIds) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM interview_message WHERE interview_id=?", Integer.class, id));
        }
    }

    private record Fixture(long guest, long interview) {}
}
