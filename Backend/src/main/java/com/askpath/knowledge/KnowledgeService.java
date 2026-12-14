package com.askpath.knowledge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 按岗位导入和检索平台知识，Qdrant 保存向量及来源信息。 */
@Service
public class KnowledgeService {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);
    private final RestClient embeddings;
    private final RestClient qdrant;
    private final ObjectMapper json;
    private final String apiKey;
    private final String model;
    private final String collection;
    private final int dimensions;
    private final boolean enabled;
    private final double minScore;
    private final double maxScoreGap;

    public KnowledgeService(ObjectMapper json, @Value("${app.knowledge.embedding-url}") String embeddingUrl,
            @Value("${app.knowledge.qdrant-url}") String qdrantUrl, @Value("${app.knowledge.embedding-api-key}") String apiKey,
            @Value("${app.knowledge.embedding-model}") String model, @Value("${app.knowledge.collection}") String collection,
            @Value("${app.knowledge.dimensions}") int dimensions, @Value("${app.knowledge.enabled}") boolean enabled,
            @Value("${app.knowledge.min-score:0.55}") double minScore,
            @Value("${app.knowledge.max-score-gap:0.10}") double maxScoreGap) {
        // 知识检索是辅助步骤，限制等待时间以便服务不可用时及时降级。
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory embeddingRequests = new JdkClientHttpRequestFactory(http);
        embeddingRequests.setReadTimeout(Duration.ofSeconds(20));
        JdkClientHttpRequestFactory qdrantRequests = new JdkClientHttpRequestFactory(http);
        qdrantRequests.setReadTimeout(Duration.ofSeconds(5));
        this.embeddings = RestClient.builder().baseUrl(embeddingUrl).requestFactory(embeddingRequests).build();
        this.qdrant = RestClient.builder().baseUrl(qdrantUrl).requestFactory(qdrantRequests).build();
        this.json = json;
        this.apiKey = apiKey;
        this.model = model;
        this.collection = collection;
        this.dimensions = dimensions;
        this.enabled = enabled;
        this.minScore = minScore;
        this.maxScoreGap = maxScoreGap;
    }

    /** 手动执行一次导入；相同资料使用固定 ID，可以安全重复导入。 */
    public int importInitial() throws IOException {
        requireKey();
        ensureCollection();
        JsonNode entries;
        try (var input = new ClassPathResource("knowledge/initial.json").getInputStream()) {
            entries = json.readTree(input);
        }
        int imported = 0;
        for (JsonNode entry : entries) {
            String content = entry.path("content").asText();
            // 标题、典型问法和正文共同向量化，兼顾技术名词与口语化提问。
            StringBuilder input = new StringBuilder(entry.path("title").asText()).append('\n');
            for (JsonNode question : entry.path("questions")) input.append(question.asText()).append('\n');
            JsonNode vector = embed(input.append(content).toString());
            String id = UUID.nameUUIDFromBytes((entry.path("job").asText() + "|" + entry.path("source").asText()).getBytes(StandardCharsets.UTF_8)).toString();
            Map<String, Object> payload = Map.of("job", entry.path("job").asText(), "title", entry.path("title").asText(),
                    "source", entry.path("source").asText(), "content", content);
            qdrant.put().uri("/collections/{collection}/points?wait=true", collection).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("points", List.of(Map.of("id", id, "vector", vector, "payload", payload)))).retrieve().toBodilessEntity();
            imported++;
        }
        return imported;
    }

    /** 知识库关闭或检索失败时，面试继续运行；失败会记录日志。 */
    public List<Map<String, String>> search(String job, String query) {
        if (!enabled || query == null || query.isBlank()) return List.of();
        try {
            JsonNode vector = embed(query.length() > 2000 ? query.substring(0, 2000) : query);
            Map<String, Object> filter = Map.of("must", List.of(Map.of("key", "job", "match", Map.of("value", job))));
            JsonNode response = qdrant.post().uri("/collections/{collection}/points/query", collection).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", vector, "filter", filter, "limit", 3, "with_payload", true, "score_threshold", minScore))
                    .retrieve().body(JsonNode.class);
            List<Map<String, String>> results = new ArrayList<>();
            if (response == null) return results;
            JsonNode points = response.path("result").path("points");
            // 不凑满三条：同时过滤绝对分数过低、与首条差距过大的候选，减少无关上下文。
            double cutoff = Math.max(minScore, points.path(0).path("score").asDouble() - maxScoreGap);
            for (JsonNode point : points) {
                if (point.path("score").asDouble() < cutoff) continue;
                JsonNode payload = point.path("payload");
                results.add(Map.of("title", payload.path("title").asText(), "source", payload.path("source").asText(),
                        "content", payload.path("content").asText()));
                log.debug("knowledge_match job={} title={} score={}", job, payload.path("title").asText(), point.path("score").asDouble());
            }
            return results;
        } catch (Exception e) {
            log.warn("岗位知识检索失败，本次继续面试：{}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private JsonNode embed(String text) {
        requireKey();
        JsonNode response = embeddings.post().uri("/embeddings").headers(h -> h.setBearerAuth(apiKey))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("model", model, "input", List.of(text), "dimensions", dimensions))
                .retrieve().body(JsonNode.class);
        JsonNode vector = response == null ? json.nullNode() : response.path("data").path(0).path("embedding");
        if (!vector.isArray() || vector.size() != dimensions) throw new IllegalStateException("Embedding 向量维度与配置不一致");
        return vector;
    }

    private void ensureCollection() {
        try {
            qdrant.get().uri("/collections/{collection}", collection).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            qdrant.put().uri("/collections/{collection}", collection).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("vectors", Map.of("size", dimensions, "distance", "Cosine"))).retrieve().toBodilessEntity();
        }
    }

    private void requireKey() {
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("请先配置百炼 Embedding API Key");
    }
}
