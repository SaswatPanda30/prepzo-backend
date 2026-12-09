
package com.prepzo.backend.service;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.SetOptions;

import com.prepzo.backend.dto.UserProfileRequest;
import com.prepzo.backend.dto.UserProfileResponse;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class FirestoreUserService {

    private final Firestore firestore;

    public FirestoreUserService(Firestore firestore) {
        this.firestore = firestore;
    }

    private DocumentReference userDocument(String firebaseUid) {
        return firestore.collection("users").document(firebaseUid);
    }

    // Create or update Firebase account information.
    // Existing profile information is preserved.
    public UserProfileResponse syncUser(
            String firebaseUid,
            String name,
            String email,
            String photoUrl,
            String authProvider) throws Exception {

        DocumentReference ref = userDocument(firebaseUid);

        DocumentSnapshot existing = ref.get().get();

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("firebaseUid", firebaseUid);
        data.put("name", name);
        data.put("email", email);
        data.put("photoUrl", photoUrl);
        data.put("authProvider", authProvider);
        data.put("updatedAt", Timestamp.now());

        if (!existing.exists()) {
            data.put("phoneNumber", null);
            data.put("location", null);
            data.put("college", null);
            data.put("degree", null);
            data.put("branch", null);
            data.put("graduationYear", null);
            data.put("experienceLevel", null);
            data.put("targetRole", null);
            data.put("preferredDomain", null);
            data.put("technicalSkills", List.of());
            data.put("createdAt", Timestamp.now());
        }

        ref.set(data, SetOptions.merge()).get();

        return getUserByFirebaseUid(firebaseUid);
    }

    // Retrieve profile.
    public UserProfileResponse getUserByFirebaseUid(
            String firebaseUid) throws Exception {

        DocumentSnapshot snapshot =
                userDocument(firebaseUid).get().get();

        if (!snapshot.exists()) {
            throw new IllegalStateException("User profile not found");
        }

        return toResponse(snapshot);
    }

    // Update profile without changing Firebase account information.
    public UserProfileResponse updateUserProfile(
            String firebaseUid,
            UserProfileRequest request) throws Exception {

        DocumentReference ref = userDocument(firebaseUid);

        DocumentSnapshot existing = ref.get().get();

        if (!existing.exists()) {
            throw new IllegalStateException("User profile not found");
        }

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("phoneNumber", request.getPhoneNumber());
        data.put("location", request.getLocation());

        data.put("college", request.getCollege());
        data.put("degree", request.getDegree());
        data.put("branch", request.getBranch());
        data.put("graduationYear", request.getGraduationYear());

        data.put("experienceLevel", request.getExperienceLevel());
        data.put("targetRole", request.getTargetRole());
        data.put("preferredDomain", request.getPreferredDomain());

        data.put(
                "technicalSkills",
                request.getTechnicalSkills() == null
                        ? List.of()
                        : new ArrayList<>(request.getTechnicalSkills())
        );

        data.put("updatedAt", Timestamp.now());

        ref.set(data, SetOptions.merge()).get();

        return getUserByFirebaseUid(firebaseUid);
    }

    private UserProfileResponse toResponse(DocumentSnapshot snapshot) {

        List<String> skills = new ArrayList<>();

        Object rawSkills = snapshot.get("technicalSkills");

        if (rawSkills instanceof List<?> list) {
            for (Object skill : list) {
                if (skill instanceof String value) {
                    skills.add(value);
                }
            }
        }

        return new UserProfileResponse(
                snapshot.getString("firebaseUid"),
                snapshot.getString("name"),
                snapshot.getString("email"),
                snapshot.getString("photoUrl"),
                snapshot.getString("authProvider"),
                snapshot.getString("phoneNumber"),
                snapshot.getString("location"),
                snapshot.getString("college"),
                snapshot.getString("degree"),
                snapshot.getString("branch"),
                toInteger(snapshot.get("graduationYear")),
                snapshot.getString("experienceLevel"),
                snapshot.getString("targetRole"),
                snapshot.getString("preferredDomain"),
                skills,
                toIsoString(snapshot.get("createdAt")),
                toIsoString(snapshot.get("updatedAt"))
        );
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return null;
    }

    private String toIsoString(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toDate().toInstant().toString();
        }
        return value == null ? null : value.toString();
    }
}
