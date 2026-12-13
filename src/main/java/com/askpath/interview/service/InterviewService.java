package com.askpath.interview.service;

import com.askpath.knowledge.KnowledgeService;
import com.askpath.resume.entity.Resume;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.resume.service.ResumeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/** 由后端控制面试状态，模型只负责生成问题和评价。 */
@Service
public class InterviewService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ResumeService resumes;
    private final ResumeAiClient ai;
    private final ObjectMapper json;
    private final KnowledgeService knowledge;

    public InterviewService(JdbcTemplate jdbc, TransactionTemplate transactions, ResumeService resumes,
                            ResumeAiClient ai, ObjectMapper json, KnowledgeService knowledge) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.resumes = resumes;
        this.ai = ai;
        this.json = json;
        this.knowledge = knowledge;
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
                    createdId, "INTERVIEWER", "你好，请结合目标岗位和简历，先做一个简短的自我介绍。 ");
            return createdId;
        });
        return detail(guestId, id);
    }

    /** 提交回答并生成下一题。并发提交时用版本号确保只有一次写入。 */
    public Map<String, Object> answer(Long guestId, long id, String answer) {
        if (answer == null || answer.isBlank() || answer.length() > 5000) throw new IllegalArgumentException("回答不能为空且不能超过 5000 字");
        Map<String, Object> current = owned(guestId, id);
        checkInProgress(current);
        List<Map<String, Object>> history = messages(id);
        Resume resume = resumes.findOwned(guestId, ((Number) current.get("resume_id")).longValue());
        String job = jdbc.queryForObject("SELECT name FROM job WHERE id=?", String.class, current.get("job_id"));
        List<Map<String, String>> references = knowledge.search(job, job + " " + answer);
        String prompt = "你是一名真实、友善的面试官。请根据岗位、简历、已有问答和用户最新回答，生成一个自然的问题或追问。"
                + "项目经历可多轮深入，技术问题适度追问，不刻意刁难。一次只问一个问题，不得虚构简历信息。"
                + "只返回 JSON 对象，字段 question 为下一道问题字符串。岗位：" + job + "；简历：" + resume.getProfileJson()
                + "；历史问答：" + json.writeValueAsString(history) + "；最新回答：" + answer
                + "；可参考的岗位资料：" + json.writeValueAsString(references) + "。资料仅供参考，不能替代用户的实际回答。";
        JsonNode result = ai.generateJson(prompt);
        String question = result.path("question").asText("");
        if (question.isBlank() || question.length() > 5000) throw new IllegalStateException("模型未生成有效问题，请重试");

        // 模型调用完成后才开始事务；版本变更说明期间已有其他请求提交。
        transactions.executeWithoutResult(status -> {
            updateVersion(guestId, id, ((Number) current.get("version")).intValue());
            jdbc.update("INSERT INTO interview_message (interview_id,role,content) VALUES (?,?,?),(?,?,?)",
                    id, "USER", answer.trim(), id, "INTERVIEWER", question);
        });
        return detail(guestId, id);
    }

    /** 用户主动结束面试后生成总分、动态维度和改进建议。 */
    public Map<String, Object> finish(Long guestId, long id) {
        Map<String, Object> current = owned(guestId, id);
        checkInProgress(current);
        List<Map<String, Object>> history = messages(id);
        if (history.stream().noneMatch(row -> "USER".equals(row.get("role")))) throw new IllegalArgumentException("请先完成至少一次回答");
        String job = jdbc.queryForObject("SELECT name FROM job WHERE id=?", String.class, current.get("job_id"));
        String prompt = "请只根据面试问答生成客观报告，不要虚构经历。岗位：" + job + "；问答：" + json.writeValueAsString(history)
                + "。只返回 JSON 对象：overallScore 为0到100整数，dimensions 为数组，每项包含 name、score（0到100）和 reason；"
                + "strengths、improvements 为字符串数组，summary 为总结。维度需要适合当前岗位，证据不足要明确说明。";
        JsonNode report = ai.generateJson(prompt);
        if (!validReport(report)) {
            throw new IllegalStateException("模型未生成有效报告，请重试");
        }
        transactions.executeWithoutResult(status -> {
            int changed = jdbc.update("UPDATE interview SET status='FINISHED',report_json=?,version=version+1 WHERE id=? AND guest_id=? AND status='IN_PROGRESS' AND version=?",
                    json.writeValueAsString(report), id, guestId, current.get("version"));
            if (changed != 1) throw new IllegalStateException("面试状态已变化，请刷新后重试");
        });
        return detail(guestId, id);
    }

    /** 返回当前访客的面试历史。 */
    public List<Map<String, Object>> list(Long guestId) {
        return jdbc.queryForList("SELECT i.id,i.resume_id,i.job_id,i.status,i.created_at,j.name AS job_name FROM interview i JOIN job j ON j.id=i.job_id WHERE i.guest_id=? ORDER BY i.id DESC", guestId);
    }

    /** 返回面试状态、问答记录及结束后的报告。 */
    public Map<String, Object> detail(Long guestId, long id) {
        Map<String, Object> row = owned(guestId, id);
        Object report = row.get("report_json");
        return Map.of("id", row.get("id"), "resumeId", row.get("resume_id"), "jobId", row.get("job_id"),
                "status", row.get("status"), "version", row.get("version"), "messages", messages(id),
                "report", report == null ? json.nullNode() : json.readTree(report.toString()));
    }

    private Map<String, Object> owned(Long guestId, long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM interview WHERE id=? AND guest_id=?", id, guestId);
        if (rows.isEmpty()) throw new IllegalArgumentException("面试不存在");
        return rows.getFirst();
    }

    private List<Map<String, Object>> messages(long id) {
        return jdbc.queryForList("SELECT role,content FROM interview_message WHERE interview_id=? ORDER BY id", id);
    }

    private void checkInProgress(Map<String, Object> row) {
        if (!"IN_PROGRESS".equals(row.get("status"))) throw new IllegalArgumentException("面试已结束");
    }

    private void updateVersion(Long guestId, long id, int version) {
        int changed = jdbc.update("UPDATE interview SET version=version+1 WHERE id=? AND guest_id=? AND status='IN_PROGRESS' AND version=?", id, guestId, version);
        if (changed != 1) throw new IllegalStateException("面试状态已变化，请刷新后重试");
    }

    /** 报告需要满足前端展示约定，避免无效分数或错误结构被永久保存。 */
    private boolean validReport(JsonNode report) {
        JsonNode dimensions = report.path("dimensions");
        if (!validScore(report.path("overallScore")) || !dimensions.isArray() || dimensions.isEmpty()
                || !report.path("summary").isTextual() || !textArray(report.path("strengths"))
                || !textArray(report.path("improvements"))) return false;
        for (JsonNode dimension : dimensions) {
            if (!dimension.path("name").isTextual() || dimension.path("name").asText().isBlank()
                    || !validScore(dimension.path("score")) || !dimension.path("reason").isTextual()) return false;
        }
        return true;
    }

    private boolean validScore(JsonNode score) {
        return score.isIntegralNumber() && score.canConvertToInt() && score.asInt() >= 0 && score.asInt() <= 100;
    }

    private boolean textArray(JsonNode values) {
        if (!values.isArray()) return false;
        for (JsonNode value : values) if (!value.isTextual()) return false;
        return true;
    }
}
