package com.askpath.resume.service;

import com.askpath.resume.entity.Resume;
import com.askpath.resume.mapper.ResumeMapper;
import com.askpath.job.entity.Job;
import com.askpath.job.service.JobService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Locale;

/** 简历上传、结构化解析和用户确认。 */
@Service
public class ResumeService {
    private final ResumeMapper mapper;
    private final ResumeTextExtractor extractor;
    private final ResumeAiClient ai;
    private final ObjectMapper json;
    private final JobService jobs;

    public ResumeService(ResumeMapper mapper, ResumeTextExtractor extractor, ResumeAiClient ai, ObjectMapper json, JobService jobs) {
        this.mapper = mapper;
        this.extractor = extractor;
        this.ai = ai;
        this.json = json;
        this.jobs = jobs;
    }

    /** 提取内容后调用模型生成档案；整个流程成功后才写入数据库。 */
    public Resume upload(Long guestId, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请选择简历文件");
        String name = file.getOriginalFilename();
        if (name == null || name.length() > 255 || name.contains("/") || name.contains("\\")) {
            throw new IllegalArgumentException("文件名不合法");
        }
        String lower = name.toLowerCase(Locale.ROOT);
        boolean image = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
        String text = image ? ai.extractImage(file) : extractor.extract(file, ai);
        JsonNode profile = ai.parseProfile(text);

        Resume resume = new Resume();
        resume.setGuestId(guestId);
        resume.setFileName(name);
        resume.setRawText(text);
        resume.setProfileJson(json.writeValueAsString(profile));
        resume.setConfirmed(0);
        mapper.insert(resume);
        return findOwned(guestId, resume.getId());
    }

    /** 只查询属于当前访客的简历。 */
    public List<Resume> list(Long guestId) {
        return mapper.selectList(Wrappers.<Resume>lambdaQuery().eq(Resume::getGuestId, guestId)
                .orderByDesc(Resume::getCreatedAt).orderByDesc(Resume::getId));
    }

    public Resume findOwned(Long guestId, Long resumeId) {
        Resume resume = mapper.selectOne(Wrappers.<Resume>lambdaQuery()
                .eq(Resume::getId, resumeId).eq(Resume::getGuestId, guestId));
        if (resume == null) throw new IllegalArgumentException("简历不存在");
        return resume;
    }

    /** 从平台启用的岗位中推荐最多三个，最终由用户自行选择。 */
    public List<Map<String, Object>> recommend(Long guestId, long resumeId) {
        Resume resume = findOwned(guestId, resumeId);
        List<Job> available = jobs.listEnabledJobs();
        if (available.isEmpty()) return List.of();
        String prompt = "请只从给定岗位中，根据简历推荐最多三个相对合适的岗位，不要虚构经历或岗位。"
                + "简历：" + resume.getProfileJson() + "；可选岗位：" + json.writeValueAsString(available)
                + "。只返回 JSON 对象，recommendations 为数组，每项包含 jobId（数字）和 reason（简短理由）。";
        JsonNode result = ai.generateJson(prompt).path("recommendations");
        if (!result.isArray()) throw new IllegalStateException("模型未生成有效推荐，请重试");
        List<Map<String, Object>> recommendations = new ArrayList<>();
        for (JsonNode item : result) {
            long id = item.path("jobId").asLong(-1);
            String reason = item.path("reason").asText("");
            available.stream().filter(job -> job.getId() == id).findFirst().ifPresent(job -> {
                if (recommendations.size() < 3 && recommendations.stream().noneMatch(r -> r.get("id").equals(job.getId()))) {
                    recommendations.add(Map.of("id", job.getId(), "name", job.getName(), "reason", reason));
                }
            });
        }
        return recommendations;
    }
    /** 用户核对并保存结构化简历，后续面试以确认后的内容为准。 */
    public Resume confirm(Long guestId, Long resumeId, JsonNode profile) {
        if (profile == null || !profile.isObject()) throw new IllegalArgumentException("简历信息必须是 JSON 对象");
        String value = json.writeValueAsString(profile);
        if (value.length() > 100000) throw new IllegalArgumentException("简历信息过长");
        Resume resume = findOwned(guestId, resumeId);
        resume.setProfileJson(value);
        resume.setConfirmed(1);
        resume.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(resume);
        return findOwned(guestId, resumeId);
    }
}
