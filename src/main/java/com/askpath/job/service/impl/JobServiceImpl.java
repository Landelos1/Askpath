package com.askpath.job.service.impl;

import com.askpath.job.entity.Job;
import com.askpath.job.mapper.JobMapper;
import com.askpath.job.service.JobService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 岗位查询服务实现。
 */
@Service
public class JobServiceImpl implements JobService {

    private final JobMapper jobMapper;

    public JobServiceImpl(JobMapper jobMapper) {
        this.jobMapper = jobMapper;
    }

    /** 只返回已启用岗位，停用岗位不会展示给用户。 */
    @Override
    public List<Job> listEnabledJobs() {
        return jobMapper.findEnabledJobs();
    }
}