
package com.prepzo.backend.service;

import com.prepzo.backend.controller.dto.UserProfileRequest;
import com.prepzo.backend.entity.User;
import com.prepzo.backend.repository.UserRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;

@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    // Sync Firebase user details with MySQL
    @Transactional
    public User syncUser(
            String firebaseUid,
            String name,
            String email,
            String photoUrl,
            String authProvider) {

        User user = userRepository.findByFirebaseUid(firebaseUid)
                .orElseGet(User::new);

        user.setFirebaseUid(firebaseUid);
        user.setName(name);
        user.setEmail(email);
        user.setPhotoUrl(photoUrl);
        user.setAuthProvider(authProvider);

        return userRepository.save(user);
    }

    // Get the currently logged-in user
    public User getUserByFirebaseUid(String firebaseUid) {
        return userRepository.findByFirebaseUid(firebaseUid)
                .orElseThrow(() -> new RuntimeException("User not found"));
    }

    // Update the currently logged-in user's profile
    @Transactional
    public User updateUserProfile(
            String firebaseUid,
            UserProfileRequest request) {

        User user = getUserByFirebaseUid(firebaseUid);

        user.setPhoneNumber(request.getPhoneNumber());
        user.setLocation(request.getLocation());

        user.setCollege(request.getCollege());
        user.setDegree(request.getDegree());
        user.setBranch(request.getBranch());
        user.setGraduationYear(request.getGraduationYear());

        user.setExperienceLevel(request.getExperienceLevel());
        user.setTargetRole(request.getTargetRole());
        user.setPreferredDomain(request.getPreferredDomain());

        user.setTechnicalSkills(
                request.getTechnicalSkills() == null
                        ? new LinkedHashSet<>()
                        : new LinkedHashSet<>(request.getTechnicalSkills())
        );

        return userRepository.save(user);
    }
}
