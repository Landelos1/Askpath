package com.askpath.job.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 面试岗位实体，对应 job 表。
 */
@TableName("job")
public class Job {

    @TableId(type = IdType.AUTO)
    private Long id; // 岗位主键，后续用于关联简历和面试

    private String name; // 岗位名称

    private String category; // 岗位类别，例如后端开发、AI 应用开发

    private String description; // 岗位简介，用于帮助用户选择岗位

    private Integer enabled; // 是否启用：1 启用，0 停用

    private Integer sortOrder; // 展示顺序，数值越小越靠前

    private LocalDateTime createdAt; // 创建时间

    private LocalDateTime updatedAt; // 修改时间

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}