
package com.prepzo.backend.service;

import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.QueryDocumentSnapshot;
import com.google.cloud.firestore.QuerySnapshot;
import com.google.cloud.firestore.SetOptions;

import com.prepzo.backend.dto.FirestoreResumeResponse;
import com.prepzo.backend.exception.ResourceNotFoundException;

import tools.jackson.databind.JsonNode;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@Service
public class FirestoreInterviewService {

    private final com.google.cloud.firestore.Firestore firestore;
    private final FirestoreResumeService resumeService;

    public FirestoreInterviewService(
            com.google.cloud.firestore.Firestore firestore,
            FirestoreResumeService resumeService) {

        this.firestore = firestore;
        this.resumeService = resumeService;
    }

    // --------------------------------------------------
    // FIRESTORE REFERENCES
    // --------------------------------------------------

    private CollectionReference interviewCollection(String firebaseUid) {

        return firestore.collection("users")
                .document(firebaseUid)
                .collection("interviews");
    }

    private DocumentReference interviewDocument(
            String firebaseUid,
            String sessionId) {

        return interviewCollection(firebaseUid).document(sessionId);
    }

    private CollectionReference answerCollection(
            String firebaseUid,
            String sessionId) {

        return interviewDocument(firebaseUid, sessionId)
                .collection("answers");
    }

    // --------------------------------------------------
    // FIRESTORE FUTURE HANDLER
    // --------------------------------------------------

    private <T> T await(ApiFuture<T> future) {

        try {
            return future.get();

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new RuntimeException(
                    "Firestore operation was interrupted.",
                    exception
            );

        } catch (ExecutionException exception) {

            throw new RuntimeException(
                    "Firestore operation failed.",
                    exception.getCause()
            );
        }
    }

    // --------------------------------------------------
    // START INTERVIEW
    // --------------------------------------------------

    public InterviewSessionData startSession(
            String firebaseUid,
            String resumeId,
            String jobRole,
            String interviewType,
            String difficulty,
            Integer durationMinutes) {

        // Verify that this resume belongs to the logged-in user.
        FirestoreResumeResponse resume =
                resumeService.getResumeById(firebaseUid, resumeId);

        String sessionId = UUID.randomUUID().toString();
        Timestamp now = Timestamp.now();

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("id", sessionId);
        data.put("firebaseUid", firebaseUid);
        data.put("resumeId", resume.id());
        data.put("resumeTitle", resume.title());
        data.put("jobRole", jobRole);
        data.put("interviewType", interviewType);
        data.put("difficulty", difficulty);
        data.put("durationMinutes", durationMinutes);
        data.put("status", "IN_PROGRESS");
        data.put("answeredQuestions", 0);
        data.put("overallScore", null);
        data.put("durationSeconds", null);
        data.put("startedAt", now);
        data.put("completedAt", null);
        data.put("createdAt", now);
        data.put("updatedAt", now);

        await(
                interviewDocument(firebaseUid, sessionId).set(data)
        );

        return toSessionData(data);
    }

    // --------------------------------------------------
    // SAVE EVALUATED ANSWER
    // --------------------------------------------------

    public void saveAnswer(
            String firebaseUid,
            String sessionId,
            String question,
            String candidateAnswer,
            JsonNode evaluation) {

        DocumentSnapshot session =
                getSessionDocument(firebaseUid, sessionId);

        if (!"IN_PROGRESS".equals(session.getString("status"))) {
            throw new IllegalStateException(
                    "This interview session is no longer active."
            );
        }

        Timestamp now = Timestamp.now();

        Map<String, Object> answer = new LinkedHashMap<>();

        answer.put("question", question);
        answer.put("candidateAnswer", candidateAnswer);

        answer.put(
                "technicalAccuracy",
                getScore(evaluation, "technicalAccuracy")
        );

        answer.put(
                "relevance",
                getScore(evaluation, "relevance")
        );

        answer.put(
                "communication",
                getScore(evaluation, "communication")
        );

        answer.put(
                "overallScore",
                getScore(evaluation, "overallScore")
        );

        answer.put(
                "strengths",
                getJsonValue(evaluation, "strengths")
        );

        answer.put(
                "improvements",
                getJsonValue(evaluation, "improvements")
        );

        answer.put(
                "feedback",
                getTextValue(evaluation, "feedback")
        );

        answer.put(
                "followUpQuestion",
                getTextValue(evaluation, "followUpQuestion")
        );

        answer.put("answeredAt", now);

        // Save each answer as a separate Firestore document.
        DocumentReference answerRef =
                answerCollection(firebaseUid, sessionId).document();

        await(answerRef.set(answer));

        // Update the answered-question count.
        QuerySnapshot answers =
                await(answerCollection(firebaseUid, sessionId).get());

        Map<String, Object> update = new HashMap<>();

        update.put("answeredQuestions", answers.size());
        update.put("updatedAt", Timestamp.now());

        await(
                interviewDocument(firebaseUid, sessionId)
                        .set(update, SetOptions.merge())
        );
    }

    // --------------------------------------------------
    // COMPLETE INTERVIEW
    // --------------------------------------------------

    public InterviewSessionData completeSession(
            String firebaseUid,
            String sessionId) {

        return endSession(firebaseUid, sessionId, "COMPLETED");
    }

    // --------------------------------------------------
    // END INTERVIEW EARLY
    // --------------------------------------------------

    public InterviewSessionData endSessionEarly(
            String firebaseUid,
            String sessionId) {

        return endSession(firebaseUid, sessionId, "EARLY_ENDED");
    }

