package com.askpath.interview.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** 记录一次面试请求的分段耗时，不记录简历、回答或模型凭据。 */
final class InterviewTiming implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(InterviewTiming.class);
    private final long started = System.nanoTime();
    private final String operation;
    private final long interviewId;
    private final Map<String, Long> stages = new LinkedHashMap<>();
    private boolean completed;

    InterviewTiming(String operation, long interviewId) {
        this.operation = operation;
        this.interviewId = interviewId;
    }

    /** 失败的步骤也保留耗时；模型重试的耗时累计到同一阶段。 */
    <T> T measure(String stage, Supplier<T> task) {
        long begin = System.nanoTime();
        try {
            return task.get();
        } finally {
            stages.merge(stage, System.nanoTime() - begin, Long::sum);
        }
    }

    void complete() {
        completed = true;
    }

    @Override
    public void close() {
        Map<String, Long> millis = new LinkedHashMap<>();
        stages.forEach((name, nanos) -> millis.put(name, TimeUnit.NANOSECONDS.toMillis(nanos)));
        log.info("interview_timing operation={} interviewId={} outcome={} totalMs={} stagesMs={}",
                operation, interviewId, completed ? "success" : "failure",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), millis);
    }
}
