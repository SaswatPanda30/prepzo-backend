
package com.prepzo.backend.dto;

import java.time.Instant;

public record FirestoreResumeResponse(
        String id,
        String title,
        String originalFilename,
        Long fileSize,
        String contentType,
        Boolean isDefault,
        Instant createdAt,
        Instant updatedAt,
        Integer atsScore,
        Instant atsAnalyzedAt
) {}
