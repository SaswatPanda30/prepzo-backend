
package com.prepzo.backend.dto;

import java.time.LocalDateTime;
import java.util.List;

public record FirestoreATSAnalysisResponse(
        String resumeId,
        Integer overallScore,
        String scoreLabel,
        List<CategoryScore> categoryScores,
        List<String> strengths,
        List<String> weaknesses,
        List<String> missingKeywords,
        List<String> recommendations,
        String summary,
        LocalDateTime analyzedAt
) {
    public record CategoryScore(
            String category,
            Integer score,
            Integer maxScore,
            String feedback
    ) {}
}
