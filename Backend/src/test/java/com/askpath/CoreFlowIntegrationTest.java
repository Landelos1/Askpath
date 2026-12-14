package com.askpath;

import com.askpath.interview.service.InterviewService;
import com.askpath.interview.ReportTestSupport;
import com.askpath.job.service.JobService;
import com.askpath.knowledge.KnowledgeService;
import com.askpath.resume.entity.Resume;
import com.askpath.resume.service.ResumeAdviceService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.resume.service.ResumeService;
import com.askpath.session.service.GuestSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实数据库和模拟模型验证核心流程，测试事务结束后自动回滚。 */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "askpath.integration", matches = "true")
class CoreFlowIntegrationTest extends ReportTestSupport {
    @Autowired ResumeService resumes;
    @Autowired ResumeAdviceService advice;
    @Autowired InterviewService interviews;
    @Autowired GuestSessionService sessions;
    @Autowired JobService jobs;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ResumeAiClient ai;
    @MockitoBean KnowledgeService knowledge;

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void reportUsesOnlyAnsweredQuestions(int answers) throws Exception {
        long owner = sessions.resolve(null).id();
        long job = jobs.listEnabledJobs().getFirst().getId();
        when(ai.extractImage(any())).thenReturn("虚构简历内容");
        when(ai.parseProfile(anyString())).thenReturn(json.readTree("{\"name\":\"报告测试\"}"));
        Resume resume = resumes.upload(owner, new MockMultipartFile("file", "report-test.png", "image/png", new byte[]{1}));
        resumes.confirm(owner, resume.getId(), json.readTree(resume.getProfileJson()));
        AtomicInteger question = new AtomicInteger();
        when(ai.generateJson(contains("action 为"))).thenAnswer(call -> json.readTree("{\"action\":\"NEXT_TOPIC\",\"question\":\"问题标记-" + question.incrementAndGet()
                + "\",\"topic\":\"基础\",\"answerSignal\":\"NEW_INFO\",\"assessmentQuality\":\"ADEQUATE\",\"topics\":[{\"name\":\"基础\"}]}"));
        AtomicInteger reports = new AtomicInteger();
        when(ai.generateJson(contains("overallScore"))).thenAnswer(call -> report(call.getArgument(0),
                answers > 1 && reports.incrementAndGet() == 1 ? "不在回答中的引用" : null));
        long id = ((Number) interviews.start(owner, resume.getId(), job).get("id")).longValue();
        assertThrows(IllegalArgumentException.class, () -> interviews.finish(owner, id));
        for (int n = 0; n < answers; n++) {
            String answer = n >= 16 && n <= 18 ? "不能" : "回答标记-" + n;
            var detail = interviews.answer(owner, id, answer);
            if (answer.equals("不能")) assertEquals(false, detail.get("suggestFinish"), "不同问题的相同短答不应被当作重复长段回答");
        }
        assertEquals("FINISHED", interviews.finish(owner, id).get("status"));

        if (answers == 1) {
            verify(ai, never()).generateJson(contains("overallScore"));
            assertTrue(((tools.jackson.databind.JsonNode) interviews.detail(owner, id).get("report")).path("overallScore").isNull());
        } else {
            ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
            verify(ai, atLeastOnce()).generateJson(prompts.capture());
            String reportPrompt = prompts.getAllValues().getLast();
            String history = reportPrompt.substring(reportPrompt.indexOf("；问答：") + 4, reportPrompt.indexOf("。只返回 JSON 对象"));
            var evaluated = json.readTree(history);
            assertEquals(answers, evaluated.size());
            assertEquals("回答标记-" + (answers - 1), evaluated.get(evaluated.size() - 1).path("answer").asText());
            assertEquals(answers, evaluated.get(evaluated.size() - 1).path("answerIndex").asInt());
            assertFalse(history.contains("问题标记-" + answers + "\""));
            assertTrue(history.contains("回答标记-" + (answers - 1)));
            assertTrue(history.contains("问题标记-" + (answers - 1) + "\""));
            verify(knowledge).search(anyString(), contains("问题标记-1 回答标记-1"));
        }
        // 完整记录仍保留最后的问题，只有报告输入排除它。
        assertEquals(answers * 2 + 1, ((java.util.List<?>) interviews.detail(owner, id).get("messages")).size());
    }

