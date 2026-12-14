package com.askpath.interview.web;

import com.askpath.interview.service.InterviewService;
import com.askpath.session.service.GuestSessionService.ResolvedSession;
import com.askpath.session.web.GuestSessionInterceptor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 面试创建、问答、结束和历史记录接口。 */
@RestController
@RequestMapping("/api/interviews")
public class InterviewController {
    private final InterviewService service;

    public InterviewController(InterviewService service) { this.service = service; }

    /** 选择已确认简历和岗位，开启面试。 */
    @PostMapping
    public Map<String, Object> start(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession guest,
                                     @RequestBody StartRequest request) {
        return service.start(guest.id(), request.resumeId(), request.jobId());
    }

    /** 提交回答并获取下一题。 */
    @PostMapping("/{id}/answers")
    public Map<String, Object> answer(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession guest,
                                      @PathVariable long id, @RequestBody AnswerRequest request) {
        return service.answer(guest.id(), id, request.answer(), request.version());
    }

    /** 结束面试并后台生成报告；生成失败时再次调用即可重试，重复调用不重复调度。 */
    @PostMapping("/{id}/finish")
    public Map<String, Object> finish(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession guest,
                                      @PathVariable long id) {
        return service.finish(guest.id(), id);
    }

    /** 查询当前访客的面试历史。 */
    @GetMapping
    public List<Map<String, Object>> list(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession guest) {
        return service.list(guest.id());
    }

    /** 恢复当前访客的一场面试。 */
    @GetMapping("/{id}")
    public Map<String, Object> detail(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession guest,
                                      @PathVariable long id) {
        return service.detail(guest.id(), id);
    }

    public record StartRequest(long resumeId, long jobId) {}
    public record AnswerRequest(String answer, Integer version) {}
}
