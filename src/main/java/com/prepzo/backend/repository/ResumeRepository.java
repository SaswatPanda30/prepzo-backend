
package com.prepzo.backend.repository;

import com.prepzo.backend.entity.Resume;
import com.prepzo.backend.entity.User;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ResumeRepository extends JpaRepository<Resume, Long> {

    // Get all resumes belonging to a particular user
    List<Resume> findAllByUserOrderByCreatedAtDesc(User user);

    // Find a particular resume belonging to a particular user
    Optional<Resume> findByIdAndUser(Long id, User user);

    // Count resumes uploaded by a user
    long countByUser(User user);

    // Find the default resume of a user
    Optional<Resume> findByUserAndIsDefaultTrue(User user);

}
