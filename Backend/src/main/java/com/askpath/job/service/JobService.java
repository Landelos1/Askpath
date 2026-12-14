package com.askpath.job.service;

import com.askpath.job.entity.Job;

import java.util.List;

/**
 * 岗位查询服务。
 */
public interface JobService {

    /** 返回当前启用的固定岗位列表。 */
    List<Job> listEnabledJobs();
}