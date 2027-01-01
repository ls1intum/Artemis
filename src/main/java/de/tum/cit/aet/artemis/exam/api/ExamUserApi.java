package de.tum.cit.aet.artemis.exam.api;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.ExamUserFilesDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.service.ExamUserService;

@Conditional(ExamEnabled.class)
@Controller
@Lazy
public class ExamUserApi extends AbstractExamApi {

    private final ExamUserRepository examUserRepository;

    private final ExamUserService examUserService;

    public ExamUserApi(ExamUserRepository examUserRepository, ExamUserService examUserService) {
        this.examUserRepository = examUserRepository;
        this.examUserService = examUserService;
    }

    /**
     * Reads the stored files of an exam user and the course of the exam.
     *
     * @param examUserId the id of the exam user
     * @return the files of the exam user
     * @throws EntityNotFoundException if the exam user does not exist
     */
    public ExamUserFilesDTO findFilesByIdElseThrow(long examUserId) {
        return examUserRepository.findFilesById(examUserId).orElseThrow(() -> new EntityNotFoundException("ExamUser", String.valueOf(examUserId)));
    }
}
