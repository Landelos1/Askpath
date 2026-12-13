package com.askpath.resume.service;

import com.askpath.resume.entity.Resume;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/** 围绕同一份简历提供修改建议，并保存对话历史。 */
@Service
public class ResumeAdviceService {
    private final ResumeService resumes;
    private final ResumeAiClient ai;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;

    public ResumeAdviceService(ResumeService resumes, ResumeAiClient ai, JdbcTemplate jdbc,
                               TransactionTemplate transactions, ObjectMapper json) {
        this.resumes = resumes;
        this.ai = ai;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.json = json;
    }

    /** 只允许访客查看自己简历的建议对话。 */
    public List<Map<String, Object>> history(Long guestId, long resumeId) {
        resumes.findOwned(guestId, resumeId);
        return jdbc.queryForList("SELECT role,content FROM resume_advice_message WHERE resume_id=? ORDER BY id", resumeId);
    }

    /** 结合当前简历和历史对话生成建议，不替用户编造经历。 */
    public List<Map<String, Object>> ask(Long guestId, long resumeId, String question) {
        if (question == null || question.isBlank() || question.length() > 5000) throw new IllegalArgumentException("问题不能为空且不能超过 5000 字");
        Resume resume = resumes.findOwned(guestId, resumeId);
        List<Map<String, Object>> previous = history(guestId, resumeId);
        String prompt = "你是一名简历修改顾问。请结合简历和历史对话回答用户的问题，提供具体修改建议，不要编造用户没有提供的经历。"
                + "简历：" + resume.getProfileJson() + "；历史对话：" + json.writeValueAsString(previous)
                + "；用户问题：" + question + "。只返回 JSON 对象，reply 字段为建议文本。";
        JsonNode output = ai.generateJson(prompt);
        String reply = output.path("reply").asText("");
        if (reply.isBlank() || reply.length() > 10000) throw new IllegalStateException("模型未生成有效建议，请重试");
        // 模型调用结束后，一次保存用户问题和模型回复。
        transactions.executeWithoutResult(status -> jdbc.update("INSERT INTO resume_advice_message (resume_id,role,content) VALUES (?,?,?),(?,?,?)",
                resumeId, "USER", question.trim(), resumeId, "ASSISTANT", reply));
        return history(guestId, resumeId);
    }

    /** 对比两份属于当前访客的简历，把结果保存在当前简历的建议记录中。 */
    public List<Map<String, Object>> compare(Long guestId, long resumeId, long previousId) {
        if (resumeId == previousId) throw new IllegalArgumentException("请选择不同的简历进行对比");
        Resume current = resumes.findOwned(guestId, resumeId);
        Resume previous = resumes.findOwned(guestId, previousId);
        String prompt = "请比较两份简历，指出表达上的改进、仍可完善的地方和下一步建议。"
                + "仅根据提供的内容分析，不要虚构经历，也不要把缺失内容当作能力下降。"
                + "旧简历：" + previous.getProfileJson() + "；当前简历：" + current.getProfileJson()
                + "。只返回 JSON 对象，reply 字段为对比建议文本。";
        String reply = ai.generateJson(prompt).path("reply").asText("");
        if (reply.isBlank() || reply.length() > 10000) throw new IllegalStateException("模型未生成有效建议，请重试");
        String question = "对比历史简历：" + previous.getFileName() + "（版本 " + previousId + "）";
        transactions.executeWithoutResult(status -> jdbc.update("INSERT INTO resume_advice_message (resume_id,role,content) VALUES (?,?,?),(?,?,?)",
                resumeId, "USER", question, resumeId, "ASSISTANT", reply));
        return history(guestId, resumeId);
    }
}
