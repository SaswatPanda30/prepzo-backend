
package com.prepzo.backend.controller;

import com.prepzo.backend.dto.FirestoreResumeResponse;
import com.prepzo.backend.dto.FirestoreATSAnalysisResponse;
import com.prepzo.backend.service.FirestoreResumeService;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final FirestoreResumeService firestoreResumeService;

    public ResumeController(
            FirestoreResumeService firestoreResumeService) {
        this.firestoreResumeService = firestoreResumeService;
    }

    // Upload a resume PDF
    @PostMapping(
            value = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<FirestoreResumeResponse> uploadResume(
            Authentication authentication,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title
    ) throws IOException {

        String firebaseUid = authentication.getName();

        FirestoreResumeResponse savedResume =
                firestoreResumeService.uploadResume(
                        firebaseUid,
                        file,
                        title
                );

        return ResponseEntity.ok(savedResume);
    }

    // Get all resumes belonging to the logged-in user
    @GetMapping
    public ResponseEntity<List<FirestoreResumeResponse>> getUserResumes(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        List<FirestoreResumeResponse> resumes =
                firestoreResumeService.getUserResumes(firebaseUid);

        return ResponseEntity.ok(resumes);
    }

    // Get a specific resume
    @GetMapping("/{id}")
    public ResponseEntity<FirestoreResumeResponse> getResumeById(
            Authentication authentication,
            @PathVariable String id) {

        String firebaseUid = authentication.getName();

        FirestoreResumeResponse resume =
                firestoreResumeService.getResumeById(
                        firebaseUid,
                        id
                );

        return ResponseEntity.ok(resume);
    }

    // Delete a resume
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteResume(
            Authentication authentication,
            @PathVariable String id) {

        String firebaseUid = authentication.getName();

        firestoreResumeService.deleteResume(firebaseUid, id);

        return ResponseEntity.noContent().build();
    }

    // Set a resume as default
    @PutMapping("/{id}/default")
    public ResponseEntity<FirestoreResumeResponse> setDefaultResume(
            Authentication authentication,
            @PathVariable String id) {

        String firebaseUid = authentication.getName();

        FirestoreResumeResponse updatedResume =
                firestoreResumeService.setDefaultResume(
                        firebaseUid,
                        id
                );

        return ResponseEntity.ok(updatedResume);
    }

    // Preview resume PDF in browser
    @GetMapping("/{id}/preview")
    public ResponseEntity<Resource> previewResume(
            Authentication authentication,
            @PathVariable String id) {

        String firebaseUid = authentication.getName();

        FirestoreResumeResponse resume =
                firestoreResumeService.getResumeById(
                        firebaseUid,
                        id
                );

        byte[] pdfBytes =
                firestoreResumeService.getResumePdf(
                        firebaseUid,
                        id
                );

        ByteArrayResource resource =
                new ByteArrayResource(pdfBytes);

        ContentDisposition disposition =
                ContentDisposition.inline()
                        .filename(resume.originalFilename())
                        .build();

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition.toString()
                )
                .contentLength(pdfBytes.length)
                .body(resource);
    }

    // Download resume PDF
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> downloadResume(
            Authentication authentication,
            @PathVariable String id) {

        String firebaseUid = authentication.getName();

        FirestoreResumeResponse resume =
                firestoreResumeService.getResumeById(
                        firebaseUid,
                        id
                );

        byte[] pdfBytes =
                firestoreResumeService.getResumePdf(
                        firebaseUid,
                        id
                );

        ByteArrayResource resource =
                new ByteArrayResource(pdfBytes);

        ContentDisposition disposition =
                ContentDisposition.attachment()
                        .filename(resume.originalFilename())
                        .build();

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition.toString()
                )
                .contentLength(pdfBytes.length)
                .body(resource);
    }

    // Generate or retrieve ATS analysis
    @PostMapping("/{id}/analyze")
    public ResponseEntity<FirestoreATSAnalysisResponse> analyzeResume(
            Authentication authentication,
            @PathVariable String id,
            @RequestParam(defaultValue = "false")
            boolean forceReanalysis) {

        String firebaseUid = authentication.getName();

        FirestoreATSAnalysisResponse response =
                firestoreResumeService.analyzeResume(
                        firebaseUid,
                        id,
                        forceReanalysis
                );

        return ResponseEntity.ok(response);
    }
}
