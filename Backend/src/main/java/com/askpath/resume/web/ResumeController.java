package com.askpath.resume.web;

import com.askpath.resume.entity.Resume;
import com.askpath.resume.service.ResumeService;
import com.askpath.resume.service.ResumeAdviceService;
import com.askpath.session.service.GuestSessionService.ResolvedSession;
import com.askpath.session.web.GuestSessionInterceptor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 简历上传、查询和确认接口。 */
@RestController
@RequestMapping("/api/resumes")
public class ResumeController {
    private final ResumeService service;
    private final ResumeAdviceService advice;

    public ResumeController(ResumeService service, ResumeAdviceService advice) {
        this.service = service;
        this.advice = advice;
    }

    /** 上传简历并提取档案，档案需要用户确认。 */
    @PostMapping
    public Resume upload(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                         @RequestParam("file") MultipartFile file) throws IOException {
        return service.upload(session.id(), file);
    }

    /** 查询当前访客的简历列表。 */
    @GetMapping
    public List<Resume> list(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session) {
        return service.list(session.id());
    }

    /** 查看当前访客的一份简历。 */
    @GetMapping("/{id}")
    public Resume get(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                      @PathVariable Long id) {
        return service.findOwned(session.id(), id);
    }

    /** 根据简历从固定岗位中推荐，结果供用户参考。 */
    @PostMapping("/{id}/recommendations")
    public List<Map<String, Object>> recommend(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                                                @PathVariable Long id) {
        return service.recommend(session.id(), id);
    }
    /** 查询当前简历的建议对话。 */
    @GetMapping("/{id}/advice")
    public List<Map<String, Object>> adviceHistory(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                                                    @PathVariable Long id) {
        return advice.history(session.id(), id);
    }

    /** 围绕当前简历向 AI 询问修改建议。 */
    @PostMapping("/{id}/advice")
    public List<Map<String, Object>> askAdvice(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                                                @PathVariable Long id, @RequestBody AdviceRequest request) {
        return advice.ask(session.id(), id, request.question());
    }

    /** 将当前简历与访客自己的历史简历对比。 */
    @PostMapping("/{id}/compare")
    public List<Map<String, Object>> compare(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                                              @PathVariable Long id, @RequestBody CompareRequest request) {
        return advice.compare(session.id(), id, request.previousResumeId());
    }

    public record AdviceRequest(String question) {}
    public record CompareRequest(long previousResumeId) {}
    /** 保存用户修改后的简历档案并确认。 */
    @PutMapping("/{id}/confirm")
    public Resume confirm(@RequestAttribute(GuestSessionInterceptor.SESSION_ATTRIBUTE) ResolvedSession session,
                          @PathVariable Long id, @RequestBody JsonNode profile) {
        return service.confirm(session.id(), id, profile);
    }
}
