package com.askpath.resume.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import java.util.Map;

/** 将简历上传和解析失败转换成前端可展示的提示。 */
@RestControllerAdvice(assignableTypes = {ResumeController.class, com.askpath.interview.web.InterviewController.class})
public class ResumeExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler({IllegalStateException.class, RestClientException.class})
    public ResponseEntity<Map<String, String>> modelError(Exception e) {
        String message = e instanceof IllegalStateException ? e.getMessage() : "模型调用失败，请检查本地配置后重试";
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", message));
    }

    @ExceptionHandler({IOException.class, MaxUploadSizeExceededException.class})
    public ResponseEntity<Map<String, String>> uploadError(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("message", "文件读取失败，请检查文件格式及大小（不超过 5MB）"));
    }
}