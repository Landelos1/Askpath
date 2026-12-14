package com.askpath.job.web;

import com.askpath.job.entity.Job;
import com.askpath.job.service.JobService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 岗位相关接口。
 */
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    /** 返回用户当前可以选择的固定岗位。 */
    @GetMapping
    public List<Job> listEnabledJobs() {
        return jobService.listEnabledJobs();
    }
}