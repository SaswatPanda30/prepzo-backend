
package com.prepzo.backend.repository;

import com.prepzo.backend.entity.InterviewAnswer;
import com.prepzo.backend.entity.InterviewSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InterviewAnswerRepository
        extends JpaRepository<InterviewAnswer, Long> {

    List<InterviewAnswer> findAllBySessionOrderByAnsweredAtAsc(
            InterviewSession session
    );

    long countBySession(InterviewSession session);
}
