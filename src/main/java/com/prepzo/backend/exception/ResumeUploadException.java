package com.prepzo.backend.exception;

public class ResumeUploadException extends RuntimeException {

    private final String stage;

    public ResumeUploadException(String stage, Throwable cause) {
        super("Resume upload failed during " + stage, cause);
        this.stage = stage;
    }

    public String getStage() {
        return stage;
    }
}
