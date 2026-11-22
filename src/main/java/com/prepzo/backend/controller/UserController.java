
package com.prepzo.backend.controller;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserInfo;
import com.google.firebase.auth.UserRecord;

import com.prepzo.backend.entity.User;
import com.prepzo.backend.service.UserService;
import com.prepzo.backend.controller.dto.UserProfileRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final FirebaseApp firebaseApp;

    public UserController(
            UserService userService,
            FirebaseApp firebaseApp) {

        this.userService = userService;
        this.firebaseApp = firebaseApp;
    }

    // Sync Firebase user details with MySQL
    @PostMapping("/sync")
    public ResponseEntity<User> syncUser(
            Authentication authentication) throws FirebaseAuthException {

        String firebaseUid = authentication.getName();

        UserRecord firebaseUser = FirebaseAuth
                .getInstance(firebaseApp)
                .getUser(firebaseUid);

        String email = firebaseUser.getEmail();

        if (email == null || email.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        String name = firebaseUser.getDisplayName();

        if (name == null || name.isBlank()) {
            name = email.split("@")[0];
        }

        String photoUrl = firebaseUser.getPhotoUrl();

        String authProvider = "password";

        UserInfo[] providers = firebaseUser.getProviderData();

        if (providers != null && providers.length > 0) {
            authProvider = providers[0].getProviderId();
        }

        User savedUser = userService.syncUser(
                firebaseUid,
                name,
                email,
                photoUrl,
                authProvider
        );

        return ResponseEntity.ok(savedUser);
    }

    // Get the currently logged-in user's profile
    @GetMapping("/me")
    public ResponseEntity<User> getCurrentUser(
            Authentication authentication) {

        String firebaseUid = authentication.getName();

        User user = userService.getUserByFirebaseUid(firebaseUid);

        return ResponseEntity.ok(user);
    }

    // Update the currently logged-in user's profile
    @PutMapping("/me")
    public ResponseEntity<User> updateProfile(
            Authentication authentication,
            @RequestBody UserProfileRequest request) {

        String firebaseUid = authentication.getName();

        User updatedUser = userService.updateUserProfile(
                firebaseUid,
                request
        );

        return ResponseEntity.ok(updatedUser);
    }
}
