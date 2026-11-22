
package com.prepzo.backend.controller;

import com.prepzo.backend.dto.ResumeResponse;
import com.prepzo.backend.dto.ATSAnalysisResponse;
import com.prepzo.backend.entity.Resume;
import com.prepzo.backend.service.ResumeService;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

    // Upload a resume PDF
    @PostMapping(
            value = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<ResumeResponse> uploadResume(
            Authentication authentication,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title
    ) throws IOException {

        String firebaseUid = authentication.getName();

        Resume savedResume = resumeService.uploadResume(
                firebaseUid,
                file,
                title
        );

        return ResponseEntity.ok(
                resumeService.convertToResponse(savedResume)
        );
    }

    // Get all resumes belonging to the logged-in user
    @GetMapping
    public ResponseEntity<List<ResumeResponse>> getUserResumes(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        List<ResumeResponse> resumes = resumeService
                .getUserResumes(firebaseUid)
                .stream()
                .map(resumeService::convertToResponse)
                .toList();

        return ResponseEntity.ok(resumes);
    }

    // Get a specific resume belonging to the logged-in user
    @GetMapping("/{id}")
    public ResponseEntity<ResumeResponse> getResumeById(
            Authentication authentication,
            @PathVariable Long id) {

        String firebaseUid = authentication.getName();

        Resume resume = resumeService.getResumeById(
                firebaseUid,
                id
        );

        return ResponseEntity.ok(
                resumeService.convertToResponse(resume)
        );
    }

    // Delete a resume belonging to the logged-in user
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteResume(
            Authentication authentication,
            @PathVariable Long id) throws IOException {

        String firebaseUid = authentication.getName();

        resumeService.deleteResume(firebaseUid, id);

        return ResponseEntity.noContent().build();
    }

    // Set a resume as the default resume
    @PutMapping("/{id}/default")
    public ResponseEntity<ResumeResponse> setDefaultResume(
            Authentication authentication,
            @PathVariable Long id) {

        String firebaseUid = authentication.getName();

        Resume updatedResume = resumeService.setDefaultResume(
                firebaseUid,
                id
        );

        return ResponseEntity.ok(
                resumeService.convertToResponse(updatedResume)
        );
    }

    // Preview resume PDF in the browser
    @GetMapping("/{id}/preview")
    public ResponseEntity<Resource> previewResume(
            Authentication authentication,
            @PathVariable Long id) {

        String firebaseUid = authentication.getName();

        Path filePath = resumeService.getResumeFilePath(
                firebaseUid,
                id
        );

        Resource resource = new FileSystemResource(filePath);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(resource);
    }

    // Download resume PDF
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> downloadResume(
            Authentication authentication,
            @PathVariable Long id) {

        String firebaseUid = authentication.getName();

        Path filePath = resumeService.getResumeFilePath(
                firebaseUid,
                id
        );

        Resource resource = new FileSystemResource(filePath);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" +
                                filePath.getFileName() + "\""
                )
                .body(resource);
    }

    // Generate or retrieve ATS analysis for a resume
    @PostMapping("/{id}/analyze")
    public ResponseEntity<ATSAnalysisResponse> analyzeResume(
            Authentication authentication,
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean forceReanalysis) {

        String firebaseUid = authentication.getName();

        Resume analyzedResume = resumeService.analyzeResume(
                firebaseUid,
                id,
                forceReanalysis
        );

        ATSAnalysisResponse response =
                resumeService.convertToATSResponse(analyzedResume);

        return ResponseEntity.ok(response);
    }
}
