
package com.prepzo.backend.dto;

import java.util.List;

public record UserProfileResponse(
        String firebaseUid,
        String name,
        String email,
        String photoUrl,
        String authProvider,
        String phoneNumber,
        String location,
        String college,
        String degree,
        String branch,
        Integer graduationYear,
        String experienceLevel,
        String targetRole,
        String preferredDomain,
        List<String> technicalSkills,
        String createdAt,
        String updatedAt
) {}
