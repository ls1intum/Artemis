package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.jplag.SharedTokenType;
import de.jplag.Submission;
import de.jplag.Token;
import de.jplag.java.JavaLanguage;
import de.jplag.text.NaturalLanguage;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmissionElement;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class PlagiarismSubmissionTest {

    @ParameterizedTest
    @CsvSource({ "4508-student, student", "4508-user1.test.com, user1.test.com", "4508-user-name, user-name", "4508-user-name.test.com, user-name.test.com",
            "4508-user_1.test.com, user_1.test.com", "4508-student.txt, student.txt" })
    void preservesProgrammingStudentLogin(String submissionName, String expectedLogin) {
        var directory = new File("submissions");
        var jplagSubmission = new Submission(submissionName, new File(directory, submissionName), true, List.of(), new JavaLanguage());

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new ProgrammingExercise(), directory);

        assertThat(submission.getSubmissionId()).isEqualTo(4508L);
        assertThat(submission.getStudentLogin()).isEqualTo(expectedLogin);
    }

    @ParameterizedTest
    @CsvSource({ "4508-student.txt, student", "4508-user1.test.com.txt, user1.test.com", "4508-user-name.txt, user-name", "4508-user-name.test.com.txt, user-name.test.com",
            "4508-user_1.test.com.txt, user_1.test.com", "4508-student.txt.txt, student.txt" })
    void preservesTextStudentLoginWithoutExportFileExtension(String submissionName, String expectedLogin) {
        var directory = new File("submissions");
        var file = new File(directory, submissionName);
        var jplagSubmission = new Submission(submissionName, file, true, List.of(file), new NaturalLanguage());

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new TextExercise(), directory);

        assertThat(submission.getSubmissionId()).isEqualTo(4508L);
        assertThat(submission.getStudentLogin()).isEqualTo(expectedLogin);
    }

    @ParameterizedTest
    @CsvSource({ "student, unknown", "abc-student, student" })
    void fallsBackForSubmissionNamesWithoutValidId(String submissionName, String expectedLogin) {
        var directory = new File("submissions");
        var jplagSubmission = new Submission(submissionName, new File(directory, submissionName), true, List.of(), new JavaLanguage());

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new ProgrammingExercise(), directory);

        assertThat(submission.getSubmissionId()).isZero();
        assertThat(submission.getStudentLogin()).isEqualTo(expectedLogin);
    }

    @Test
    void convertsTheTokensOfAProgrammingSubmissionWithTheirPathWithinTheRepository() {
        var directory = new File("submissions");
        var repository = new File(directory, "4508-student");
        var jplagSubmission = new Submission("4508-student", repository, true, List.of(), new JavaLanguage());
        jplagSubmission.setTokenList(List.of(new Token(SharedTokenType.FILE_END, new File(repository, "src/de/Main.java"), 3, 5, 4, 9, 7)));

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new ProgrammingExercise(), directory);

        assertThat(submission.getSize()).isEqualTo(jplagSubmission.getNumberOfTokens()).isPositive();
        assertThat(submission.getScore()).isNull();
        assertThat(submission.getElements()).singleElement().satisfies(element -> assertElement(element, submission, "src/de/Main.java"));
    }

    @Test
    void keepsTheFileNameOfASingleFileSubmissionDirectlyInTheSubmissionDirectory() {
        // without a repository folder there is no parent folder to strip from the path
        var directory = new File("submissions");
        var file = new File(directory, "4508-student.java");
        var jplagSubmission = new Submission("4508-student.java", file, false, List.of(file), new JavaLanguage());
        jplagSubmission.setTokenList(List.of(new Token(SharedTokenType.FILE_END, file, 3, 5, 4, 9, 7)));

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new ProgrammingExercise(), directory);

        assertThat(submission.getElements()).singleElement().satisfies(element -> assertElement(element, submission, "4508-student.java"));
    }

    @Test
    void convertsTheTokensOfATextSubmissionWithoutFile() {
        var directory = new File("submissions");
        var file = new File(directory, "4508-student.txt");
        var jplagSubmission = new Submission("4508-student.txt", file, true, List.of(file), new NaturalLanguage());
        jplagSubmission.setTokenList(List.of(new Token(SharedTokenType.FILE_END, file, 3, 5, 4, 9, 7)));

        var submission = PlagiarismSubmission.fromJPlagSubmission(jplagSubmission, new TextExercise(), directory);

        assertThat(submission.getElements()).singleElement().satisfies(element -> assertElement(element, submission, null));
    }

    @SuppressWarnings("deprecation")
    private static void assertElement(PlagiarismSubmissionElement element, PlagiarismSubmission submission, String expectedFile) {
        assertThat(element.getLine()).isEqualTo(3);
        assertThat(element.getColumn()).isEqualTo(5);
        assertThat(element.getEndLine()).isEqualTo(4);
        assertThat(element.getEndColumn()).isEqualTo(9);
        assertThat(element.getLength()).isEqualTo(7);
        assertThat(element.getFile()).isEqualTo(expectedFile);
        assertThat(element.getPlagiarismSubmission()).isSameAs(submission);
    }
}
