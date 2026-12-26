package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.plagiarism.service.JPlagService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismCheckLockService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismWebsocketService;
import de.tum.cit.aet.artemis.plagiarism.service.TextPlagiarismDetectionService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class TextPlagiarismDetectionServiceTest {

    private TextPlagiarismDetectionService service;

    @BeforeEach
    void setUp() {
        var plagiarismService = mock(PlagiarismService.class);
        when(plagiarismService.filterForStudents()).thenReturn(participation -> true);
        service = new TextPlagiarismDetectionService(Optional.empty(), mock(PlagiarismWebsocketService.class), mock(PlagiarismCheckLockService.class), plagiarismService,
                mock(TempFileUtilService.class), mock(JPlagService.class));
    }

    private static TextSubmission submission(long id, String text) {
        var submission = new TextSubmission();
        submission.setId(id);
        submission.setText(text);
        return submission;
    }

    private static TextExercise exerciseWithLatestSubmissions(Submission... submissions) {
        var exercise = new TextExercise();
        Set<StudentParticipation> participations = new HashSet<>();
        for (Submission submission : submissions) {
            var participation = new StudentParticipation();
            participation.setId(submission.getId());
            participation.setSubmissions(new HashSet<>(Set.of(submission)));
            participations.add(participation);
        }
        exercise.setStudentParticipations(participations);
        return exercise;
    }

    @Test
    void withoutMinimumSize_keepsEveryNonEmptySubmission() {
        var oneWord = submission(1, "one");
        var empty = submission(2, "");
        var withoutText = submission(3, null);

        var submissions = service.textSubmissionsForComparison(exerciseWithLatestSubmissions(oneWord, empty, withoutText), 0, 0);

        assertThat(submissions).as("empty submissions are not compared").containsExactly(oneWord);
    }

    @Test
    void withMinimumSize_keepsOnlySubmissionsWithAtLeastThatManyWords() {
        var twoWords = submission(1, "one two");
        var threeWords = submission(2, "one two three");
        var oneWord = submission(3, "one");
        var withoutText = submission(4, null);

        var submissions = service.textSubmissionsForComparison(exerciseWithLatestSubmissions(twoWords, threeWords, oneWord, withoutText), 0, 2);

        assertThat(submissions).containsExactlyInAnyOrder(twoWords, threeWords);
    }
}
