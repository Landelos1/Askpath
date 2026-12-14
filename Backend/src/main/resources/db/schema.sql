CREATE DATABASE IF NOT EXISTS askpath
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE askpath;

CREATE TABLE IF NOT EXISTS guest_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    token_hash CHAR(64) NOT NULL,
    created_at DATETIME NOT NULL,
    last_seen_at DATETIME NOT NULL,
    expires_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guest_session_token_hash (token_hash),
    KEY idx_guest_session_expires_at (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- 固定岗位列表；后续简历和面试记录通过 job_id 关联岗位。
CREATE TABLE IF NOT EXISTS job (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(64) NOT NULL,
    category VARCHAR(32) NOT NULL,
    description VARCHAR(255) NOT NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_name (name),
    KEY idx_job_enabled_sort (enabled, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 初始化固定岗位；使用岗位名称保证脚本重复执行不会产生重复数据。
INSERT INTO job (name, category, description, enabled, sort_order)
VALUES
    ('Java 后端开发', '后端开发', '围绕 Java、Spring、数据库和并发场景进行模拟面试。', 1, 10),
    ('AI 应用开发', '人工智能', '围绕大模型调用、Prompt、RAG 和 AI 应用工程进行模拟面试。', 1, 20),
    ('Agent 应用开发', '人工智能', '围绕 Agent 工作流、工具调用、任务规划和评估进行模拟面试。', 1, 30),
    ('前端开发', '前端开发', '围绕 JavaScript、Vue、浏览器和前端工程化进行模拟面试。', 1, 40),
    ('测试开发', '测试开发', '围绕测试方法、自动化测试、接口测试和质量保障进行模拟面试。', 1, 50)
ON DUPLICATE KEY UPDATE id = id;
-- 保存访客上传后提取的简历内容和确认结果，不保存文件原件。
CREATE TABLE IF NOT EXISTS resume (
    id BIGINT NOT NULL AUTO_INCREMENT,
    guest_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    raw_text MEDIUMTEXT NOT NULL,
    profile_json JSON NOT NULL,
    confirmed TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_resume_guest (guest_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- 一场面试关联一份已经确认的简历和一个岗位。
CREATE TABLE IF NOT EXISTS interview (
    id BIGINT NOT NULL AUTO_INCREMENT,
    guest_id BIGINT NOT NULL,
    resume_id BIGINT NOT NULL,
    job_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'IN_PROGRESS',
    version INT NOT NULL DEFAULT 0,
    report_json JSON DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id), KEY idx_interview_guest (guest_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 按顺序保存面试官问题和用户回答。
CREATE TABLE IF NOT EXISTS interview_message (
    id BIGINT NOT NULL AUTO_INCREMENT,
    interview_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id), KEY idx_message_interview (interview_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- 每份简历拥有独立的修改建议对话记录。
CREATE TABLE IF NOT EXISTS resume_advice_message (
    id BIGINT NOT NULL AUTO_INCREMENT,
    resume_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id), KEY idx_advice_resume (resume_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;