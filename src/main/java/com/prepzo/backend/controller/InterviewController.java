package com.prepzo.backend.controller;

import com.prepzo.backend.service.GeminiInterviewService;
import com.prepzo.backend.service.FirestoreResumeService;
import com.prepzo.backend.service.FirestoreInterviewService;
import com.prepzo.backend.service.FirestoreInterviewService.InterviewSessionData;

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
    private final FirestoreResumeService resumeService;
    private final FirestoreInterviewService interviewService;
    private final ObjectMapper objectMapper;

    public InterviewController(
            GeminiInterviewService geminiInterviewService,
            FirestoreResumeService resumeService,
            FirestoreInterviewService interviewService,
            ObjectMapper objectMapper) {

        this.geminiInterviewService = geminiInterviewService;
        this.resumeService = resumeService;
        this.interviewService = interviewService;
        this.objectMapper = objectMapper;
    }

    // --------------------------------------------------
    // DASHBOARD
    // --------------------------------------------------

    @GetMapping("/dashboard")
    public ResponseEntity<DashboardResponse> getDashboard(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        List<InterviewSessionData> sessions =
                interviewService.getUserSessions(firebaseUid);

        List<InterviewSessionData> completedSessions =
                sessions.stream()
                        .filter(session ->
                                "COMPLETED".equals(session.status()))
                        .toList();

        long completedInterviews = completedSessions.size();

        int totalQuestionsAnswered = sessions.stream()
                .mapToInt(session ->
                        session.answeredQuestions() == null
                                ? 0
                                : session.answeredQuestions())
                .sum();

        BigDecimal totalScore = sessions.stream()
                .filter(session ->
                        "COMPLETED".equals(session.status())
                                || "EARLY_ENDED".equals(session.status()))
                .map(InterviewSessionData::overallScore)
                .filter(score -> score != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long scoredInterviews = sessions.stream()
                .filter(session ->
                        "COMPLETED".equals(session.status())
                                || "EARLY_ENDED".equals(session.status()))
                .filter(session -> session.overallScore() != null)
                .count();

        BigDecimal averageScore = scoredInterviews > 0
                ? totalScore.divide(
                BigDecimal.valueOf(scoredInterviews),
                1,
                RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        List<RecentSessionResponse> recentSessions =
                sessions.stream()
                        .limit(5)
                        .map(session -> new RecentSessionResponse(
                                session.id(),
                                session.jobRole(),
                                session.interviewType(),
                                session.difficulty(),
                                session.status(),
                                session.answeredQuestions(),
                                session.overallScore(),
                                session.durationSeconds(),
                                session.startedAt(),
                                session.completedAt()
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

    // --------------------------------------------------
    // COMPLETE INTERVIEW HISTORY
    // --------------------------------------------------

    @GetMapping("/history")
    public ResponseEntity<List<InterviewHistoryResponse>> getInterviewHistory(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        List<InterviewHistoryResponse> history =
                interviewService.getUserSessions(firebaseUid)
                        .stream()
                        .map(session -> new InterviewHistoryResponse(
                                session.id(),
                                session.id(),
                                session.resumeId(),
                                session.jobRole(),
                                session.interviewType(),
                                session.difficulty(),
                                session.status(),
                                session.answeredQuestions(),
                                session.overallScore(),
                                session.durationSeconds(),
                                session.durationMinutes(),
                                session.startedAt(),
                                session.completedAt(),
                                session.createdAt()
                        ))
                        .toList();

        return ResponseEntity.ok(history);
    }

    // --------------------------------------------------
    // START INTERVIEW
    // --------------------------------------------------

    @PostMapping("/start")
    public ResponseEntity<StartInterviewResponse> startInterview(
            @Valid @RequestBody StartInterviewRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSessionData session =
                interviewService.startSession(
                        firebaseUid,
                        request.resumeId(),
                        request.jobRole(),
                        request.interviewType(),
                        request.difficulty(),
                        request.durationMinutes()
                );

        return ResponseEntity.ok(
                new StartInterviewResponse(
                        session.id(),
                        session.status(),
                        session.startedAt()
                )
        );
    }

    // --------------------------------------------------
    // GENERATE OPENING QUESTION
    // --------------------------------------------------

    @PostMapping("/questions")
    public ResponseEntity<InterviewQuestionResponse> generateQuestion(
            @Valid @RequestBody InterviewQuestionRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        String resumeText = resumeService.getResumeExtractedText(
                firebaseUid,
                request.resumeId()
        );

        String question =
                geminiInterviewService.generateOpeningQuestion(
                        resumeText,
                        request.jobRole(),
                        request.interviewType(),
                        request.difficulty()
                );

        return ResponseEntity.ok(
                new InterviewQuestionResponse(question)
        );
    }

    // --------------------------------------------------
    // EVALUATE AND SAVE ANSWER
    // --------------------------------------------------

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

            JsonNode evaluationJson =
                    objectMapper.readTree(evaluation);

            interviewService.saveAnswer(
                    firebaseUid,
                    request.sessionId(),
                    request.question(),
                    request.candidateAnswer(),
                    evaluationJson
            );

            return ResponseEntity.ok(
                    new InterviewEvaluationResponse(evaluationJson)
            );

        } catch (JacksonException exception) {

            throw new IllegalStateException(
                    "Gemini returned an invalid evaluation JSON.",
                    exception
            );
        }
    }

    // --------------------------------------------------
    // COMPLETE INTERVIEW
    // --------------------------------------------------

    @PostMapping("/{sessionId}/complete")
    public ResponseEntity<CompleteInterviewResponse> completeInterview(
            @PathVariable String sessionId,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSessionData session =
                interviewService.completeSession(
                        firebaseUid,
                        sessionId
                );

        return ResponseEntity.ok(
                toCompleteResponse(session)
        );
    }

    // --------------------------------------------------
    // END INTERVIEW EARLY
    // --------------------------------------------------

    @PostMapping("/{sessionId}/end-early")
    public ResponseEntity<CompleteInterviewResponse> endInterviewEarly(
            @PathVariable String sessionId,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        InterviewSessionData session =
                interviewService.endSessionEarly(
                        firebaseUid,
                        sessionId
                );

        return ResponseEntity.ok(
                toCompleteResponse(session)
        );
    }

    private CompleteInterviewResponse toCompleteResponse(
            InterviewSessionData session) {

        return new CompleteInterviewResponse(
                session.id(),
                session.status(),
                session.answeredQuestions(),
                session.overallScore(),
                session.durationSeconds(),
                session.completedAt()
        );
    }

    // --------------------------------------------------
    // SKIP QUESTION
    // --------------------------------------------------

    @PostMapping("/skip")
    public ResponseEntity<InterviewQuestionResponse> skipQuestion(
            @Valid @RequestBody SkipQuestionRequest request,
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        String resumeText = resumeService.getResumeExtractedText(
                firebaseUid,
                request.resumeId()
        );

        String nextQuestion =
                geminiInterviewService.generateNextQuestion(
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

    // --------------------------------------------------
    // RESPONSE DTOs
    // --------------------------------------------------

    public record DashboardResponse(
            long completedInterviews,
            BigDecimal averageScore,
            int totalQuestionsAnswered,
            List<RecentSessionResponse> recentSessions
    ) {}

    public record RecentSessionResponse(
            String sessionId,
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

    public record InterviewHistoryResponse(
            String id,
            String sessionId,
            String resumeId,
            String jobRole,
            String interviewType,
            String difficulty,
            String status,
            Integer answeredQuestions,
            BigDecimal overallScore,
            Integer durationSeconds,
            Integer durationMinutes,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            LocalDateTime createdAt
    ) {}

    // --------------------------------------------------
    // REQUEST DTOs
    // --------------------------------------------------

    public record StartInterviewRequest(

            @NotBlank(message = "Resume ID is required")
            String resumeId,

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

    public record InterviewQuestionRequest(

            @NotBlank(message = "Resume ID is required")
            String resumeId,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Interview type is required")
            String interviewType,

            @NotBlank(message = "Difficulty is required")
            String difficulty
    ) {}

    public record InterviewEvaluationRequest(

            @NotBlank(message = "Session ID is required")
            String sessionId,

            @NotBlank(message = "Question is required")
            String question,

            @NotBlank(message = "Candidate answer is required")
            String candidateAnswer,

            @NotBlank(message = "Job role is required")
            String jobRole,

            @NotBlank(message = "Difficulty is required")
            String difficulty
    ) {}

    public record SkipQuestionRequest(

            @NotBlank(message = "Resume ID is required")
            String resumeId,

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

    // --------------------------------------------------
    // RESPONSE DTOs
    // --------------------------------------------------

    public record StartInterviewResponse(
            String sessionId,
            String status,
            LocalDateTime startedAt
    ) {}

    public record InterviewQuestionResponse(
            String question
    ) {}

    public record InterviewEvaluationResponse(
            JsonNode evaluation
    ) {}

    public record CompleteInterviewResponse(
            String sessionId,
            String status,
            Integer answeredQuestions,
            BigDecimal overallScore,
            Integer durationSeconds,
            LocalDateTime completedAt
    ) {}
}