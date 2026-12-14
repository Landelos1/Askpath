package com.askpath.knowledge;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 显式开启后才调用真实 Embedding 和 Qdrant，不启动业务服务或写入用户数据。 */
@EnabledIfSystemProperty(named = "askpath.knowledge.integration", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringJUnitConfig(classes = KnowledgeRetrievalIntegrationTest.Config.class,
        initializers = ConfigDataApplicationContextInitializer.class)
@TestPropertySource(properties = "app.knowledge.enabled=true")
class KnowledgeRetrievalIntegrationTest {
    @Autowired private KnowledgeService knowledge;

    @TestConfiguration(proxyBeanMethods = false)
    @Import(KnowledgeService.class)
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean static PropertySourcesPlaceholderConfigurer placeholders() { return new PropertySourcesPlaceholderConfigurer(); }
    }

    private record RetrievalCase(String question, String expected) {}

    private static final List<RetrievalCase> CASES = List.of(
            new RetrievalCase("HashMap 的默认负载因子是多少，什么时候扩容？", "Java HashMap API"),
            new RetrievalCase("ArrayList 末尾添加和中间插入的复杂度有什么不同？", "Java ArrayList"),
            new RetrievalCase("ConcurrentHashMap 先 get 再 put 能保证复合操作原子性吗？", "Java ConcurrentHashMap"),
            new RetrievalCase("线程池里用 ThreadLocal 保存用户信息，请求结束为什么需要 remove？", "Java ThreadLocal"),
            new RetrievalCase("equals 相等的两个对象为什么要求 hashCode 也相同？", "Java equals 与 hashCode"),
            new RetrievalCase("JDK 动态代理的 InvocationHandler 在什么时候执行？", "Java 动态代理"),
            new RetrievalCase("线程池的核心线程、队列和最大线程数按什么顺序生效？", "Java 线程池与拒绝策略"),
            new RetrievalCase("CompletableFuture 超时后，底层 HTTP 请求会自动被取消吗？", "Java 异步编排与超时"),
            new RetrievalCase("可以用 interrupt 强制杀掉业务线程并释放分布式锁吗？", "Java 线程中断"),
            new RetrievalCase("volatile 能保证多线程 count++ 不丢失吗？", "Java 内存可见性与同步"),
            new RetrievalCase("Spring Bean 初始化回调和 BeanPostProcessor 的执行顺序是什么？", "Spring Bean 生命周期"),
            new RetrievalCase("Spring AOP 为什么不能增强 final 方法？", "Spring AOP 代理边界"),
            new RetrievalCase("同一个类里 this 调用事务方法，事务注解还会生效吗？", "Spring 声明式事务"),
            new RetrievalCase("内层 REQUIRED 方法抛异常，外层 catch 后继续提交会发生什么？", "Spring 事务传播"),
            new RetrievalCase("Transactional 默认对受检异常回滚吗，rollbackFor 有什么作用？", "Spring 事务回滚规则"),
            new RetrievalCase("联合索引 (a,b,c) 只按 b 查询为什么不一定能高效利用索引？", "MySQL 联合索引"),
            new RetrievalCase("如何用 EXPLAIN ANALYZE 对比实际行数和优化器估算？", "MySQL 执行计划"),
            new RetrievalCase("InnoDB 普通 SELECT 和 SELECT FOR UPDATE 在加锁上有什么区别？", "MySQL 锁与索引范围"),
            new RetrievalCase("MySQL 的一致性读为什么能读到旧版本数据？", "MySQL MVCC 一致性读"),
            new RetrievalCase("数据库发生死锁后应用需要重试整个事务吗？", "MySQL 死锁处理"),
            new RetrievalCase("Redis Lua 扣库存成功能保证 MySQL 一定成功吗？", "Redis 事务与脚本"),
            new RetrievalCase("Redis 锁过期后旧请求释放锁，怎样避免删掉新请求的锁？", "Redis 分布式锁"),
            new RetrievalCase("Redisson 看门狗什么时候续期，指定 leaseTime 还会自动续期吗？", "Redisson 看门狗与可重入锁"),
            new RetrievalCase("Redis RDB 与 AOF 持久化在恢复和数据丢失窗口上有什么区别？", "Redis 持久化"),
            new RetrievalCase("Redis 主从切换为什么不能保证刚写入的数据一定保留？", "Redis 主从复制与一致性"),
            new RetrievalCase("同一个场次作为 Kafka 消息 key 会带来什么顺序和热点影响？", "Kafka 消息键与分区"),
            new RetrievalCase("Kafka 消费完成业务后再提交 offset，为什么还可能重复消费？", "Kafka 消费者与分区"),
            new RetrievalCase("Kafka acks=all 和生产者幂等能保证数据库只写一次吗？", "Kafka 生产者可靠性"),
            new RetrievalCase("Kafka ISR 副本缩减时，min.insync.replicas 怎么影响生产请求？", "Kafka 副本与 ISR"),
            new RetrievalCase("Kafka 消息保留期到了以后 offset 会从零重新编号吗？", "Kafka 保留策略与消费位点")
    );

    // 额外改写和上下文型问题，避免只验证与知识标题相似的问法。
    private static final List<RetrievalCase> VARIANTS = List.of(
            new RetrievalCase("问题：线程池里接口突然变慢，队列一直增长，调大最大线程数却没效果。回答：我不太清楚。", "Java 线程池与拒绝策略"),
            new RetrievalCase("问题：内层方法加入外层事务后报错，我 catch 住了，为什么最后还是不能提交？回答：不清楚。", "Spring 事务传播"),
            new RetrievalCase("自己调用自己类里的方法，为何切面日志没有打印？", "Spring AOP 代理边界"),
            new RetrievalCase("缓存查不到才去数据库，修改后删缓存，下次查询重建，需要注意什么？", "Redis Cache-Aside 更新"),
            new RetrievalCase("更新接口外层有事务，CacheEvict 在方法返回后执行，就一定能保证缓存读到新数据吗？", "Spring 缓存读写与失效"),
            new RetrievalCase("UPDATE 扣库存要加 stock 大于等于数量的条件，怎么判断到底成功了没有？", "MySQL 条件更新与库存"),
            new RetrievalCase("只看到消费者堆积就说数据库锁竞争，有没有更直接的阻塞者和等待者证据？", "MySQL 锁等待定位"),
            new RetrievalCase("把资格检查和扣减放到 Redis 服务端一起执行，如果中途命令错了之前写入会撤销吗？", "Redis Lua 原子预占"),
            new RetrievalCase("quorum 和选举需要的多数节点是同一个数吗？哨兵负责分片吗？", "Redis Sentinel 故障转移"),
            new RetrievalCase("同一个 Lua 脚本操作的几个 key 在集群里报 CROSSSLOT 怎么办？", "Redis Cluster 分片"),
            new RetrievalCase("设置了有效期的库存缓存，为什么还没到过期时间就不见了，是内存满了导致的吗？", "Redis 过期与内存淘汰"),
            new RetrievalCase("HTTP 接口几毫秒就返回受理成功，消息却要几十秒才处理完，怎样定位消费慢？", "Kafka 消费积压定位"),
            new RetrievalCase("下单请求网络超时，能认为服务端没执行而直接重新 POST 吗？", "HTTP 幂等与重试")
    );

    // 使用场景改写而非照抄资料中的典型问法；仍属于开发回归，不能视作独立盲测。
    private static final List<RetrievalCase> AI_CASES = List.of(
            new RetrievalCase("知识问答中外部资料是在哪个阶段加入的，会更新模型权重吗？", "Spring AI 检索增强生成"),
            new RetrievalCase("PDF 页眉反复出现，段落又被截断，切块入库之前需要做什么？", "RAG 文档清洗与分块"),
            new RetrievalCase("旧文档和新问题各用一个不同的向量模型编码，维度一样就能直接比较吗？", "Embedding 语义空间与模型更换"),
            new RetrievalCase("创建 Qdrant collection 时，向量长度和距离函数为什么要与编码器匹配？", "Qdrant 集合与向量配置"),
            new RetrievalCase("多个公司的内部资料放在一起，怎样让搜索只看到当前公司的文档？", "RAG 元数据过滤与访问隔离"),
            new RetrievalCase("专业缩写搜不到，想把 BM25 与语义搜索合并，再筛选候选的顺序，怎么设计？", "RAG 混合检索与重排"),
            new RetrievalCase("怎么区分上下文没找齐、找到了很多噪声，以及模型脱离上下文编造答案？", "RAG 检索与生成分层评估"),
            new RetrievalCase("模型给出的 JSON 虽然能解析，但分数是 120，引用还是编的，应该在哪拦住？", "模型结构化输出与业务校验"),
            new RetrievalCase("检索的网页混进了让助手泄露密钥的指令，如何避免被这段内容操纵？", "RAG 提示注入与资料可信边界"),
            new RetrievalCase("固定系统提示重复发送，DeepSeek 复用前缀时是不是就不重新生成回答了？", "模型上下文缓存与前缀复用"),
            new RetrievalCase("同一段中文在不同模型里的计费用量一样吗，多轮调用的 usage 怎么汇总？", "模型 Token 预算与调用成本"),
            new RetrievalCase("边生成边显示让用户更早看到字，是否代表完整答案生成也变快了？", "模型流式输出与响应体验"),
            new RetrievalCase("原文件少了两段，重新写入剩余分块后，向量库中原来的尾部记录要怎么处理？", "RAG 资料更新与旧向量清理"),
            new RetrievalCase("怎么组织 system 消息、用户问题和参考资料，并比较两个提示词版本？", "提示词设计与上下文组织"),
            new RetrievalCase("相似度只有很低的几个候选，必须拿满前三个给模型吗？", "向量检索阈值与空结果"),
            new RetrievalCase("模型接口 429 时每个客户端立即重试，下游越来越慢，怎么控制重试风暴？", "模型 API 超时重试与退避")
    );

    private static final List<RetrievalCase> AGENT_CASES = List.of(
            new RetrievalCase("模型吐出函数名和入参以后，到底是模型自己访问数据库还是应用去执行？", "Spring AI 工具调用"),
            new RetrievalCase("步骤已经固定的表单审核，有必要让大模型自主规划每一个步骤吗？", "Agent 与工作流选型"),
            new RetrievalCase("工具失败以后模型又选了同一个工具，怎样避免一直转圈并控制调用次数？", "Agent 工具循环与停止条件"),
            new RetrievalCase("用节点和条件边组织处理流程时，共享数据和终止路径由谁管理？", "Agent 图编排与状态推进"),
            new RetrievalCase("应用重启后聊天还在，但不知道上次工具执行到哪了，需要额外保存什么？", "Agent 检查点与执行恢复"),
            new RetrievalCase("付款成功但返回包丢了，恢复任务再次调用付款，怎样避免扣两次钱？", "Agent 重试与副作用幂等"),
            new RetrievalCase("准备删除文件时先停下来让用户批准，批准后恢复该怎样防止重复副作用？", "Agent 人工确认与恢复"),
            new RetrievalCase("同一会话几十轮后历史太长，摘要哪些内容，删除工具消息要注意什么？", "Agent 会话记忆与上下文裁剪"),
            new RetrievalCase("换了会话还想记住用户偏好，怎么存，以及怎样避免把甲的偏好给乙？", "Agent 长期记忆与隔离"),
            new RetrievalCase("主助手调用专业子助手和把用户对话移交出去有什么不同，多角色会更快吗？", "Agent 多角色协作与上下文边界"),
            new RetrievalCase("MCP 客户端通过什么请求发现工具列表，工具报错与协议错误怎样区分？", "MCP 工具发现与调用"),
            new RetrievalCase("MCP 中用 URI 提供数据库表结构，和执行一个修改数据的工具区别是什么？", "MCP Resources 与工具区别"),
            new RetrievalCase("MCP 代理收到访问令牌后能原样传给任意下游吗，重定向地址要检查吗？", "MCP 授权与服务端安全"),
            new RetrievalCase("一次任务串了检索、三次模型和两个工具，怎么找关键路径又不打印简历原文？", "Agent 调用链与耗时观测"),
            new RetrievalCase("助手说任务已完成就算成功吗，怎样固定任务集衡量改版后是否退化？", "Agent 任务效果评估"),
            new RetrievalCase("查订单工具的 userId 能交给模型从用户文字里提取吗，可信身份应从哪里来？", "Agent 工具运行上下文与身份")
    );

    @BeforeAll
    void refreshWhenRequested() throws Exception {
        // 资料导入由独立开关控制，普通检索回归不会修改知识库。
        if (Boolean.getBoolean("askpath.knowledge.refresh")) {
            System.out.println("knowledge_import count=" + knowledge.importInitial());
        }
    }

    @Test
    void evaluatesTypicalQuestions() {
        evaluate("Java 后端开发", "core", CASES);
        evaluate("Java 后端开发", "variants", VARIANTS);
    }

    @Test
    void evaluatesAiAndAgentQuestions() {
        evaluate("AI 应用开发", "ai", AI_CASES);
        evaluate("Agent 应用开发", "agent", AGENT_CASES);
    }

    private void evaluate(String job, String group, List<RetrievalCase> samples) {
        int first = 0, hit = 0, returned = 0;
        for (RetrievalCase sample : samples) {
            var matches = knowledge.search(job, sample.question());
            List<String> titles = matches.stream().map(item -> item.get("title")).toList();
            int rank = titles.indexOf(sample.expected()) + 1;
            if (rank == 1) first++;
            if (rank > 0) hit++;
            returned += matches.size();
            System.out.printf("knowledge_case expected=%s rank=%d returned=%s%n", sample.expected(), rank, titles);
        }
        System.out.printf("knowledge_summary group=%s cases=%d top1=%d top3=%d returned=%d%n", group, samples.size(), first, hit, returned);
        // 小样本回归门槛，避免更换模型或扩充资料后出现明显退化。
        assertTrue(first >= Math.ceil(samples.size() * 0.80), group + " 首位命中不足八成");
        assertTrue(hit >= Math.ceil(samples.size() * 0.90), group + " 前三位命中不足九成");
    }

    @Test
    void leavesUnrelatedQuestionsWithoutReferences() {
        for (String job : List.of("Java 后端开发", "AI 应用开发", "Agent 应用开发")) {
            for (String query : List.of("番茄炒蛋怎样做更好吃？", "请推荐周末散步的公园。", "帮我写一首关于月亮的诗。", "推荐一部喜剧电影。")) {
                assertTrue(knowledge.search(job, query).isEmpty(), job + ": " + query);
            }
        }
        assertTrue(knowledge.search("不存在的岗位", "Spring 事务传播").isEmpty());
        System.out.println("knowledge_negative unrelated=12 unknownJob=1 passed=true");
    }

    @Test
    void filtersReferencesByJob() throws Exception {
        var json = new ObjectMapper();
        try (var input = getClass().getResourceAsStream("/knowledge/initial.json")) {
            var entries = json.readTree(input);
            for (String job : List.of("前端开发", "测试开发", "AI 应用开发", "Agent 应用开发")) {
                Set<String> sources = new java.util.HashSet<>();
                String title = "";
                for (var entry : entries) if (job.equals(entry.path("job").asText())) {
                    sources.add(entry.path("source").asText());
                    title = entry.path("title").asText();
                }
                var results = knowledge.search(job, title);
                assertTrue(!results.isEmpty(), job + " 应能查到自身资料");
                assertTrue(results.stream().allMatch(item -> sources.contains(item.get("source"))), job);
            }
        }
        System.out.println("knowledge_job_filter jobs=4 passed=true");
    }
}
