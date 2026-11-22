
package com.prepzo.backend.repository;

import com.prepzo.backend.entity.InterviewSession;
import com.prepzo.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InterviewSessionRepository
        extends JpaRepository<InterviewSession, Long> {

    List<InterviewSession> findAllByUserOrderByCreatedAtDesc(User user);

    Optional<InterviewSession> findByIdAndUser(Long id, User user);

    long countByUserAndStatus(User user, String status);
}
