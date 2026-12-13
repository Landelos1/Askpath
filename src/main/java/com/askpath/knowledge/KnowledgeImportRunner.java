package com.askpath.knowledge;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.SpringApplication;
import org.springframework.stereotype.Component;

/** 只在显式指定导入参数时执行，不会随普通启动重复导入。 */
@Component
@ConditionalOnProperty(name = "app.knowledge.import", havingValue = "true")
public class KnowledgeImportRunner implements ApplicationRunner {
    private final KnowledgeService knowledge;
    private final ApplicationContext context;

    public KnowledgeImportRunner(KnowledgeService knowledge, ApplicationContext context) {
        this.knowledge = knowledge;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        int count = knowledge.importInitial();
        System.out.println("已导入岗位知识：" + count + " 条");
        SpringApplication.exit(context);
    }
}