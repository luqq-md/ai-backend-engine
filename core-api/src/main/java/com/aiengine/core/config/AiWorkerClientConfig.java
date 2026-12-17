package com.aiengine.core.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(AiWorkerProperties.class)
public class AiWorkerClientConfig {

    @Bean
    public HttpClient aiWorkerHttpClient(AiWorkerProperties props) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(props.connectTimeoutMs()))
                .build();
    }


    @Bean
    public RestClient aiWorkerRestClient(
            RestClient.Builder builder,
            HttpClient aiWorkerHttpClient,
            AiWorkerProperties props
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(aiWorkerHttpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(props.readTimeoutMs()));

        return builder
                .baseUrl(props.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
