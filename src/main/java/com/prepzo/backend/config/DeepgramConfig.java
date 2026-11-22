
package com.prepzo.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

@Configuration
public class DeepgramConfig {

    @Value("${deepgram.api-key}")
    private String apiKey;

    @Bean
    public RestClient deepgramRestClient() {

        return RestClient.builder()
                .baseUrl("https://api.deepgram.com")
                .defaultHeader(
                        HttpHeaders.AUTHORIZATION,
                        "Token " + apiKey
                )
                .build();
    }
}