    // --------------------------------------------------
    // COMMON SESSION ENDING LOGIC
    // --------------------------------------------------

    private InterviewSessionData endSession(
            String firebaseUid,
            String sessionId,
            String finalStatus) {

        DocumentSnapshot session =
                getSessionDocument(firebaseUid, sessionId);

        if (!"IN_PROGRESS".equals(session.getString("status"))) {
            throw new IllegalStateException(
                    "This interview session has already ended."
            );
        }

        QuerySnapshot answerSnapshot =
                await(answerCollection(firebaseUid, sessionId).get());

        List<QueryDocumentSnapshot> answers =
                answerSnapshot.getDocuments();

        BigDecimal totalScore = BigDecimal.ZERO;
        long scoredAnswers = 0;

        for (QueryDocumentSnapshot answer : answers) {

            BigDecimal score = toBigDecimal(answer.get("overallScore"));

            if (score != null) {
                totalScore = totalScore.add(score);
                scoredAnswers++;
            }
        }

        BigDecimal overallScore = null;

        if (scoredAnswers > 0) {
            overallScore = totalScore.divide(
                    BigDecimal.valueOf(scoredAnswers),
                    1,
                    RoundingMode.HALF_UP
            );
        }

        Timestamp startedAt = session.getTimestamp("startedAt");
        Timestamp completedAt = Timestamp.now();

        int durationSeconds = 0;

        if (startedAt != null) {

            long seconds = Duration.between(
                    startedAt.toDate().toInstant(),
                    completedAt.toDate().toInstant()
            ).getSeconds();

            durationSeconds = (int) Math.max(
                    0,
                    Math.min(seconds, Integer.MAX_VALUE)
            );
        }

        Map<String, Object> update = new HashMap<>();

        update.put("status", finalStatus);
        update.put("answeredQuestions", answers.size());
        update.put("overallScore", overallScore);
        update.put("durationSeconds", durationSeconds);
        update.put("completedAt", completedAt);
        update.put("updatedAt", completedAt);

        await(
                interviewDocument(firebaseUid, sessionId)
                        .set(update, SetOptions.merge())
        );

        return toSessionData(
                getSessionDocument(firebaseUid, sessionId).getData()
        );
    }

    // --------------------------------------------------
    // GET ALL USER INTERVIEWS
    // --------------------------------------------------

    public List<InterviewSessionData> getUserSessions(
            String firebaseUid) {

        QuerySnapshot snapshot =
                await(interviewCollection(firebaseUid).get());

        List<InterviewSessionData> sessions = new ArrayList<>();

        for (QueryDocumentSnapshot document : snapshot.getDocuments()) {
            sessions.add(toSessionData(document.getData()));
        }

        sessions.sort(
                Comparator.comparing(
                        InterviewSessionData::createdAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
        );

        return sessions;
    }

    // --------------------------------------------------
    // GET ONE SESSION
    // --------------------------------------------------

    private DocumentSnapshot getSessionDocument(
            String firebaseUid,
            String sessionId) {

        DocumentSnapshot snapshot = await(
                interviewDocument(firebaseUid, sessionId).get()
        );

        if (!snapshot.exists()) {
            throw new ResourceNotFoundException(
                    "Interview session not found."
            );
        }

        return snapshot;
    }

    // --------------------------------------------------
    // CONVERT FIRESTORE DOCUMENT TO SESSION RESPONSE
    // --------------------------------------------------

    private InterviewSessionData toSessionData(
            Map<String, Object> data) {

        return new InterviewSessionData(
                (String) data.get("id"),
                (String) data.get("resumeId"),
                (String) data.get("jobRole"),
                (String) data.get("interviewType"),
                (String) data.get("difficulty"),
                (String) data.get("status"),
                toInteger(data.get("answeredQuestions")),
                toBigDecimal(data.get("overallScore")),
                toInteger(data.get("durationSeconds")),
                toInteger(data.get("durationMinutes")),
                toLocalDateTime(data.get("startedAt")),
                toLocalDateTime(data.get("completedAt")),
                toLocalDateTime(data.get("createdAt"))
        );
    }

    // --------------------------------------------------
    // JSON HELPERS
    // --------------------------------------------------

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

    // --------------------------------------------------
    // TYPE CONVERSION HELPERS
    // --------------------------------------------------

    private Integer toInteger(Object value) {

        return value instanceof Number number
                ? number.intValue()
                : null;
    }

    private BigDecimal toBigDecimal(Object value) {

        if (value == null) {
            return null;
        }

        if (value instanceof BigDecimal decimal) {
            return decimal;
        }

        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }

        if (value instanceof String stringValue) {
            String normalized = stringValue.trim();

            if (normalized.isEmpty()) {
                return null;
            }

            try {
                return new BigDecimal(normalized);
            } catch (NumberFormatException exception) {
                return null;
            }
        }

        return null;
    }

    private LocalDateTime toLocalDateTime(Object value) {

        if (value instanceof Timestamp timestamp) {
            return LocalDateTime.ofInstant(
                    timestamp.toDate().toInstant(),
                    ZoneId.systemDefault()
            );
        }

        if (value instanceof Instant instant) {
            return LocalDateTime.ofInstant(
                    instant,
                    ZoneId.systemDefault()
            );
        }

        return null;
    }

    // --------------------------------------------------
    // RESPONSE DTO
    // --------------------------------------------------

    public record InterviewSessionData(
            String id,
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
}
