package com.askpath;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 问途后端启动入口。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan({"com.askpath.session.mapper", "com.askpath.job.mapper", "com.askpath.resume.mapper"})
@EnableScheduling
public class AskPathApplication {
    public static void main(String[] args) {
        SpringApplication.run(AskPathApplication.class, args);
    }
}