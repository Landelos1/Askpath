package com.askpath.interview.service;

import jakarta.annotation.PreDestroy;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.RejectedExecutionException;

/** 报告专用线程池；事务提交后才调度，避免后台读到未提交的面试状态。 */
@Component
public class InterviewReportTasks {
    private final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    private final TransactionTemplate rejectionTransaction;

    public InterviewReportTasks(PlatformTransactionManager transactionManager) {
        rejectionTransaction = new TransactionTemplate(transactionManager);
        rejectionTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        // 不积压长耗时模型任务；两个生成名额都在使用时，让用户稍后重试。
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("interview-report-");
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
    }

    /** 调度失败也要写回失败状态，不能让页面永久停留在生成中。 */
    public void submit(Runnable task, Runnable rejected) {
        Runnable dispatch = () -> {
            try { executor.execute(task); }
            // afterCommit阶段原事务资源可能尚未解绑，拒绝结果必须在独立事务中提交。
            catch (RejectedExecutionException e) { rejectionTransaction.executeWithoutResult(status -> rejected.run()); }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { dispatch.run(); }
            });
        } else dispatch.run();
    }

    /** 关闭时中断模型等待；异常退出留下的任务由超时回收兜底。 */
    @PreDestroy
    public void shutdown() { executor.shutdown(); }
}
