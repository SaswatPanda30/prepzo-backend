
package com.prepzo.backend.controller;

import com.prepzo.backend.service.DeepgramService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/deepgram")
public class DeepgramController {

    private final DeepgramService deepgramService;

    public DeepgramController(DeepgramService deepgramService) {
        this.deepgramService = deepgramService;
    }

    @GetMapping("/token")
    public ResponseEntity<DeepgramService.DeepgramTokenResponse> getToken() {
        return ResponseEntity.ok(
                deepgramService.generateTemporaryToken()
        );
    }
}
