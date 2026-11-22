
package com.prepzo.backend.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import com.prepzo.backend.dto.ResumeResponse;
import com.prepzo.backend.dto.ATSAnalysisResponse;
import com.prepzo.backend.entity.Resume;
import com.prepzo.backend.entity.User;
import com.prepzo.backend.exception.InvalidFileException;
import com.prepzo.backend.exception.MaxResumeLimitException;
import com.prepzo.backend.exception.ResourceNotFoundException;
import com.prepzo.backend.repository.ResumeRepository;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ResumeService {

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024;
    private static final int MAX_RESUMES_PER_USER = 5;

    private final ResumeRepository resumeRepository;
    private final UserService userService;
    private final ResumeStorageService storageService;
    private final ResumeAnalysisService resumeAnalysisService;
    private final ObjectMapper objectMapper;

    public ResumeService(
            ResumeRepository resumeRepository,
            UserService userService,
            ResumeStorageService storageService,
            ResumeAnalysisService resumeAnalysisService,
            ObjectMapper objectMapper) {

        this.resumeRepository = resumeRepository;
        this.userService = userService;
        this.storageService = storageService;
        this.resumeAnalysisService = resumeAnalysisService;
        this.objectMapper = objectMapper;
    }

    // Upload a resume PDF
    @Transactional
    public Resume uploadResume(
            String firebaseUid,
            MultipartFile file,
            String title) throws IOException {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        if (file == null || file.isEmpty()) {
            throw new InvalidFileException(
                    "Please select a PDF file.");
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new InvalidFileException(
                    "Resume must not exceed 5 MB.");
        }

        String originalFilename = file.getOriginalFilename();

        if (originalFilename == null ||
                !originalFilename.toLowerCase().endsWith(".pdf")) {

            throw new InvalidFileException(
                    "Only PDF files are allowed.");
        }

        byte[] fileBytes = file.getBytes();
        String extractedText;

        try (PDDocument document = Loader.loadPDF(fileBytes)) {

            if (document.isEncrypted()) {
                throw new InvalidFileException(
                        "Password-protected PDFs are not supported.");
            }

            extractedText = new PDFTextStripper().getText(document);

        } catch (IOException exception) {

            throw new InvalidFileException(
                    "Invalid or unreadable PDF file.");
        }

        if (resumeRepository.countByUser(user) >= MAX_RESUMES_PER_USER) {
            throw new MaxResumeLimitException(
                    "You can upload a maximum of 5 resumes.");
        }

        String safeTitle = (title == null || title.isBlank())
                ? originalFilename.replaceFirst("(?i)\\.pdf$", "")
                : title.trim();

        String storedFilename = UUID.randomUUID() + ".pdf";

        Path userDirectory =
                storageService.getUserStorageDirectory(user.getId());

        Path destination =
                userDirectory.resolve(storedFilename).normalize();

        if (!destination.startsWith(userDirectory)) {
            throw new InvalidFileException("Invalid file path.");
        }

        Files.write(destination, fileBytes);

        try {
            Resume resume = new Resume();

            resume.setUser(user);
            resume.setTitle(safeTitle);
            resume.setOriginalFilename(originalFilename);
            resume.setFilePath(destination.toString());
            resume.setFileSize(file.getSize());
            resume.setContentType("application/pdf");
            resume.setExtractedText(extractedText);

            boolean firstResume = resumeRepository.countByUser(user) == 0;
            resume.setIsDefault(firstResume);

            return resumeRepository.save(resume);

        } catch (RuntimeException exception) {

            Files.deleteIfExists(destination);
            throw exception;
        }
    }

    // Get all resumes belonging to a user
    public List<Resume> getUserResumes(String firebaseUid) {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        return resumeRepository.findAllByUserOrderByCreatedAtDesc(user);
    }

    // Get a specific resume belonging to a user
    public Resume getResumeById(String firebaseUid, Long resumeId) {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        return resumeRepository.findByIdAndUser(resumeId, user)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Resume not found."));
    }

    // Retrieve extracted resume text securely
    public String getResumeExtractedText(String firebaseUid, Long resumeId) {

        Resume resume = getResumeById(firebaseUid, resumeId);

        String extractedText = resume.getExtractedText();

        if (extractedText == null || extractedText.isBlank()) {
            throw new ResourceNotFoundException(
                    "No readable text found in the selected resume."
            );
        }

        return extractedText;
    }

    // Generate and persist ATS analysis
    @Transactional
    public Resume analyzeResume(
            String firebaseUid,
            Long resumeId,
            boolean forceReanalysis) {

        Resume resume = getResumeById(firebaseUid, resumeId);

        // Return existing analysis unless reanalysis is requested
        if (!forceReanalysis
                && resume.getAtsScore() != null
                && resume.getAtsAnalysisJson() != null
                && !resume.getAtsAnalysisJson().isBlank()) {

            // Mark this saved analysis as the most recently requested one.
            // This keeps the dashboard's "latest ATS score" aligned with
            // the resume the user just selected, without calling Gemini again.
            resume.setAtsAnalyzedAt(LocalDateTime.now());
            return resumeRepository.save(resume);
        }

        String extractedText = resume.getExtractedText();

        if (extractedText == null || extractedText.isBlank()) {
            throw new ResourceNotFoundException(
                    "No readable text found in the selected resume."
            );
        }

        // Generate analysis using Gemini
        String analysisJson =
                resumeAnalysisService.analyzeResume(extractedText);

        try {
            JsonNode root = objectMapper.readTree(analysisJson);

            // Validate category scores
            JsonNode categories = root.get("categoryScores");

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

                JsonNode categoryName = category.get("category");
                JsonNode categoryScore = category.get("score");
                JsonNode maxScore = category.get("maxScore");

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

            // Validate the total maximum score
            if (maximumTotal != 100) {
                throw new IllegalStateException(
                        "Invalid ATS category maximum scores."
                );
            }

            // Calculate overall score from category scores
            int score = categoryTotal;

            // Calculate score label automatically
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

            // Update Gemini JSON with the verified score
            if (!(root instanceof ObjectNode analysisObject)) {
                throw new IllegalStateException(
                        "Invalid ATS analysis JSON structure."
                );
            }

            analysisObject.put("overallScore", score);
            analysisObject.put("scoreLabel", scoreLabel);

            // Save corrected JSON
            analysisJson = objectMapper.writeValueAsString(analysisObject);

            // Save analysis against this individual resume
            resume.setAtsScore(score);
            resume.setAtsAnalysisJson(analysisJson);
            resume.setAtsAnalyzedAt(LocalDateTime.now());

            return resumeRepository.save(resume);

        } catch (JacksonException exception) {

            throw new IllegalStateException(
                    "Gemini returned invalid ATS analysis JSON.",
                    exception
            );
        }
    }

    // Convert saved ATS JSON into a safe response DTO
    public ATSAnalysisResponse convertToATSResponse(Resume resume) {

        if (resume.getAtsAnalysisJson() == null
                || resume.getAtsAnalysisJson().isBlank()) {

            throw new IllegalStateException(
                    "ATS analysis is not available for this resume."
            );
        }

        try {
            JsonNode root = objectMapper.readTree(
                    resume.getAtsAnalysisJson()
            );

            JsonNode categoryNodes = root.get("categoryScores");

            if (categoryNodes == null || !categoryNodes.isArray()) {
                throw new IllegalStateException(
                        "Invalid saved ATS category information."
                );
            }

            List<ATSAnalysisResponse.CategoryScore> categories =
                    new ArrayList<>();

            for (JsonNode category : categoryNodes) {

                categories.add(
                        new ATSAnalysisResponse.CategoryScore(
                                requiredText(category, "category"),
                                requiredInteger(category, "score"),
                                requiredInteger(category, "maxScore"),
                                requiredText(category, "feedback")
                        )
                );
            }

            return new ATSAnalysisResponse(
                    resume.getId(),
                    resume.getAtsScore(),
                    requiredText(root, "scoreLabel"),
                    categories,
                    readStringList(root.get("strengths")),
                    readStringList(root.get("weaknesses")),
                    readStringList(root.get("missingKeywords")),
                    readStringList(root.get("recommendations")),
                    requiredText(root, "summary"),
                    resume.getAtsAnalyzedAt()
            );

        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Unable to read saved ATS analysis.",
                    exception
            );
        }
    }

    // Read a required text field from JSON
    private String requiredText(JsonNode node, String fieldName) {

        JsonNode value = node.get(fieldName);

        if (value == null || !value.isString()) {
            throw new IllegalStateException(
                    "Invalid ATS response field: " + fieldName
            );
        }

        return value.asString();
    }

    // Read a required integer field from JSON
    private Integer requiredInteger(JsonNode node, String fieldName) {

        JsonNode value = node.get(fieldName);

        if (value == null || !value.isIntegralNumber()) {
            throw new IllegalStateException(
                    "Invalid ATS response field: " + fieldName
            );
        }

        return value.asInt();
    }

    // Read a JSON array of strings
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

    // Delete a resume
    @Transactional
    public void deleteResume(String firebaseUid, Long resumeId)
            throws IOException {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        Resume resume = resumeRepository.findByIdAndUser(resumeId, user)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Resume not found."));

        boolean wasDefault = Boolean.TRUE.equals(resume.getIsDefault());

        Path filePath = Path.of(resume.getFilePath());

        Files.deleteIfExists(filePath);

        resumeRepository.delete(resume);

        // Select another resume as default if necessary
        if (wasDefault) {

            List<Resume> remainingResumes =
                    resumeRepository.findAllByUserOrderByCreatedAtDesc(user);

            if (!remainingResumes.isEmpty()) {
                Resume newDefault = remainingResumes.get(0);
                newDefault.setIsDefault(true);
                resumeRepository.save(newDefault);
            }
        }
    }

    // Set a resume as the default resume
    @Transactional
    public Resume setDefaultResume(String firebaseUid, Long resumeId) {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        Resume selectedResume = resumeRepository
                .findByIdAndUser(resumeId, user)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Resume not found."));

        resumeRepository.findByUserAndIsDefaultTrue(user)
                .ifPresent(previousDefault -> {
                    previousDefault.setIsDefault(false);
                    resumeRepository.save(previousDefault);
                });

        selectedResume.setIsDefault(true);

        return resumeRepository.save(selectedResume);
    }

    // Retrieve the PDF file securely
    public Path getResumeFilePath(String firebaseUid, Long resumeId) {

        User user = userService.getUserByFirebaseUid(firebaseUid);

        Resume resume = resumeRepository
                .findByIdAndUser(resumeId, user)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Resume not found."));

        Path filePath = Path.of(resume.getFilePath())
                .toAbsolutePath()
                .normalize();

        if (!Files.isRegularFile(filePath) ||
                !Files.isReadable(filePath)) {

            throw new ResourceNotFoundException(
                    "Resume file is unavailable.");
        }

        return filePath;
    }

    // Convert Resume entity into a safe response DTO
    public ResumeResponse convertToResponse(Resume resume) {

        return new ResumeResponse(
                resume.getId(),
                resume.getTitle(),
                resume.getOriginalFilename(),
                resume.getFileSize(),
                resume.getContentType(),
                resume.getIsDefault(),
                resume.getCreatedAt(),
                resume.getUpdatedAt(),
                resume.getAtsScore(),
                resume.getAtsAnalyzedAt()
        );
    }
}