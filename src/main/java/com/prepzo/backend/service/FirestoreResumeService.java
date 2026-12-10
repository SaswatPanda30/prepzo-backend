
package com.prepzo.backend.service;

import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.QueryDocumentSnapshot;
import com.google.cloud.firestore.QuerySnapshot;
import com.google.cloud.firestore.SetOptions;
import com.google.firebase.cloud.StorageClient;
import com.google.cloud.storage.Blob;

import com.prepzo.backend.dto.FirestoreATSAnalysisResponse;
import com.prepzo.backend.dto.FirestoreResumeResponse;
import com.prepzo.backend.exception.InvalidFileException;
import com.prepzo.backend.exception.MaxResumeLimitException;
import com.prepzo.backend.exception.ResourceNotFoundException;
import com.prepzo.backend.exception.ResumeUploadException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.core.JacksonException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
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
public class FirestoreResumeService {

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024;
    private static final int MAX_RESUMES_PER_USER = 5;

    private final com.google.cloud.firestore.Firestore firestore;
    private final StorageClient storageClient;
    private final ResumeAnalysisService resumeAnalysisService;
    private final ObjectMapper objectMapper;

    @Value("${firebase.storage-bucket}")
    private String firebaseStorageBucket;

    public FirestoreResumeService(
            com.google.cloud.firestore.Firestore firestore,
            StorageClient storageClient,
            ResumeAnalysisService resumeAnalysisService,
            ObjectMapper objectMapper) {

        this.firestore = firestore;
        this.storageClient = storageClient;
        this.resumeAnalysisService = resumeAnalysisService;
        this.objectMapper = objectMapper;
    }

    // --------------------------------------------------
    // FIRESTORE REFERENCES
    // --------------------------------------------------

    private CollectionReference resumeCollection(String firebaseUid) {

        return firestore.collection("users")
                .document(firebaseUid)
                .collection("resumes");
    }

    private DocumentReference resumeDocument(
            String firebaseUid,
            String resumeId) {

        return resumeCollection(firebaseUid).document(resumeId);
    }

