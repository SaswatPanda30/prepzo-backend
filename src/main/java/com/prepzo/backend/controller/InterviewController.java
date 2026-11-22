
package com.prepzo.backend.controller;

import com.prepzo.backend.entity.InterviewSession;
import com.prepzo.backend.service.GeminiInterviewService;
import com.prepzo.backend.service.ResumeService;
import com.prepzo.backend.service.InterviewSessionService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/interviews")
public class InterviewController {

    private final GeminiInterviewService geminiInterviewService;
    private final ResumeService resumeService;
    private final InterviewSessionService interviewSessionService;
    private final ObjectMapper objectMapper;

    public InterviewController(
            GeminiInterviewService geminiInterviewService,
            ResumeService resumeService,
            InterviewSessionService interviewSessionService,
            ObjectMapper objectMapper) {

        this.geminiInterviewService = geminiInterviewService;
        this.resumeService = resumeService;
        this.interviewSessionService = interviewSessionService;
        this.objectMapper = objectMapper;
    }

    // Dashboard statistics and recent interview sessions
    @GetMapping("/dashboard")
    public ResponseEntity<DashboardResponse> getDashboard(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        List<InterviewSession> sessions =
                interviewSessionService.getUserSessions(firebaseUid);

        // Count only normally completed interviews
        List<InterviewSession> completedSessions = sessions.stream()
                .filter(session ->
                        "COMPLETED".equals(session.getStatus()))
                .toList();

        long completedInterviews = completedSessions.size();

        // Count answers across all sessions
        int totalQuestionsAnswered = sessions.stream()
                .mapToInt(session ->
                        session.getAnsweredQuestions() == null
                                ? 0
                                : session.getAnsweredQuestions())
                .sum();

        // Include completed and early-ended sessions in average score
        BigDecimal averageScore = sessions.stream()
                .filter(session ->
                        "COMPLETED".equals(session.getStatus())
                                || "EARLY_ENDED".equals(session.getStatus()))
                .map(InterviewSession::getOverallScore)
                .filter(score -> score != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long scoredInterviews = sessions.stream()
                .filter(session ->
                        "COMPLETED".equals(session.getStatus())
                                || "EARLY_ENDED".equals(session.getStatus()))
                .filter(session -> session.getOverallScore() != null)
                .count();

        if (scoredInterviews > 0) {
            averageScore = averageScore.divide(
                    BigDecimal.valueOf(scoredInterviews),
                    1,
                    RoundingMode.HALF_UP
            );
        } else {
            averageScore = BigDecimal.ZERO;
        }

        // Latest five sessions, including early-ended and in-progress
        List<RecentSessionResponse> recentSessions = sessions.stream()
                .limit(5)
                .map(session -> new RecentSessionResponse(
                        session.getId(),
                        session.getJobRole(),
                        session.getInterviewType(),
                        session.getDifficulty(),
                        session.getStatus(),
                        session.getAnsweredQuestions(),
                        session.getOverallScore(),
                        session.getDurationSeconds(),
                        session.getStartedAt(),
                        session.getCompletedAt()
                ))
                .toList();

        return ResponseEntity.ok(
                new DashboardResponse(
                        completedInterviews,
                        averageScore,
                        totalQuestionsAnswered,
                        recentSessions
                )
        );
    }

    // Create a new interview session
    @PostMapping("/start")
    public ResponseEntity<StartInterviewResponse> startInterview(
            @Valid @RequestBody StartInterviewRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSession session = interviewSessionService.startSession(
                firebaseUid,
                request.resumeId(),
                request.jobRole(),
                request.interviewType(),
                request.difficulty(),
                request.durationMinutes()
        );

        return ResponseEntity.ok(
                new StartInterviewResponse(
                        session.getId(),
                        session.getStatus(),
                        session.getStartedAt()
                )
        );
    }

    // Generate personalized opening question
    @PostMapping("/questions")
    public ResponseEntity<InterviewQuestionResponse> generateQuestion(
            @Valid @RequestBody InterviewQuestionRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        String resumeText = resumeService.getResumeExtractedText(
                firebaseUid,
                request.resumeId()
        );

        String question = geminiInterviewService.generateOpeningQuestion(
                resumeText,
                request.jobRole(),
                request.interviewType(),
                request.difficulty()
        );

        return ResponseEntity.ok(
                new InterviewQuestionResponse(question)
        );
    }

    // Evaluate and save candidate answer
    @PostMapping("/evaluate")
    public ResponseEntity<InterviewEvaluationResponse> evaluateAnswer(
            @Valid @RequestBody InterviewEvaluationRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        String evaluation = geminiInterviewService.evaluateAnswer(
                request.question(),
                request.candidateAnswer(),
                request.jobRole(),
                request.difficulty()
        );

        try {
            JsonNode evaluationJson = objectMapper.readTree(evaluation);

            interviewSessionService.saveAnswer(
                    firebaseUid,
                    request.sessionId(),
                    request.question(),
                    request.candidateAnswer(),
                    evaluationJson
            );

            return ResponseEntity.ok(
                    new InterviewEvaluationResponse(evaluationJson)
            );

        } catch (JacksonException e) {
            throw new IllegalStateException(
                    "Gemini returned an invalid evaluation JSON.",
                    e
            );
        }
    }

    // Complete an interview normally
    @PostMapping("/{sessionId}/complete")
    public ResponseEntity<CompleteInterviewResponse> completeInterview(
            @PathVariable Long sessionId,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSession session = interviewSessionService.completeSession(
                firebaseUid,
                sessionId
        );

        return ResponseEntity.ok(
                new CompleteInterviewResponse(
                        session.getId(),
                        session.getStatus(),
                        session.getAnsweredQuestions(),
                        session.getOverallScore(),
                        session.getDurationSeconds(),
                        session.getCompletedAt()
                )
        );
    }

    // End an interview early
    @PostMapping("/{sessionId}/end-early")
    public ResponseEntity<CompleteInterviewResponse> endInterviewEarly(
            @PathVariable Long sessionId,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSession session =
                interviewSessionService.endSessionEarly(
                        firebaseUid,
                        sessionId
                );

        return ResponseEntity.ok(
                new CompleteInterviewResponse(
                        session.getId(),
                        session.getStatus(),
                        session.getAnsweredQuestions(),
                        session.getOverallScore(),
                        session.getDurationSeconds(),
                        session.getCompletedAt()
                )
        );
    }

    // Generate a new question when candidate skips
    @PostMapping("/skip")
    public ResponseEntity<InterviewQuestionResponse> skipQuestion(
            @Valid @RequestBody SkipQuestionRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        String resumeText = resumeService.getResumeExtractedText(
                firebaseUid,
                request.resumeId()
        );

        String nextQuestion = geminiInterviewService.generateNextQuestion(
                resumeText,
                request.jobRole(),
                request.interviewType(),
                request.difficulty(),
                request.currentQuestion(),
                request.previousQuestions()
        );

        return ResponseEntity.ok(
                new InterviewQuestionResponse(nextQuestion)
        );
    }

    // Dashboard response
    public record DashboardResponse(
            long completedInterviews,
            BigDecimal averageScore,
            int totalQuestionsAnswered,
            List<RecentSessionResponse> recentSessions
    ) {}

    // Recent interview session response
    public record RecentSessionResponse(
            Long sessionId,
            String jobRole,
            String interviewType,
            String difficulty,
            String status,
            Integer answeredQuestions,
            BigDecimal overallScore,
            Integer durationSeconds,
            LocalDateTime startedAt,
            LocalDateTime completedAt
    ) {}

    // Start interview request
    public record StartInterviewRequest(
            @NotNull(message = "Resume ID is required")
            Long resumeId,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Interview type is required")
            String interviewType,

            @NotBlank(message = "Difficulty is required")
            String difficulty,

            @NotNull(message = "Duration is required")
            @Min(value = 1, message = "Duration must be at least 1 minute")
            Integer durationMinutes
    ) {}

    // Start interview response
    public record StartInterviewResponse(
            Long sessionId,
            String status,
            LocalDateTime startedAt
    ) {}

    // Opening question request
    public record InterviewQuestionRequest(
            @NotNull(message = "Resume ID is required")
            Long resumeId,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Interview type is required")
            String interviewType,

            @NotBlank(message = "Difficulty is required")
            String difficulty
    ) {}

    // Opening question response
    public record InterviewQuestionResponse(String question) {}

    // Evaluation request
    public record InterviewEvaluationRequest(
            @NotNull(message = "Session ID is required")
            Long sessionId,

            @NotBlank(message = "Question is required")
            String question,

            @NotBlank(message = "Candidate answer is required")
            String candidateAnswer,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Difficulty is required")
            String difficulty
    ) {}

    // Evaluation response
    public record InterviewEvaluationResponse(JsonNode evaluation) {}

    // Complete or early-ended interview response
    public record CompleteInterviewResponse(
            Long sessionId,
            String status,
            Integer answeredQuestions,
            BigDecimal overallScore,
            Integer durationSeconds,
            LocalDateTime completedAt
    ) {}

    // Skip question request
    public record SkipQuestionRequest(
            @NotNull(message = "Resume ID is required")
            Long resumeId,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Interview type is required")
            String interviewType,

            @NotBlank(message = "Difficulty is required")
            String difficulty,

            @NotBlank(message = "Current question is required")
            String currentQuestion,

            List<String> previousQuestions
    ) {}
}
