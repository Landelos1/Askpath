package com.askpath.job.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.askpath.job.entity.Job;

import java.util.List;

/**
 * 岗位数据库操作。
 */
public interface JobMapper extends BaseMapper<Job> {

    /** 查询当前可供用户选择的岗位，并按配置顺序返回。 */
    default List<Job> findEnabledJobs() {
        return selectList(Wrappers.<Job>lambdaQuery()
                .eq(Job::getEnabled, 1)
                .orderByAsc(Job::getSortOrder)
                .orderByAsc(Job::getId));
    }
}