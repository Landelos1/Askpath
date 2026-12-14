package com.askpath.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 简历实体，对应 resume 表。 */
@TableName("resume")
public class Resume {
    @TableId(type = IdType.AUTO)
    private Long id; // 简历主键
    private Long guestId; // 所属访客，只允许当前访客访问
    private String fileName; // 上传文件名
    private String rawText; // 从文件提取出的原始文字
    private String profileJson; // 模型提取、用户可修改的简历信息
    private Integer confirmed; // 是否经用户确认：1 是，0 否
    private LocalDateTime createdAt; // 创建时间
    private LocalDateTime updatedAt; // 修改时间

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getGuestId() { return guestId; }
    public void setGuestId(Long guestId) { this.guestId = guestId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getRawText() { return rawText; }
    public void setRawText(String rawText) { this.rawText = rawText; }
    public String getProfileJson() { return profileJson; }
    public void setProfileJson(String profileJson) { this.profileJson = profileJson; }
    public Integer getConfirmed() { return confirmed; }
    public void setConfirmed(Integer confirmed) { this.confirmed = confirmed; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}