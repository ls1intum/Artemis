package de.tum.cit.aet.artemis.plagiarism.api;

import java.io.File;
import java.io.IOException;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.exception.ProgrammingLanguageNotSupportedForPlagiarismDetectionException;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismDetectionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

@Conditional(PlagiarismEnabled.class)
@Controller
@Lazy
public class PlagiarismDetectionApi extends AbstractPlagiarismApi {

    private final PlagiarismDetectionService plagiarismDetectionService;

    public PlagiarismDetectionApi(PlagiarismDetectionService plagiarismDetectionService) {
        this.plagiarismDetectionService = plagiarismDetectionService;
    }

    public PlagiarismResult checkProgrammingExercise(ProgrammingExercise exercise, int similarityThreshold, int minimumScore, int minimumSize)
            throws IOException, ProgrammingLanguageNotSupportedForPlagiarismDetectionException {
        return plagiarismDetectionService.checkProgrammingExercise(exercise, similarityThreshold, minimumScore, minimumSize);
    }

    public File checkProgrammingExerciseWithJplagReport(ProgrammingExercise exercise, int similarityThreshold, int minimumScore, int minimumSize)
            throws ProgrammingLanguageNotSupportedForPlagiarismDetectionException {
        return plagiarismDetectionService.checkProgrammingExerciseWithJplagReport(exercise, similarityThreshold, minimumScore, minimumSize);
    }

    public PlagiarismResult checkTextExercise(TextExercise exercise, int similarityThreshold, int minimumScore, int minimumSize) {
        return plagiarismDetectionService.checkTextExercise(exercise, similarityThreshold, minimumScore, minimumSize);
    }
}
