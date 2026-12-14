package com.askpath.interview.service;

import com.askpath.knowledge.KnowledgeService;
import com.askpath.resume.entity.Resume;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.resume.service.ResumeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** 模型提出面试建议，后端校验并管理面试状态。 */
@Service
public class InterviewService {
    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);
    private static final String INTRODUCTION_QUESTION = "你好，请结合目标岗位和简历，先做一个简短的自我介绍。";
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ResumeService resumes;
    private final ResumeAiClient ai;
    private final ObjectMapper json;
    private final KnowledgeService knowledge;
    private final InterviewReportTasks reportTasks;

    public InterviewService(JdbcTemplate jdbc, TransactionTemplate transactions, ResumeService resumes,
                            ResumeAiClient ai, ObjectMapper json, KnowledgeService knowledge, InterviewReportTasks reportTasks) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.resumes = resumes;
        this.ai = ai;
        this.json = json;
        this.knowledge = knowledge;
        this.reportTasks = reportTasks;
    }

    /** 根据确认后的简历和启用岗位创建面试，先请用户自我介绍。 */
    public Map<String, Object> start(Long guestId, long resumeId, long jobId) {
        Resume resume = resumes.findOwned(guestId, resumeId);
        if (!Integer.valueOf(1).equals(resume.getConfirmed())) throw new IllegalArgumentException("请先确认简历信息");
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM job WHERE id=? AND enabled=1", Integer.class, jobId);
        if (count == null || count == 0) throw new IllegalArgumentException("岗位不存在或已停用");
        Long id = transactions.execute(status -> {
            jdbc.update("INSERT INTO interview (guest_id,resume_id,job_id) VALUES (?,?,?)", guestId, resumeId, jobId);
            Long createdId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,?,?)",
                    createdId, "INTERVIEWER", INTRODUCTION_QUESTION);
            return createdId;
        });
        return detail(guestId, id);
    }

    /** 提交回答并生成下一题。并发提交时用版本号确保只有一次写入。 */
    public Map<String, Object> answer(Long guestId, long id, String answer) {
        return answer(guestId, id, answer, null);
    }

    /** 页面携带题目版本，防止刷新或多标签页把旧回答提交到新问题。 */
    public Map<String, Object> answer(Long guestId, long id, String answer, Integer expectedVersion) {
        if (answer == null || answer.isBlank() || answer.length() > 5000) throw new IllegalArgumentException("回答不能为空且不能超过 5000 字");
        try (InterviewTiming timing = new InterviewTiming("answer", id)) {
            Map<String, Object> current = timing.measure("databaseRead", () -> owned(guestId, id));
            checkInProgress(current);
            if (expectedVersion != null && expectedVersion.intValue() != ((Number) current.get("version")).intValue()) {
                throw new IllegalStateException("面试进度已更新，请刷新后回答当前问题");
            }
            List<Map<String, Object>> history = timing.measure("databaseRead", () -> messages(id));
            JsonNode previousPlan = timing.measure("databaseRead", () -> latestPlan(id));
            int answered = (int) history.stream().filter(row -> "USER".equals(row.get("role"))).count() + 1;
            Resume resume = timing.measure("databaseRead", () -> resumes.findOwned(guestId, ((Number) current.get("resume_id")).longValue()));
            String job = timing.measure("databaseRead", () -> jdbc.queryForObject("SELECT name FROM job WHERE id=?", String.class, current.get("job_id")));
            String lastQuestion = history.isEmpty() ? "" : history.getLast().get("content").toString();
            // 岗位只作元数据过滤，避免每次向量查询都被相同岗位名称稀释。
            List<Map<String, String>> references = timing.measure("knowledge", () -> knowledge.search(job, lastQuestion + " " + answer));
            String prompt = """
                    你是一名真实、友善的面试官，根据岗位、简历和历史问答安排面试。规则：
                    1. 首次拟定3至8个宽泛方向，涵盖项目或实践、专业基础、综合分析。有多个相关项目时分别设方向。
                       上一轮已有方向时保持名称和数量不变，不能为追问另加新方向；先覆盖PENDING方向。
                    2. answerSignal仅判断最新回答：有新的切题信息NEW_INFO；重复且没有推进NO_PROGRESS；
                       明确不知道UNKNOWN；回答另一件事OFF_TOPIC。回答有错但切题也可能是NEW_INFO，不代表正确。
                       assessmentQuality单独判断内容质量，只能为STRONG、ADEQUATE、WEAK；明显错误、明确不会或偏题才判WEAK，依据正确性和完整度，不能依据回答长短或表达自信。
                       看完整历史识别换说法的重复回答，不得只因回答较长就认为有新信息。
                    3. topic是下一题所属方向，必须逐字使用本场topics中的name。closed=true的方向已经收束，不再重开。
                       answers、stalled和status由后端维护，DISCUSSED只表示已问已答，不代表正确或掌握。
                    4. 形成一个考察方向的能力判断，至少结合该方向两道已答题；不能凭一道答错题或答对题就判定整项能力。
                       首答无论多好，都至少再问一道简短的边界或应用验证题；首答明显错误、不会或偏题时，可换方向，
                       该方向因证据不足不计入能力维度分和综合分。项目问题可围绕核心链路、关键机制、失败边界和取舍追问。
                       方向内的不同问题应考查不同关键点；连续两次UNKNOWN、OFF_TOPIC或NO_PROGRESS必须换方向。
                       不要反复要求同一证据；切换后不要再绕回已收束的问题。仍有切题的新细节时允许继续深入。
                    5. action 为FOLLOW_UP、NEXT_TOPIC、SUGGEST_FINISH之一。覆盖主要方向后结合信息量主动建议结束。
                       正常面试约20至30次回答；仍有新信息时至少完成15次，连续不会或偏题可更早收束，不需要凑题数。
                       所有方向都已讨论且没有值得继续的新信息时建议结束，不能因为回答不正确就认为从未考察。
                       建议不自动结束，用户仍可继续；建议结束时也给一道简短的补充问题。
                    6. 每题都要自然承接上一轮：先用一句简短、具体的过渡回应候选人刚才说的内容，再提出一个核心问题。
                       切换考察方向时说明为什么从刚才的话题转到新方向；过渡要引用实际回答中的信息，不能只说“好的，我们聊下一个”，
                       不能空泛夸奖或重复总结整段答案。追问同一方向时也要承接刚才回答，并明确指出还想确认的一个细节。
                       question由过渡句和一个问题组成，过渡简短，不表扬、不打分、不暗示已掌握。
                       不把猜测当正确，不虚构职责、上线规模或简历经历，不刻意刁难，不提前给完整答案。
                    只返回JSON：action、answerSignal、assessmentQuality、topic、question为字符串，topics为含name的数组。
                    """
                    + "岗位：" + job + "；简历：" + resume.getProfileJson()
                    + "；上一轮计划：" + json.writeValueAsString(previousPlan) + "；已回答次数：" + answered
                    + "；历史问答：" + json.writeValueAsString(history) + "；最新回答：" + answer
                    + "；可参考的岗位资料：" + json.writeValueAsString(references) + "。资料仅供参考，不能替代用户的实际回答。";
            JsonNode result = timing.measure("model", () -> ai.generateJson(prompt));
            // 只对重复长段回答兜底；“不能”等相同短答可能是在正确回答不同问题。
            boolean repeatedAnswer = answer.trim().length() >= 80 && history.stream().anyMatch(row -> "USER".equals(row.get("role"))
                    && answer.trim().equals(row.get("content").toString().trim()));
            try {
                result = InterviewPace.advance(result, previousPlan, answered, repeatedAnswer);
            } catch (IllegalStateException e) {
                // 格式或节奏不合规时只修正一次；仍无效则保留原进度，不保存半轮问答。
                result = timing.measure("model", () -> ai.generateJson(prompt + "。上次计划未通过：" + e.getMessage()
                        + "。请修正后返回完整计划，优先覆盖待讨论方向；本方向高质量回答不足两题时继续做一道简短验证；已全部覆盖时可建议结束。"));
                result = InterviewPace.advance(result, previousPlan, answered, repeatedAnswer);
            }
            String question = result.path("question").asText();
            String progress = json.writeValueAsString(result);

            // 模型调用完成后才开始事务；版本变更说明期间已有其他请求提交。
            timing.measure("databaseWrite", () -> transactions.execute(status -> {
                updateVersion(guestId, id, ((Number) current.get("version")).intValue());
                jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,?,?),(?,?,?),(?,?,?)",
                        id, "USER", answer.trim(), id, "INTERVIEWER", question, id, "PROGRESS", progress);
                return null;
            }));
            Map<String, Object> response = timing.measure("responseRead", () -> detail(guestId, id));
            timing.complete();
            return response;
        }
    }

    /** 先结束问答并提交后台任务；重复结束或重试请求不会重复生成。 */
    public Map<String, Object> finish(Long guestId, long id) {
        transactions.executeWithoutResult(transaction -> {
            // 仅在这段短事务中锁行，串行确认结束状态，不把模型调用放进锁内。
            Map<String, Object> current = owned(guestId, id, true);
            String status = current.get("status").toString();
            if ("FINISHED".equals(status) || "REPORT_GENERATING".equals(status)) return;
            if (!"IN_PROGRESS".equals(status) && !"REPORT_FAILED".equals(status)) {
                throw new IllegalArgumentException("当前面试状态不能生成报告");
            }
            Integer answers = jdbc.queryForObject("SELECT COUNT(*) FROM interview_message WHERE interview_id=? AND role='USER'", Integer.class, id);
            if (answers == null || answers == 0) throw new IllegalArgumentException("请先完成至少一次回答");
            int version = ((Number) current.get("version")).intValue();
            int changed = jdbc.update("UPDATE interview SET status='REPORT_GENERATING',version=version+1 WHERE id=? AND guest_id=? AND status=? AND version=?",
                    id, guestId, status, version);
            if (changed == 1) reportTasks.submit(() -> generateReport(guestId, id, version + 1), () -> failReport(guestId, id, version + 1));
            // 并发结束若已被另一个请求受理，直接返回最新状态；不再调度同一份报告。
        });
        return detail(guestId, id);
    }

    /** 工作线程只使用数据库中已确认的身份和问答，不依赖请求线程的上下文。 */
    private void generateReport(Long guestId, long id, int version) {
        try (InterviewTiming timing = new InterviewTiming("report", id)) {
            Map<String, Object> current = timing.measure("databaseRead", () -> owned(guestId, id));
            if (!"REPORT_GENERATING".equals(current.get("status")) || ((Number) current.get("version")).intValue() != version) return;
            List<Map<String, Object>> history = timing.measure("databaseRead", () -> messages(id));
            if (history.stream().noneMatch(row -> "USER".equals(row.get("role")))) throw new IllegalArgumentException("请先完成至少一次回答");
            // 每轮回答后都会生成下一题；结束时排除这道未作答的问题，避免模型据此评分。
            if ("INTERVIEWER".equals(history.getLast().get("role"))) history = history.subList(0, history.size() - 1);
            List<Map<String, Object>> reportHistory = timing.measure("databaseRead", () -> reportQuestions(id));
            String job = timing.measure("databaseRead", () -> jdbc.queryForObject("SELECT name FROM job WHERE id=?", String.class, current.get("job_id")));
            String prompt = """
                    请根据已作答的面试问答生成客观报告，评分表示本次回答对题目要求的达成程度，不代表岗位整体能力。
                    规则：
                    1. 只评价实际回答，不得虚构经历或把提问、推测视为回答证据；未考察的方向在总结中说明证据不足，不给分。
                       同一能力方向至少有两道已答题才可形成维度分并参与综合分。只有一道回答的方向列入insufficientDimensions，明确说明样本不足，不能把本题分数当成能力分。
                    2. 每题只按该问题明确要求的内容判断正确与遗漏。简洁但正确完整的回答应得到较高评价；
                       不得用未问到的底层原理、其他机制或知识广度作为扣分理由，扩展学习建议与实际缺点应区分。
                    3. 仅评价scored=true的题目，逐题且不重不漏。dimension由后端按提问时的考察方向固定，不另设表达维度加分。
                       自我介绍不作为能力评分；不能因声称熟悉而给技术分。单题可以给出本题评价，但不得推断该方向整体能力。
                    4. 每题verdict与score遵循同一量表：CORRECT正确完整80至100；PARTIAL部分正确30至79；
                       INCORRECT核心错误0至29；UNKNOWN明确不知道0；OFF_TOPIC答非所问0。
                       简单且完全答对同样可得高分，不因题目简单扣分；错误但说得流畅不能获得内容分。
                       不知道只表示该题没有展示掌握，不据此断言整体能力不足；技术判断不确定时在理由中说明。
                    5. reason说明该题明确问到的要求、实际回答与结论，不把未问到的扩展内容当作缺点。
                    6. 每题附answerIndex和quote，使用输入的题号，quote是该题用户回答的连续原文，不能引用面试官问题。
                       引用存在不等于技术正确，仍需判断是否切题和正确；不改写、拼接或使用省略号替代原文。
                    7. 改进建议区分本题不足和扩展学习，不把未问到的实现细节当作已证实的缺点，不编造实践背景。
                    8. strengths 只列有依据的正向表现，不把武断或错误回答当作优点；没有可确认亮点时允许空数组。
                    9. 逐题结论与建议保持一致，建议补充前检查回答是否已经说明，不重复要求已答内容。
                       不生成summary、overallScore、dimensions或insufficientDimensions，这些由后端汇总。
                    岗位：%s；问答：%s。只返回 JSON 对象：assessments为逐题数组，每项含answerIndex、verdict、
                    score（整数）、非空reason、quote；strengths和improvements为字符串数组。
                    """.formatted(job, json.writeValueAsString(reportHistory));
            JsonNode report;
            if (reportHistory.stream().noneMatch(question -> Boolean.TRUE.equals(question.get("scored")))) {
                report = json.createObjectNode().set("assessments", json.createArrayNode());
                ((ObjectNode) report).set("strengths", json.createArrayNode());
                ((ObjectNode) report).set("improvements", json.createArrayNode());
                InterviewReport.validateAndScore(report, reportHistory);
            } else {
                report = timing.measure("model", () -> ai.generateJson(prompt));
                try {
                    InterviewReport.validateAndScore(report, reportHistory);
                } catch (IllegalStateException e) {
                    // 引用或格式无效时仅修正一次，失败后保留全部问答供用户重试。
                    String repairPrompt = prompt + "上次校验未通过：" + e.getMessage()
                            + "。下面是待修正的上次报告，请依据编号问答修正并返回完整报告：" + json.writeValueAsString(report);
                    report = timing.measure("model", () -> ai.generateJson(repairPrompt));
                    InterviewReport.validateAndScore(report, reportHistory);
                }
            }
            String savedReport = json.writeValueAsString(report);
            timing.measure("databaseWrite", () -> transactions.execute(status -> {
                // 超时或重试会推进版本；旧任务即使稍后完成，也不能覆盖新结果。
                jdbc.update("UPDATE interview SET status='FINISHED',report_json=?,version=version+1 WHERE id=? AND guest_id=? AND status='REPORT_GENERATING' AND version=?",
                        savedReport, id, guestId, version);
                return null;
            }));
            timing.complete();
        } catch (RuntimeException e) {
            // 日志仅记录异常类型；不把上游响应、简历或 API Key 写入日志和失败提示。
            log.warn("interview_report_failed interview={} type={}", id, e.getClass().getSimpleName());
            failReport(guestId, id, version);
        }
    }

    private void failReport(Long guestId, long id, int version) {
        jdbc.update("UPDATE interview SET status='REPORT_FAILED',version=version+1 WHERE id=? AND guest_id=? AND status='REPORT_GENERATING' AND version=?", id, guestId, version);
    }

    /** 模型每次最多等待90秒、最多两次调用；5分钟仍未完成视为中断，允许重新生成。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void recoverInterruptedReports() {
        jdbc.update("UPDATE interview SET status='REPORT_FAILED',version=version+1 WHERE status='REPORT_GENERATING' AND updated_at < DATE_SUB(NOW(), INTERVAL 5 MINUTE)");
    }

    /** 返回当前访客的面试历史。 */
    public List<Map<String, Object>> list(Long guestId) {
        return jdbc.queryForList("SELECT i.id,i.resume_id,i.job_id,i.status,i.created_at,j.name AS job_name FROM interview i JOIN job j ON j.id=i.job_id WHERE i.guest_id=? ORDER BY i.id DESC", guestId);
    }

    /** 返回面试状态、问答记录及结束后的报告。 */
    public Map<String, Object> detail(Long guestId, long id) {
        Map<String, Object> row = owned(guestId, id);
        Object report = row.get("report_json");
        List<Map<String, Object>> history = messages(id);
        int answered = (int) history.stream().filter(message -> "USER".equals(message.get("role"))).count();
        JsonNode plan = latestPlan(id);
        Map<String, Object> result = new LinkedHashMap<>(Map.of("id", row.get("id"), "resumeId", row.get("resume_id"), "jobId", row.get("job_id"),
                "status", row.get("status"), "version", row.get("version"), "messages", history,
                "answered", answered, "targetAnswers", 24,
                "suggestFinish", "IN_PROGRESS".equals(row.get("status")) && InterviewPace.suggestFinish(plan, answered),
                "report", report == null ? json.nullNode() : json.readTree(report.toString())));
        return result;
    }

    private Map<String, Object> owned(Long guestId, long id) {
        return owned(guestId, id, false);
    }

    private Map<String, Object> owned(Long guestId, long id, boolean lock) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM interview WHERE id=? AND guest_id=?" + (lock ? " FOR UPDATE" : ""), id, guestId);
        if (rows.isEmpty()) throw new IllegalArgumentException("面试不存在");
        return rows.getFirst();
    }

    private List<Map<String, Object>> messages(long id) {
        return jdbc.queryForList("SELECT role,content FROM interview_message WHERE interview_id=? AND role IN ('USER','INTERVIEWER') ORDER BY id", id);
    }

    /** 提问时即固定所属方向，评分时不让模型为同一道题新造多个维度；旧记录归入专业与实践。 */
    private List<Map<String, Object>> reportQuestions(long id) {
        List<Map<String, Object>> questions = new ArrayList<>();
        String question = "";
        String dimension = "专业与实践";
        for (Map<String, Object> message : jdbc.queryForList("SELECT role,content FROM interview_message WHERE interview_id=? ORDER BY id", id)) {
            String content = message.get("content").toString();
            switch (message.get("role").toString()) {
                case "INTERVIEWER" -> question = content;
                case "PROGRESS" -> dimension = json.readTree(content).path("topic").asText("专业与实践");
                case "USER" -> {
                    boolean introduction = INTRODUCTION_QUESTION.equals(question.trim());
                    questions.add(Map.of("answerIndex", questions.size() + 1, "question", question, "answer", content,
                            "dimension", introduction ? "自我介绍表达" : dimension, "scored", !introduction));
                }
                default -> { }
            }
        }
        return questions;
    }

    /** 面试计划与问答共同保存；旧面试没有计划时由模型根据历史重新整理。 */
    private JsonNode latestPlan(long id) {
        List<String> plans = jdbc.queryForList("SELECT content FROM interview_message WHERE interview_id=? AND role='PROGRESS' ORDER BY id DESC LIMIT 1", String.class, id);
        return plans.isEmpty() ? json.nullNode() : json.readTree(plans.getFirst());
    }

    private void checkInProgress(Map<String, Object> row) {
        if (!"IN_PROGRESS".equals(row.get("status"))) throw new IllegalArgumentException("面试已结束");
    }

    private void updateVersion(Long guestId, long id, int version) {
        int changed = jdbc.update("UPDATE interview SET version=version+1 WHERE id=? AND guest_id=? AND status='IN_PROGRESS' AND version=?", id, guestId, version);
        if (changed != 1) throw new IllegalStateException("面试状态已变化，请刷新后重试");
    }
}
