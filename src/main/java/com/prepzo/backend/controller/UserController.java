
package com.prepzo.backend.controller;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserInfo;
import com.google.firebase.auth.UserRecord;

import com.prepzo.backend.dto.UserProfileRequest;
import com.prepzo.backend.dto.UserProfileResponse;
import com.prepzo.backend.service.FirestoreUserService;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final FirestoreUserService userService;
    private final FirebaseApp firebaseApp;

    public UserController(
            FirestoreUserService userService,
            FirebaseApp firebaseApp) {

        this.userService = userService;
        this.firebaseApp = firebaseApp;
    }

    // Sync Firebase Authentication details with Firestore.
    @PostMapping("/sync")
    public ResponseEntity<UserProfileResponse> syncUser(
            Authentication authentication)
            throws Exception {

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

        UserProfileResponse savedUser = userService.syncUser(
                firebaseUid,
                name,
                email,
                photoUrl,
                authProvider
        );

        return ResponseEntity.ok(savedUser);
    }

    // Get the currently logged-in user's profile.
    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> getCurrentUser(
            Authentication authentication) throws Exception {

        String firebaseUid = authentication.getName();

        return ResponseEntity.ok(
                userService.getUserByFirebaseUid(firebaseUid)
        );
    }

    // Update the currently logged-in user's profile.
    @PutMapping("/me")
    public ResponseEntity<UserProfileResponse> updateProfile(
            Authentication authentication,
            @RequestBody UserProfileRequest request)
            throws Exception {

        String firebaseUid = authentication.getName();

        return ResponseEntity.ok(
                userService.updateUserProfile(firebaseUid, request)
        );
    }
}