    private String storagePath(String firebaseUid, String resumeId) {

        return "resumes/" + firebaseUid + "/" + resumeId + ".pdf";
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
    // UPLOAD RESUME
    // --------------------------------------------------

    public FirestoreResumeResponse uploadResume(
            String firebaseUid,
            MultipartFile file,
            String title) throws IOException {

        if (file == null || file.isEmpty()) {
            throw new InvalidFileException(
                    "Please select a PDF file."
            );
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new InvalidFileException(
                    "Resume must not exceed 5 MB."
            );
        }

        String originalFilename = file.getOriginalFilename();

        if (originalFilename == null ||
                !originalFilename.toLowerCase().endsWith(".pdf")) {

            throw new InvalidFileException(
                    "Only PDF files are allowed."
            );
        }

        byte[] fileBytes = file.getBytes();
        String extractedText;

        try (PDDocument document = Loader.loadPDF(fileBytes)) {

            if (document.isEncrypted()) {
                throw new InvalidFileException(
                        "Password-protected PDFs are not supported."
                );
            }

            extractedText =
                    new PDFTextStripper().getText(document);

        } catch (InvalidFileException exception) {
            throw exception;

        } catch (IOException exception) {
            throw new InvalidFileException(
                    "Invalid or unreadable PDF file."
            );
        }

        QuerySnapshot querySnapshot;
        List<QueryDocumentSnapshot> existingResumes;

        try {
            querySnapshot = await(resumeCollection(firebaseUid).get());
            existingResumes = querySnapshot.getDocuments();
        } catch (Exception exception) {
            throw new ResumeUploadException("FIRESTORE_READ", exception);
        }

        if (existingResumes.size() >= MAX_RESUMES_PER_USER) {
            throw new MaxResumeLimitException(
                    "You can upload a maximum of 5 resumes."
            );
        }

        String resumeId = UUID.randomUUID().toString();

        String safeTitle =
                (title == null || title.isBlank())
                        ? originalFilename.replaceFirst("(?i)\\.pdf$", "")
                        : title.trim();

        String path = storagePath(firebaseUid, resumeId);

        boolean firstResume = existingResumes.isEmpty();

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("id", resumeId);
        data.put("firebaseUid", firebaseUid);
        data.put("title", safeTitle);
        data.put("originalFilename", originalFilename);
        data.put("storagePath", path);
        data.put("fileSize", file.getSize());
        data.put("contentType", "application/pdf");
        data.put("extractedText", extractedText);
        data.put("isDefault", firstResume);
        data.put("atsScore", null);
        data.put("atsAnalysisJson", null);
        data.put("atsAnalyzedAt", null);
        data.put("createdAt", Timestamp.now());
        data.put("updatedAt", Timestamp.now());

        boolean uploaded = false;
        String stage = "STORAGE_UPLOAD";

        try {
            storageClient.bucket(firebaseStorageBucket).create(
                    path,
                    fileBytes,
                    "application/pdf"
            );
            uploaded = true;

            stage = "FIRESTORE_WRITE";
            await(resumeDocument(firebaseUid, resumeId).set(data));

            stage = "RESPONSE_MAPPING";
            return toResponse(data);

        } catch (Exception exception) {
            if (uploaded) {
                try {
                    Blob blob = storageClient.bucket(firebaseStorageBucket).get(path);
                    if (blob != null) {
                        blob.delete();
                    }
                } catch (Exception cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
            }

            throw new ResumeUploadException(stage, exception);
        }
    }

    // --------------------------------------------------
    // GET ALL RESUMES
    // --------------------------------------------------

    public List<FirestoreResumeResponse> getUserResumes(
            String firebaseUid) {

        QuerySnapshot querySnapshot =
                await(resumeCollection(firebaseUid).get());

        List<FirestoreResumeResponse> responses =
                new ArrayList<>();

        for (QueryDocumentSnapshot document :
                querySnapshot.getDocuments()) {

            responses.add(toResponse(document.getData()));
        }

        responses.sort(
                Comparator.comparing(
                        FirestoreResumeResponse::createdAt,
                        Comparator.nullsLast(
                                Comparator.reverseOrder()
                        )
                )
        );

        return responses;
    }

    // --------------------------------------------------
    // GET ONE RESUME
    // --------------------------------------------------

    public FirestoreResumeResponse getResumeById(
            String firebaseUid,
            String resumeId) {

        DocumentSnapshot snapshot =
                getResumeDocument(firebaseUid, resumeId);

        return toResponse(snapshot.getData());
    }

    // --------------------------------------------------
    // GET EXTRACTED TEXT
    // --------------------------------------------------

    public String getResumeExtractedText(
            String firebaseUid,
            String resumeId) {

        DocumentSnapshot snapshot =
                getResumeDocument(firebaseUid, resumeId);

        String extractedText =
                snapshot.getString("extractedText");

        if (extractedText == null || extractedText.isBlank()) {
            throw new ResourceNotFoundException(
                    "No readable text found in the selected resume."
            );
        }

        return extractedText;
    }

    // --------------------------------------------------
    // PREVIEW / DOWNLOAD PDF
    // --------------------------------------------------

    public byte[] getResumePdf(
            String firebaseUid,
            String resumeId) {

        DocumentSnapshot snapshot =
                getResumeDocument(firebaseUid, resumeId);

        String path = snapshot.getString("storagePath");

        if (path == null || path.isBlank()) {
            throw new ResourceNotFoundException(
                    "Resume file is unavailable."
            );
        }

        Blob blob = storageClient.bucket(firebaseStorageBucket).get(path);

        if (blob == null || !blob.exists()) {
            throw new ResourceNotFoundException(
                    "Resume file is unavailable."
            );
        }

        return blob.getContent();
    }

    // --------------------------------------------------
    // DELETE RESUME
    // --------------------------------------------------

    public void deleteResume(
            String firebaseUid,
            String resumeId) {

        DocumentSnapshot snapshot =
                getResumeDocument(firebaseUid, resumeId);

        String path = snapshot.getString("storagePath");

        boolean wasDefault =
                Boolean.TRUE.equals(snapshot.getBoolean("isDefault"));

        if (path != null && !path.isBlank()) {

            Blob blob = storageClient.bucket(firebaseStorageBucket).get(path);

            if (blob != null) {
                blob.delete();
            }
        }

        await(resumeDocument(firebaseUid, resumeId).delete());

        if (wasDefault) {

            QuerySnapshot remainingSnapshot =
                    await(resumeCollection(firebaseUid).get());

            List<QueryDocumentSnapshot> remaining =
                    remainingSnapshot.getDocuments();

            if (!remaining.isEmpty()) {

                QueryDocumentSnapshot nextDefault =
                        remaining.stream()
                                .max(
                                        Comparator.comparing(
                                                document -> {
                                                    Timestamp timestamp =
                                                            document.getTimestamp(
                                                                    "createdAt"
                                                            );

                                                    return timestamp == null
                                                            ? Instant.EPOCH
                                                            : timestamp.toDate()
                                                            .toInstant();
                                                }
                                        )
                                )
                                .orElseThrow();

                Map<String, Object> update = new HashMap<>();

                update.put("isDefault", true);
                update.put("updatedAt", Timestamp.now());

                await(
                        resumeDocument(
                                firebaseUid,
                                nextDefault.getId()
                        ).set(update, SetOptions.merge())
                );
            }
        }
    }

    // --------------------------------------------------
    // SET DEFAULT RESUME
    // --------------------------------------------------

    public FirestoreResumeResponse setDefaultResume(
            String firebaseUid,
            String resumeId) {

        getResumeDocument(firebaseUid, resumeId);

        QuerySnapshot querySnapshot =
                await(resumeCollection(firebaseUid).get());

        for (QueryDocumentSnapshot document :
                querySnapshot.getDocuments()) {

            Map<String, Object> update = new HashMap<>();

            update.put(
                    "isDefault",
                    document.getId().equals(resumeId)
            );

            update.put("updatedAt", Timestamp.now());

            await(
                    resumeDocument(
                            firebaseUid,
                            document.getId()
                    ).set(update, SetOptions.merge())
            );
        }

        return getResumeById(firebaseUid, resumeId);
    }

    // --------------------------------------------------
    // ATS ANALYSIS
    // --------------------------------------------------

    public FirestoreATSAnalysisResponse analyzeResume(
            String firebaseUid,
            String resumeId,
            boolean forceReanalysis) {

        DocumentSnapshot snapshot =
                getResumeDocument(firebaseUid, resumeId);

        String existingJson =
                snapshot.getString("atsAnalysisJson");

        Number existingScore =
                (Number) snapshot.get("atsScore");

        if (!forceReanalysis
                && existingScore != null
                && existingJson != null
                && !existingJson.isBlank()) {

            Map<String, Object> update = new HashMap<>();

            update.put("atsAnalyzedAt", Timestamp.now());
            update.put("updatedAt", Timestamp.now());

            await(
                    resumeDocument(firebaseUid, resumeId)
                            .set(update, SetOptions.merge())
            );

            return convertToATSResponse(
                    getResumeDocument(firebaseUid, resumeId)
            );
        }

        String extractedText =
                snapshot.getString("extractedText");

        if (extractedText == null || extractedText.isBlank()) {
            throw new ResourceNotFoundException(
                    "No readable text found in the selected resume."
            );
        }

        String analysisJson =
                resumeAnalysisService.analyzeResume(extractedText);

        try {

            JsonNode root =
                    objectMapper.readTree(analysisJson);

            JsonNode categories =
                    root.get("categoryScores");

            if (categories == null
                    || !categories.isArray()
                    || categories.size() != 8) {

                throw new IllegalStateException(
                        "Invalid ATS category breakdown."
                );
            }

            String[] expectedCategories = {
                    "Contact Information",
                    "Professional Summary",
                    "Skills",
                    "Experience",
                    "Education",
                    "Projects and Achievements",
                    "Keywords",
                    "ATS Readability"
            };

            int[] expectedMaximums = {
                    10, 10, 20, 15, 10, 15, 10, 10
            };

            int categoryTotal = 0;
            int maximumTotal = 0;

            for (int i = 0; i < categories.size(); i++) {

                JsonNode category = categories.get(i);

                JsonNode categoryName =
                        category.get("category");

                JsonNode categoryScore =
                        category.get("score");

                JsonNode maxScore =
                        category.get("maxScore");

                if (categoryName == null
                        || !categoryName.isString()
                        || !expectedCategories[i].equals(
                        categoryName.asString())
                        || categoryScore == null
                        || !categoryScore.isIntegralNumber()
                        || maxScore == null
                        || !maxScore.isIntegralNumber()) {

                    throw new IllegalStateException(
                            "Invalid ATS category information."
                    );
                }

                int value = categoryScore.asInt();
                int maximum = maxScore.asInt();

                if (maximum != expectedMaximums[i]
                        || value < 0
                        || value > maximum) {

                    throw new IllegalStateException(
                            "ATS category score is out of range."
                    );
                }

                categoryTotal += value;
                maximumTotal += maximum;
            }

            if (maximumTotal != 100) {
                throw new IllegalStateException(
                        "Invalid ATS category maximum scores."
                );
            }

            int score = categoryTotal;

            String scoreLabel;

            if (score >= 80) {
                scoreLabel = "Excellent";
            } else if (score >= 65) {
                scoreLabel = "Good";
            } else if (score >= 45) {
                scoreLabel = "Average";
            } else {
                scoreLabel = "Needs Improvement";
            }

            if (!(root instanceof ObjectNode analysisObject)) {
                throw new IllegalStateException(
                        "Invalid ATS analysis JSON structure."
                );
            }

            analysisObject.put("overallScore", score);
            analysisObject.put("scoreLabel", scoreLabel);

            analysisJson =
                    objectMapper.writeValueAsString(analysisObject);

            Map<String, Object> update = new HashMap<>();

            update.put("atsScore", score);
            update.put("atsAnalysisJson", analysisJson);
            update.put("atsAnalyzedAt", Timestamp.now());
            update.put("updatedAt", Timestamp.now());

            await(
                    resumeDocument(firebaseUid, resumeId)
                            .set(update, SetOptions.merge())
            );

            return convertToATSResponse(
                    getResumeDocument(firebaseUid, resumeId)
            );

        } catch (JacksonException exception) {

            throw new IllegalStateException(
                    "Gemini returned invalid ATS analysis JSON.",
                    exception
            );
        }
    }

    // --------------------------------------------------
    // CONVERT ATS RESPONSE
    // --------------------------------------------------

    private FirestoreATSAnalysisResponse convertToATSResponse(
            DocumentSnapshot snapshot) {

        String json =
                snapshot.getString("atsAnalysisJson");

        if (json == null || json.isBlank()) {
            throw new IllegalStateException(
                    "ATS analysis is not available for this resume."
            );
        }

        try {

            JsonNode root = objectMapper.readTree(json);

            JsonNode categoryNodes =
                    root.get("categoryScores");

            if (categoryNodes == null || !categoryNodes.isArray()) {
                throw new IllegalStateException(
                        "Invalid saved ATS category information."
                );
            }

            List<FirestoreATSAnalysisResponse.CategoryScore> categories =
                    new ArrayList<>();

            for (JsonNode category : categoryNodes) {

                categories.add(
                        new FirestoreATSAnalysisResponse.CategoryScore(
                                requiredText(category, "category"),
                                requiredInteger(category, "score"),
                                requiredInteger(category, "maxScore"),
                                requiredText(category, "feedback")
                        )
                );
            }

            Number score =
                    (Number) snapshot.get("atsScore");

            return new FirestoreATSAnalysisResponse(
                    snapshot.getId(),
                    score == null ? null : score.intValue(),
                    requiredText(root, "scoreLabel"),
                    categories,
                    readStringList(root.get("strengths")),
                    readStringList(root.get("weaknesses")),
                    readStringList(root.get("missingKeywords")),
                    readStringList(root.get("recommendations")),
                    requiredText(root, "summary"),
                    toLocalDateTime(
                            snapshot.getTimestamp("atsAnalyzedAt")
                    )
            );

        } catch (JacksonException exception) {

            throw new IllegalStateException(
                    "Unable to read saved ATS analysis.",
                    exception
            );
        }
    }

    private String requiredText(
            JsonNode node,
            String fieldName) {

        JsonNode value = node.get(fieldName);

        if (value == null || !value.isString()) {
            throw new IllegalStateException(
                    "Invalid ATS response field: " + fieldName
            );
        }

        return value.asString();
    }

    private Integer requiredInteger(
            JsonNode node,
            String fieldName) {

        JsonNode value = node.get(fieldName);

        if (value == null || !value.isIntegralNumber()) {
            throw new IllegalStateException(
                    "Invalid ATS response field: " + fieldName
            );
        }

        return value.asInt();
    }

    private List<String> readStringList(JsonNode node) {

        List<String> values = new ArrayList<>();

        if (node == null || !node.isArray()) {
            return values;
        }

        for (JsonNode item : node) {

            if (item.isString()) {
                values.add(item.asString());
            }
        }

        return values;
    }

    // --------------------------------------------------
    // GET RESUME DOCUMENT
    // --------------------------------------------------

    private DocumentSnapshot getResumeDocument(
            String firebaseUid,
            String resumeId) {

        DocumentSnapshot snapshot =
                await(resumeDocument(firebaseUid, resumeId).get());

        if (!snapshot.exists()) {
            throw new ResourceNotFoundException(
                    "Resume not found."
            );
        }

        return snapshot;
    }

    // --------------------------------------------------
    // CONVERT FIRESTORE DOCUMENT TO RESPONSE
    // --------------------------------------------------

    private FirestoreResumeResponse toResponse(
            Map<String, Object> data) {

        return new FirestoreResumeResponse(
                (String) data.get("id"),
                (String) data.get("title"),
                (String) data.get("originalFilename"),

                data.get("fileSize") == null
                        ? null
                        : ((Number) data.get("fileSize")).longValue(),

                (String) data.get("contentType"),
                (Boolean) data.get("isDefault"),

                toInstant(data.get("createdAt")),
                toInstant(data.get("updatedAt")),

                data.get("atsScore") == null
                        ? null
                        : ((Number) data.get("atsScore")).intValue(),

                toInstant(data.get("atsAnalyzedAt"))
        );
    }

    private Instant toInstant(Object value) {

        if (value instanceof Timestamp timestamp) {
            return timestamp.toDate().toInstant();
        }

        if (value instanceof Instant instant) {
            return instant;
        }

        return null;
    }

    private LocalDateTime toLocalDateTime(
            Timestamp timestamp) {

        if (timestamp == null) {
            return null;
        }

        return LocalDateTime.ofInstant(
                timestamp.toDate().toInstant(),
                ZoneId.systemDefault()
        );
    }
}