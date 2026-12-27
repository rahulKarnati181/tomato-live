package com.rahulkarnati.tomato.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

// talks to provider with an OpenAI-compatible API
@Component
public class LlmClient {
    private final RestClient http;
    private final ObjectMapper json;
    private final String key;
    private final String model;

    public LlmClient(ObjectMapper json,
                     @Value("${app.llm.base-url}") String baseUrl,
                     @Value("${app.llm.key}") String key,
                     @Value("${app.llm.model}") String model) {
        this.json = json;
        this.key = key;
        this.model = model;
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(12));
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
    }

    public boolean isConfigured() { return !key.isBlank(); }

    // sends the conversation so far, returns the assistant's next message
    public JsonNode chat(Object messages, Object tools) {
        String reply = http.post().uri("/chat/completions")
                .header("Authorization", "Bearer " + key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.writeValueAsString(Map.of(
                        "model", model, "messages", messages, "tools", tools, "tool_choice", "auto")))
                .retrieve()
                .body(String.class);
        return json.readTree(reply).at("/choices/0/message");
    }
}