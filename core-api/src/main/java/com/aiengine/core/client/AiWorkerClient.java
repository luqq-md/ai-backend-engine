package com.aiengine.core.client;

import com.aiengine.core.config.AiWorkerProperties;
import com.aiengine.core.config.CorrelationIdFilter;
import com.aiengine.core.config.RequestContext;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import com.aiengine.core.dto.StreamRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;

@Component
public class AiWorkerClient {

    private final RestClient restClient;
    private final HttpClient httpClient;
    private final AiWorkerProperties props;
    private final JsonMapper jsonMapper;

    public AiWorkerClient(
            RestClient aiWorkerRestClient,
            HttpClient aiWorkerHttpClient,
            AiWorkerProperties props,
            JsonMapper jsonMapper
    ) {
        this.restClient = aiWorkerRestClient;
        this.httpClient = aiWorkerHttpClient;
        this.props = props;
        this.jsonMapper = jsonMapper;
    }

    public AnalyzeResponse analyze(AnalyzeRequest request) {
        return restClient.post()
                .uri("/internal/analyze")
                .header(CorrelationIdFilter.HEADER_NAME, RequestContext.currentRequestId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(AnalyzeResponse.class);
    }

    public void stream(StreamRequest request, String requestId, Consumer<String> onDataLine)
            throws IOException, InterruptedException {
        String bodyJson = jsonMapper.writeValueAsString(request);

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(props.baseUrl() + "/internal/stream"))
                .timeout(Duration.ofMillis(props.readTimeoutMs()))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                .header(CorrelationIdFilter.HEADER_NAME, requestId)
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                .build();

        HttpResponse<Stream<String>> response = httpClient.send(
                httpRequest,
                HttpResponse.BodyHandlers.ofLines()
        );

        if (response.statusCode() != 200) {
            try (Stream<String> errorLines = response.body()) {
                String errorBody = String.join("\n", errorLines.toList());
                throw new IllegalStateException(
                        "ai-worker stream failed with HTTP " + response.statusCode() + ": " + errorBody
                );
            }
        }

        try (Stream<String> lines = response.body()) {
            lines.forEach(line -> {
                if (line.startsWith("data: ")) {
                    onDataLine.accept(line.substring(6));
                }
            });
        }
    }
}
