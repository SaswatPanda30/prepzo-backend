
package com.prepzo.backend.service;

import com.prepzo.backend.entity.InterviewAnswer;
import com.prepzo.backend.entity.InterviewSession;
import com.prepzo.backend.entity.Resume;
import com.prepzo.backend.entity.User;
import com.prepzo.backend.repository.InterviewAnswerRepository;
import com.prepzo.backend.repository.InterviewSessionRepository;

import tools.jackson.databind.JsonNode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class InterviewSessionService {

    private final InterviewSessionRepository sessionRepository;
    private final InterviewAnswerRepository answerRepository;
    private final UserService userService;
    private final ResumeService resumeService;

    public InterviewSessionService(
            InterviewSessionRepository sessionRepository,
            InterviewAnswerRepository answerRepository,
            UserService userService,
            ResumeService resumeService
    ) {
        this.sessionRepository = sessionRepository;
        this.answerRepository = answerRepository;
        this.userService = userService;
        this.resumeService = resumeService;
    }

    // Create a new interview session
    @Transactional
    public InterviewSession startSession(
            String firebaseUid,
            Long resumeId,
            String jobRole,
            String interviewType,
            String difficulty,
            Integer durationMinutes
    ) {
        User user = userService.getUserByFirebaseUid(firebaseUid);

        Resume resume = resumeService.getResumeById(
                firebaseUid,
                resumeId
        );

        InterviewSession session = new InterviewSession();

        session.setUser(user);
        session.setResume(resume);
        session.setJobRole(jobRole);
        session.setInterviewType(interviewType);
        session.setDifficulty(difficulty);
        session.setDurationMinutes(durationMinutes);
        session.setStatus("IN_PROGRESS");
        session.setAnsweredQuestions(0);

        return sessionRepository.save(session);
    }

    // Save an evaluated answer immediately
    @Transactional
    public InterviewAnswer saveAnswer(
            String firebaseUid,
            Long sessionId,
            String question,
            String candidateAnswer,
            JsonNode evaluation
    ) {
        User user = userService.getUserByFirebaseUid(firebaseUid);

        InterviewSession session = sessionRepository
                .findByIdAndUser(sessionId, user)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Interview session not found."
                        )
                );

        if (!"IN_PROGRESS".equals(session.getStatus())) {
            throw new IllegalStateException(
                    "This interview session is no longer active."
            );
        }

        InterviewAnswer answer = new InterviewAnswer();

        answer.setSession(session);
        answer.setQuestion(question);
        answer.setCandidateAnswer(candidateAnswer);

        answer.setTechnicalAccuracy(
                getScore(evaluation, "technicalAccuracy")
        );
        answer.setRelevance(
                getScore(evaluation, "relevance")
        );
        answer.setCommunication(
                getScore(evaluation, "communication")
        );
        answer.setOverallScore(
                getScore(evaluation, "overallScore")
        );

        answer.setStrengths(
                getJsonValue(evaluation, "strengths")
        );
        answer.setImprovements(
                getJsonValue(evaluation, "improvements")
        );
        answer.setFeedback(
                getTextValue(evaluation, "feedback")
        );
        answer.setFollowUpQuestion(
                getTextValue(evaluation, "followUpQuestion")
        );

        InterviewAnswer savedAnswer = answerRepository.save(answer);

        long answerCount = answerRepository.countBySession(session);

        session.setAnsweredQuestions(
                (int) Math.min(answerCount, Integer.MAX_VALUE)
        );

        sessionRepository.save(session);

        return savedAnswer;
    }

    // Complete an interview normally
    @Transactional
    public InterviewSession completeSession(
            String firebaseUid,
            Long sessionId
    ) {
        return endSession(
                firebaseUid,
                sessionId,
                "COMPLETED"
        );
    }

    // End an interview before normal completion
    @Transactional
    public InterviewSession endSessionEarly(
            String firebaseUid,
            Long sessionId
    ) {
        return endSession(
                firebaseUid,
                sessionId,
                "EARLY_ENDED"
        );
    }

    // Common session-ending logic
    private InterviewSession endSession(
            String firebaseUid,
            Long sessionId,
            String finalStatus
    ) {
        User user = userService.getUserByFirebaseUid(firebaseUid);

        InterviewSession session = sessionRepository
                .findByIdAndUser(sessionId, user)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Interview session not found."
                        )
                );

        if (!"IN_PROGRESS".equals(session.getStatus())) {
            throw new IllegalStateException(
                    "This interview session has already ended."
            );
        }

        List<InterviewAnswer> answers =
                answerRepository.findAllBySessionOrderByAnsweredAtAsc(session);

        session.setAnsweredQuestions(answers.size());
        session.setStatus(finalStatus);
        session.setCompletedAt(LocalDateTime.now());

        if (session.getStartedAt() != null) {
            long seconds = Duration.between(
                    session.getStartedAt(),
                    session.getCompletedAt()
            ).getSeconds();

            session.setDurationSeconds(
                    (int) Math.max(
                            0,
                            Math.min(seconds, Integer.MAX_VALUE)
                    )
            );
        }

        calculateOverallScore(session, answers);

        return sessionRepository.save(session);
    }

    // Calculate average score from saved answers
    private void calculateOverallScore(
            InterviewSession session,
            List<InterviewAnswer> answers
    ) {
        BigDecimal totalScore = answers.stream()
                .map(InterviewAnswer::getOverallScore)
                .filter(score -> score != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long scoredAnswers = answers.stream()
                .filter(answer -> answer.getOverallScore() != null)
                .count();

        if (scoredAnswers > 0) {
            session.setOverallScore(
                    totalScore.divide(
                            BigDecimal.valueOf(scoredAnswers),
                            1,
                            RoundingMode.HALF_UP
                    )
            );
        }
    }

    // Get all interview sessions belonging to the logged-in user
    @Transactional(readOnly = true)
    public List<InterviewSession> getUserSessions(String firebaseUid) {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        return sessionRepository.findAllByUserOrderByCreatedAtDesc(user);
    }

    private BigDecimal getScore(JsonNode evaluation, String field) {
        JsonNode value = evaluation.get(field);

        return value != null && value.isNumber()
                ? value.decimalValue()
                : null;
    }

    private String getTextValue(JsonNode evaluation, String field) {
        JsonNode value = evaluation.get(field);

        return value != null && !value.isNull()
                ? value.asString()
                : null;
    }

    private String getJsonValue(JsonNode evaluation, String field) {
        JsonNode value = evaluation.get(field);

        return value != null && !value.isNull()
                ? value.toString()
                : null;
    }
}
