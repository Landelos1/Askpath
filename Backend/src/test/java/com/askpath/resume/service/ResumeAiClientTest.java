package com.askpath.resume.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 本地模拟模型接口，检查请求结构及异常响应，不消耗真实模型额度。 */
class ResumeAiClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private ResumeAiClient client;
    private JsonNode request;
    private String content;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            request = json.readTree(exchange.getRequestBody());
            byte[] body = json.writeValueAsBytes(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new ResumeAiClient(json, url, "test-key", "test-model", url, "test-key", "test-vision");
    }

    @AfterEach
    void tearDown() { server.stop(0); }

    @Test
    void sendsTaskAndSystemInstructionWithJsonResponseFormat() {
        content = "{\"question\":\"请介绍项目\"}";
        assertEquals("请介绍项目", client.generateJson("生成一个问题").path("question").asText());
        assertEquals("system", request.path("messages").path(0).path("role").asText());
        assertFalse(request.path("messages").path(0).path("content").asText().isBlank());
        assertEquals("生成一个问题", request.path("messages").path(1).path("content").asText());
        assertEquals("json_object", request.path("response_format").path("type").asText());
    }

    @Test
    void convertsMalformedAndNonObjectOutputToRetryableErrors() {
        content = "这不是 JSON";
        assertThrows(IllegalStateException.class, () -> client.generateJson("任务"));
        content = "[]";
        assertThrows(IllegalStateException.class, () -> client.generateJson("任务"));
    }
}
