package com.askpath;

import com.askpath.interview.service.InterviewService;
import com.askpath.job.service.JobService;
import com.askpath.resume.entity.Resume;
import com.askpath.resume.service.ResumeAdviceService;
import com.askpath.resume.service.ResumeAiClient;
import com.askpath.resume.service.ResumeService;
import com.askpath.session.service.GuestSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实数据库和模拟模型验证核心流程，测试事务结束后自动回滚。 */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "askpath.integration", matches = "true")
class CoreFlowIntegrationTest {
    @Autowired ResumeService resumes;
    @Autowired ResumeAdviceService advice;
    @Autowired InterviewService interviews;
    @Autowired GuestSessionService sessions;
    @Autowired JobService jobs;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ResumeAiClient ai;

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
            if (prompt.contains("overallScore")) return json.readTree("{\"overallScore\":80,\"dimensions\":[{\"name\":\"表达\",\"score\":80,\"reason\":\"清晰\"}],\"strengths\":[\"清晰\"],\"improvements\":[\"补充\"],\"summary\":\"良好\"}");
            if (prompt.contains("question 为")) return json.readTree("{\"question\":\"请展开说明？\"}");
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
        interviews.answer(owner, interviewId, "我负责后端开发");
        // 无效分数不能落库，也不能提前结束面试；修正后可重新生成报告。
        when(ai.generateJson(contains("overallScore"))).thenReturn(json.readTree("{\"overallScore\":180,\"dimensions\":[],\"strengths\":[],\"improvements\":[],\"summary\":\"无效\"}"));
        assertThrows(IllegalStateException.class, () -> interviews.finish(owner, interviewId));
        assertEquals("IN_PROGRESS", interviews.detail(owner, interviewId).get("status"));
        when(ai.generateJson(contains("overallScore"))).thenReturn(json.readTree("{\"overallScore\":80,\"dimensions\":[{\"name\":\"表达\",\"score\":80,\"reason\":\"清晰\"}],\"strengths\":[\"清晰\"],\"improvements\":[\"补充\"],\"summary\":\"良好\"}"));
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
}
