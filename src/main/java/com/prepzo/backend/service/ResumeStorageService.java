
package com.prepzo.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Service
public class ResumeStorageService {

    private final Path storageLocation;

    public ResumeStorageService(
            @Value("${app.resume.storage-dir}") String storageDirectory) {

        this.storageLocation = Paths.get(storageDirectory)
                .toAbsolutePath()
                .normalize();

        try {
            Files.createDirectories(this.storageLocation);
        } catch (IOException exception) {
            throw new RuntimeException(
                    "Could not initialize resume storage directory",
                    exception
            );
        }
    }

    public Path getUserStorageDirectory(Long userId) {

        Path userDirectory = storageLocation
                .resolve(String.valueOf(userId))
                .normalize();

        if (!userDirectory.startsWith(storageLocation)) {
            throw new IllegalArgumentException("Invalid user storage path");
        }

        try {
            Files.createDirectories(userDirectory);
        } catch (IOException exception) {
            throw new RuntimeException(
                    "Could not create user resume directory",
                    exception
            );
        }

        return userDirectory;
    }
}
