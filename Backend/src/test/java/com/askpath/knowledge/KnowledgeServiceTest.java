package com.askpath.knowledge;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 本地模拟外部接口，验证岗位隔离、相关性过滤、降级和可重复导入，不消耗模型额度。 */
class KnowledgeServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private KnowledgeService knowledge;
    private JsonNode queryRequest;
    private final List<String> embeddingInputs = new ArrayList<>();
    private final List<String> importedIds = new ArrayList<>();
    private List<Map<String, Object>> points = List.of();
    private List<Double> vector = List.of(0.1, 0.2);
    private int embeddingStatus = 200, qdrantStatus = 200;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            Map<String, ?> response = Map.of("result", Map.of());
            int status = 200;
            if (path.equals("/embeddings")) {
                var request = json.readTree(exchange.getRequestBody());
                embeddingInputs.add(request.path("input").path(0).asText());
                response = Map.of("data", List.of(Map.of("embedding", vector)));
                status = embeddingStatus;
            } else if (path.endsWith("/points/query")) {
                queryRequest = json.readTree(exchange.getRequestBody());
                response = Map.of("result", Map.of("points", points));
                status = qdrantStatus;
            } else if (path.endsWith("/points")) {
                var point = json.readTree(exchange.getRequestBody()).path("points").path(0);
                importedIds.add(point.path("id").asText());
            }
            byte[] bytes = json.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        knowledge = client(true);
    }

    @AfterEach
    void tearDown() { server.stop(0); }

    private KnowledgeService client(boolean enabled) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        return new KnowledgeService(json, url, url, "test-key", "test-model", "test", 2, enabled, 0.60, 0.10);
    }

    private Map<String, Object> point(String title, double score) {
        return Map.of("score", score, "payload", Map.of("job", "Java 后端开发", "title", title,
                "content", title + "的参考资料", "source", "https://example.org/" + title));
    }

    @Test
    void keepsCloseCandidatesAndSendsJobFilter() {
        points = List.of(point("事务传播", 0.88), point("回滚规则", 0.82), point("无关资料", 0.66));
        var results = knowledge.search("Java 后端开发", "内层事务失败怎么处理");
        assertEquals(List.of("事务传播", "回滚规则"), results.stream().map(item -> item.get("title")).toList());
        assertEquals("Java 后端开发", queryRequest.path("filter").path("must").path(0).path("match").path("value").asText());
        assertEquals(3, queryRequest.path("limit").asInt());
        assertEquals(0.60, queryRequest.path("score_threshold").asDouble());
        assertTrue(queryRequest.path("with_payload").asBoolean());
        assertEquals("内层事务失败怎么处理", embeddingInputs.getFirst());
    }

    @Test
    void returnsNothingWhenAllCandidatesAreWeak() {
        points = List.of(point("低相关资料", 0.59));
        assertTrue(knowledge.search("Java 后端开发", "没有对应资料的问题").isEmpty());
    }

    @Test
    void skipsDisabledAndBlankQueries() {
        assertTrue(client(false).search("Java 后端开发", "事务").isEmpty());
        assertTrue(knowledge.search("Java 后端开发", " ").isEmpty());
        assertTrue(knowledge.search("Java 后端开发", null).isEmpty());
        assertTrue(embeddingInputs.isEmpty());
        assertNull(queryRequest);
    }

    @Test
    void degradesWhenEmbeddingFailsOrHasWrongDimensions() {
        embeddingStatus = 503;
        assertTrue(knowledge.search("Java 后端开发", "事务").isEmpty());
        embeddingStatus = 200;
        vector = List.of(0.1);
        assertTrue(knowledge.search("Java 后端开发", "事务").isEmpty());
        assertNull(queryRequest);
    }

    @Test
    void degradesWhenQdrantFails() {
        qdrantStatus = 503;
        assertTrue(knowledge.search("Java 后端开发", "事务").isEmpty());
        assertEquals(1, embeddingInputs.size());
        assertNotNull(queryRequest);
    }

    @Test
    void reimportUpdatesStableIdsAndEmbedsTitleWithContent() throws Exception {
        int count = knowledge.importInitial();
        List<String> firstIds = List.copyOf(importedIds);
        assertEquals(count, knowledge.importInitial());
        assertEquals(count, new HashSet<>(firstIds).size());
        assertEquals(firstIds, importedIds.subList(count, importedIds.size()));
        assertTrue(embeddingInputs.getFirst().startsWith("Java HashMap API\n"));
    }

    @Test
    void bundledDocumentsHaveUniqueIdentitiesAndTraceableSources() throws Exception {
        try (var input = getClass().getResourceAsStream("/knowledge/initial.json")) {
            var entries = json.readTree(input);
            Set<String> identities = new HashSet<>();
            for (var entry : entries) {
                for (String field : List.of("job", "title", "source", "content")) {
                    assertFalse(entry.path(field).asText().isBlank(), field);
                }
                URI source = URI.create(entry.path("source").asText());
                assertEquals("https", source.getScheme());
                assertNotNull(source.getHost());
                assertTrue(identities.add(entry.path("job").asText() + "|" + source));
                if (Set.of("AI 应用开发", "Agent 应用开发").contains(entry.path("job").asText())) {
                    assertEquals(2, entry.path("questions").size(), entry.path("title").asText());
                    assertTrue(entry.path("content").asText().contains("考察参考："));
                }
            }
        }
    }
}
