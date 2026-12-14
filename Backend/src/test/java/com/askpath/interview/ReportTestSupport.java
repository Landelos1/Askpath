package com.askpath.interview;

import com.askpath.interview.service.InterviewReportTasks;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** 质量回归在同一测试事务内生成报告以便回滚；真实线程与提交边界由异步专项验证。 */
public abstract class ReportTestSupport {
    @MockitoBean InterviewReportTasks reportTasks;

    @BeforeEach
    void generateInsideTestTransaction() {
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(reportTasks).submit(any(), any());
    }
}