    @Test
    void visitorCanPracticeAndCompareOnlyOwnResumes() throws Exception {
        long owner = sessions.resolve(null).id();
        long other = sessions.resolve(null).id();
        long job = jobs.listEnabledJobs().getFirst().getId();
        when(ai.extractImage(any())).thenReturn("简历内容");
        when(ai.parseProfile(anyString())).thenReturn(json.readTree("{\"name\":\"测试\"}"));
        when(ai.generateJson(anyString())).thenAnswer(call -> {
            String prompt = call.getArgument(0);
            if (prompt.contains("recommendations")) return json.readTree("{\"recommendations\":[{\"jobId\":" + job + ",\"reason\":\"匹配\"},{\"jobId\":99999999,\"reason\":\"无效\"}]}");
            if (prompt.contains("overallScore")) return report(prompt, null);
            if (prompt.contains("action 为")) return json.readTree("{\"action\":\"NEXT_TOPIC\",\"question\":\"请展开说明？\",\"topic\":\"项目\",\"answerSignal\":\"NEW_INFO\",\"assessmentQuality\":\"ADEQUATE\",\"topics\":[{\"name\":\"项目\"}]}");
            return json.readTree("{\"reply\":\"建议补充细节\"}");
        });
        MockMultipartFile file = new MockMultipartFile("file", "resume.png", "image/png", new byte[]{1});
        Resume first = resumes.upload(owner, file);
        Resume second = resumes.upload(owner, file);
        resumes.confirm(owner, first.getId(), json.readTree(first.getProfileJson()));
        assertEquals(1, resumes.recommend(owner, first.getId()).size());
        assertEquals(2, advice.ask(owner, first.getId(), "如何改进？").size());
        assertEquals(4, advice.compare(owner, first.getId(), second.getId()).size());
        assertThrows(IllegalArgumentException.class, () -> advice.compare(owner, first.getId(), first.getId()));
        Resume foreign = resumes.upload(other, file);
        assertThrows(IllegalArgumentException.class, () -> advice.compare(owner, first.getId(), foreign.getId()));
        assertThrows(IllegalArgumentException.class, () -> advice.compare(other, first.getId(), second.getId()));
        Map<String, Object> started = interviews.start(owner, first.getId(), job);
        long interviewId = ((Number) started.get("id")).longValue();
        assertThrows(IllegalArgumentException.class, () -> interviews.detail(other, interviewId));
        assertFalse(started.containsKey("topics"), "内部考察方向不返回给前端");
        interviews.answer(owner, interviewId, "我负责后端开发");
        assertEquals(1, interviews.detail(owner, interviewId).get("answered"));
        assertFalse(interviews.detail(owner, interviewId).containsKey("topics"), "内部考察方向不返回给前端");
        int calls = mockingDetails(ai).getInvocations().size();
        assertThrows(IllegalStateException.class, () -> interviews.answer(owner, interviewId, "旧题目的回答", 0));
        assertEquals(calls, mockingDetails(ai).getInvocations().size());
        verify(ai).generateJson(contains("上一轮计划：null"));
        assertEquals(3, ((java.util.List<?>) interviews.detail(owner, interviewId).get("messages")).size());
        interviews.answer(owner, interviewId, "继续回答", 1);
        verify(ai).generateJson(contains("上一轮计划：{\"action\":\"NEXT_TOPIC\""));
        for (int n = 3; n <= 15; n++) {
            when(ai.generateJson(contains("action 为"))).thenReturn(json.readTree("{\"action\":\"" + (n >= 15 ? "SUGGEST_FINISH" : "FOLLOW_UP")
                    + "\",\"question\":\"还想补充吗？\",\"topic\":\"项目\",\"answerSignal\":\"NEW_INFO\",\"assessmentQuality\":\"ADEQUATE\",\"topics\":[{\"name\":\"项目\"}]}"));
            Map<String, Object> progress = interviews.answer(owner, interviewId, "回答" + n);
            assertEquals(n >= 15, progress.get("suggestFinish"));
        }
        assertEquals("IN_PROGRESS", interviews.detail(owner, interviewId).get("status"));
        when(ai.generateJson(contains("action 为"))).thenReturn(json.readTree("{\"action\":\"FOLLOW_UP\",\"question\":\"继续？\",\"topic\":\"项目\",\"answerSignal\":\"NEW_INFO\",\"assessmentQuality\":\"ADEQUATE\",\"topics\":[{\"name\":\"项目\"}]}"));
        assertEquals(false, interviews.answer(owner, interviewId, "继续").get("suggestFinish"));
        when(ai.generateJson(contains("action 为"))).thenReturn(json.readTree("{\"action\":\"BAD\",\"question\":\"问题\",\"topics\":[]}"));
        assertThrows(IllegalStateException.class, () -> interviews.answer(owner, interviewId, "无效模型结果"));
        assertEquals(16, interviews.detail(owner, interviewId).get("answered"));
        // 结束后不再允许回答；无效报告不落库，失败状态可重新生成。
        when(ai.generateJson(contains("overallScore"))).thenReturn(json.readTree("{\"overallScore\":180,\"dimensions\":[],\"strengths\":[],\"improvements\":[],\"summary\":\"无效\"}"));
        assertEquals("REPORT_FAILED", interviews.finish(owner, interviewId).get("status"));
        assertEquals("REPORT_FAILED", interviews.detail(owner, interviewId).get("status"));
        // 面试官的问题不是用户回答依据；首次无效后重试，仍无效不能落库。
        when(ai.generateJson(contains("overallScore"))).thenAnswer(call -> report(call.getArgument(0), "请展开说明？"));
        assertEquals("REPORT_FAILED", interviews.finish(owner, interviewId).get("status"));
        assertEquals("REPORT_FAILED", interviews.detail(owner, interviewId).get("status"));
        when(ai.generateJson(contains("overallScore"))).thenAnswer(call -> report(call.getArgument(0), null));
        assertEquals("FINISHED", interviews.finish(owner, interviewId).get("status"));
        assertThrows(IllegalArgumentException.class, () -> interviews.answer(owner, interviewId, "继续"));

        // 过期清理删除关联记录，其他仍有效的访客数据保留；整个测试最后回滚。
        jdbc.update("UPDATE guest_session SET expires_at=DATE_SUB(NOW(), INTERVAL 1 DAY) WHERE id=?", owner);
        sessions.removeExpiredSessions();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM guest_session WHERE id=?", Integer.class, owner));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM interview_message WHERE interview_id=?", Integer.class, interviewId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM resume_advice_message WHERE resume_id=?", Integer.class, first.getId()));
        assertTrue(resumes.list(owner).isEmpty());
        assertTrue(interviews.list(owner).isEmpty());
        assertNotNull(resumes.findOwned(other, foreign.getId()));
    }

    private tools.jackson.databind.JsonNode report(String prompt, String invalidQuote) {
        var history = json.readTree(prompt.substring(prompt.indexOf("；问答：") + 4, prompt.indexOf("。只返回 JSON 对象")));
        var assessments = json.createArrayNode();
        for (var item : history) if (item.path("scored").asBoolean()) {
            assessments.addObject().put("answerIndex", item.path("answerIndex").asInt()).put("verdict", "CORRECT")
                    .put("score", 80).put("reason", "根据实际回答")
                    .put("quote", invalidQuote == null ? item.path("answer").asText() : invalidQuote);
        }
        return json.valueToTree(Map.of("assessments", assessments, "strengths", java.util.List.of("表达清楚"),
                "improvements", java.util.List.of("补充具体例子"), "summary", "仅评价本次已回答内容"));
    }
}
