
package com.prepzo.backend.service;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Service
public class DeepgramService {

    private final RestClient deepgramRestClient;

    public DeepgramService(RestClient deepgramRestClient) {
        this.deepgramRestClient = deepgramRestClient;
    }

    public DeepgramTokenResponse generateTemporaryToken() {

        Map<?, ?> response = deepgramRestClient
                .method(HttpMethod.POST)
                .uri("/v1/auth/grant")
                .contentType(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(Map.class);

        if (response == null || response.get("access_token") == null) {
            throw new IllegalStateException(
                    "Deepgram did not return an access token."
            );
        }

        String accessToken = response.get("access_token").toString();

        int expiresIn = response.get("expires_in") instanceof Number
                ? ((Number) response.get("expires_in")).intValue()
                : 30;

        return new DeepgramTokenResponse(accessToken, expiresIn);
    }

    public record DeepgramTokenResponse(
            String accessToken,
            int expiresIn
    ) {}
}
