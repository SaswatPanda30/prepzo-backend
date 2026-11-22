
package com.prepzo.backend.dto;

import java.time.LocalDateTime;

public class ResumeResponse {

    private Long id;
    private String title;
    private String originalFilename;
    private Long fileSize;
    private String contentType;
    private Boolean isDefault;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // ATS Analysis fields
    private Integer atsScore;
    private LocalDateTime atsAnalyzedAt;

    public ResumeResponse() {
    }

    public ResumeResponse(
            Long id,
            String title,
            String originalFilename,
            Long fileSize,
            String contentType,
            Boolean isDefault,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            Integer atsScore,
            LocalDateTime atsAnalyzedAt) {

        this.id = id;
        this.title = title;
        this.originalFilename = originalFilename;
        this.fileSize = fileSize;
        this.contentType = contentType;
        this.isDefault = isDefault;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.atsScore = atsScore;
        this.atsAnalyzedAt = atsAnalyzedAt;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public String getContentType() {
        return contentType;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public Integer getAtsScore() {
        return atsScore;
    }

    public LocalDateTime getAtsAnalyzedAt() {
        return atsAnalyzedAt;
    }
}
