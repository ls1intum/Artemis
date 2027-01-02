package de.tum.cit.aet.artemis.exam.test_repository;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;

@Lazy
@Repository
@Primary
public interface ExamUserTestRepository extends ExamUserRepository {

    List<ExamUser> findAllByExamId(long examId);
}
