package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.AnswerOptionDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ComplaintSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragItemDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DropLocationDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExamInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FileUploadSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.GradeKeyRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MetaDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ModelingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ProgrammingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ResultOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerSpotDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.StudentInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSegmentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TruncationDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;

/**
 * A document with every kind of content the renderer service has to print. It is the source of {@code services/exam-pdf/testdata/request.json}, which the service tests render,
 * so that a change of the wire format fails on both sides. See {@link ExamSummaryRenderRequestContractTest}.
 */
final class ExamSummarySampleDocument {

    static final String LONG_WORD = "abcdefghij".repeat(1000);

    private static final String HASH = "2c26b46b68ffc68ff99b453c1d30413413422d706483bfa0f98a5e886266e7ae";

    private static final String IMAGE_ADDRESS = "/api/core/files/markdown/pattern.png";

    private static final String PNG = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACgAAAAYCAMAAAC/Wk/yAAAABlBMVEX///8+iswoieW+AAAAIElEQVR42mNghAIGKMDJH1WIVyHRCkYVUhR+o+mRKIUA3AUCASp8yuIAAAAASUVORK5CYII=";

    private static final String SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" width="420" height="160" viewBox="0 0 420 160">\n\
            <rect x="10" y="20" width="140" height="90" fill="#ffffff" stroke="#333333"/>\n\
            <text x="80" y="40" text-anchor="middle" font-family="Inter" font-size="14" font-weight="bold">Book</text>\n\
            <line x1="10" y1="50" x2="150" y2="50" stroke="#333333"/>\n\
            <text x="20" y="70" font-family="Inter" font-size="12">title: String</text>\n\
            <rect x="270" y="20" width="140" height="90" fill="#ffffff" stroke="#333333"/>\n\
            <text x="340" y="40" text-anchor="middle" font-family="Inter" font-size="14" font-weight="bold">Member</text>\n\
            <line x1="150" y1="65" x2="270" y2="65" stroke="#333333"/>\n\
            <text x="210" y="58" text-anchor="middle" font-family="Inter" font-size="11">borrows</text>\n\
            </svg>""";

    private ExamSummarySampleDocument() {
    }

    static byte[] pdf() {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
        catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    static ExamSummaryDocumentDTO create() {
        var meta = new MetaDTO(Instant.parse("2026-12-19T13:05:00Z"), ExamSummaryDocumentService.RENDERER_VERSION, "en", "Europe/Berlin", ExamSummaryViewProfile.STUDENT);
        var exam = new ExamInfoDTO(7L, 3L, "Introduction to Software Engineering: Final Exam", "IN0006", "Software Engineering", "Prof. Dr. Ada Lovelace", ExamMode.REAL,
                Instant.parse("2026-12-18T08:00:00Z"), Instant.parse("2026-12-18T10:00:00Z"), 7200, 300, Instant.parse("2026-12-20T08:00:00Z"),
                Instant.parse("2026-12-22T17:00:00Z"), 3);
        var student = new StudentInfoDTO(42L, "Zo\u00EB M\u00FCller-\u041F\u0435\u0442\u0440\u043E\u0432\u0430", "ge42abc", "03712345", false, true, 7200,
                Instant.parse("2026-12-18T08:01:10Z"), Instant.parse("2026-12-18T09:58:30Z"));

        var rows = List.of(row(1, "Explain the observer pattern", ExerciseType.TEXT, 10.0, 8.0), row(2, "Sorting: complexity and code", ExerciseType.PROGRAMMING, 20.0, 15.5),
                row(3, "Class diagram of a library", ExerciseType.MODELING, 15.0, 12.0), row(4, "Upload your sketch", ExerciseType.FILE_UPLOAD, 5.0, 5.0),
                row(5, "Quiz: design principles", ExerciseType.QUIZ, 10.0, 7.5));
        var gradeKey = List.of(new GradeKeyRowDTO("5.0", 0.0, true, 50.0, false, false, false), new GradeKeyRowDTO("4.0", 50.0, true, 60.0, false, true, false),
                new GradeKeyRowDTO("3.0", 60.0, true, 75.0, false, true, true), new GradeKeyRowDTO("1.0", 75.0, true, 100.0, true, true, false));
        var bonusGradeKey = List.of(new GradeKeyRowDTO("0", 0.0, true, 75.0, false, false, false), new GradeKeyRowDTO("0.3", 75.0, true, 100.0, true, true, true));
        var result = new ResultOverviewDTO(60.0, 5.0, 48.0, 80.0, GradeType.GRADE, "3.0", "3.0", true,
                new BonusResultDTO(BonusStrategy.GRADES_CONTINUOUS, "Weekly exercises", 82.0, "0.3", 48.0, "2.7", null, null, null), rows, gradeKey, bonusGradeKey);

        var exercises = List.of(textExercise(), programmingExercise(), modelingExercise(), fileUploadExercise(), quizExercise());
        return new ExamSummaryDocumentDTO(meta, exam, student, List.of(ExamSummaryNotice.INSTRUCTOR_COPY), result, exercises);
    }

    private static ExerciseRowDTO row(int position, String title, ExerciseType type, double max, double achieved) {
        return new ExerciseRowDTO(position * 10L, position, title, type, IncludedInOverallScore.INCLUDED_COMPLETELY, max, 0.0, achieved, achieved / max * 100.0);
    }

    private static ExerciseSummaryDTO exercise(int position, String title, ExerciseType type, double max, double achieved, String problem, List<FeedbackSummaryDTO> feedback,
            Object submission) {
        return exercise(position, title, type, max, achieved, problem, feedback, submission, null);
    }

    private static ExerciseSummaryDTO exercise(int position, String title, ExerciseType type, double max, double achieved, String problem, List<FeedbackSummaryDTO> feedback,
            Object submission, ComplaintSummaryDTO complaint) {
        var details = (ExamSummaryDocumentDTO.SubmissionDetailsDTO) submission;
        return new ExerciseSummaryDTO(position * 10L, position, "Group " + position, title, type, DifficultyLevel.MEDIUM, max, 0.0, false, problem, achieved,
                achieved / max * 100.0, Instant.parse("2026-12-19T09:30:00Z"), feedback, null, details, complaint);
    }

    private static FeedbackSummaryDTO review(String text, String detailText, Double credits, String reference, Boolean positive, Integer number) {
        return new FeedbackSummaryDTO(ExamSummaryFeedbackKind.REVIEW, text, detailText, credits, reference, positive, number, null, null);
    }

    private static ExerciseSummaryDTO textExercise() {
        String problem = "## The observer pattern\n\nExplain the **observer pattern** in your own words and give *one* example. Consider the cost $O(n \\log n)$ of notifying `n` observers.\n\n"
                + "$$\\sum_{i=1}^{n} x_i$$\n\n| Role | Task |\n|:--|--:|\n| Subject | holds the state |\n| Observer | reacts |\n\n> Keep it short.\n\n1. Name the roles\n2. Give an example\n   - a nested point\n\n![A small pattern]("
                + IMAGE_ADDRESS + ")\n\n![Not on this server](https://example.org/a.png)\n";
        String answer = "The subject keeps a list of observers and notifies them.\nSecond line with Cyrillic: \u041F\u0440\u0438\u0432\u0435\u0442, Greek: \u0393\u03B5\u03B9\u03B1 \u03C3\u03BF\u03C5 and CJK: \u3053\u3093\u306B\u3061\u306F \u4E16\u754C.\n"
                + LONG_WORD;
        String marked = "The subject keeps a list of observers";
        var feedback = List.of(review("Good example", "The roles are named correctly.\nWell done.", 5.0, marked, true, 1),
                review("Missing detail", "Notification order is not discussed.", -1.0, null, false, null), review(null, "General remark", null, null, null, null));
        var segments = List.of(new TextSegmentDTO(marked, 1), new TextSegmentDTO(answer.substring(marked.length()), null));
        return exercise(1, "Explain the observer pattern", ExerciseType.TEXT, 10.0, 8.0, problem, feedback,
                new TextSubmissionDetailsDTO(answer, "ENGLISH", 140, answer.length() + 500, segments, new TruncationDTO(500, HASH)),
                new ComplaintSummaryDTO(ComplaintType.COMPLAINT, Instant.parse("2026-12-20T08:00:00Z"),
                        "The notification order is part of my answer, see the second sentence.\n\nPlease check again.", true,
                        "You are right, the second sentence covers the order. The points were corrected.", Instant.parse("2026-12-21T10:30:00Z")));
    }

    private static ExerciseSummaryDTO programmingExercise() {
        String problem = "Implement `mergeSort`.\n\n```java\npublic static int[] mergeSort(int[] values) {\n    // TODO\n    return values; // " + "x".repeat(200)
                + "\n}\n```\n\nCompare with `$HOME` shell usage.\n\n1. [task][Sort the values](<testid>11</testid>,<testid>12</testid>)\n2. [task][Handle duplicates](<testid>11</testid>)\n\n"
                + "@startuml\nclass Book\nclass Member\n@enduml";
        var feedback = List.of(new FeedbackSummaryDTO(ExamSummaryFeedbackKind.TEST, "testMergeSortSorts", null, 4.0, null, true, null, 11L, null),
                new FeedbackSummaryDTO(ExamSummaryFeedbackKind.TEST, "testMergeSortEmptyArray", "Expected [] but was null\n\tat Sort.java:12", 0.0, null, false, null, 12L,
                        new TruncationDTO(90_000, HASH)),
                new FeedbackSummaryDTO(ExamSummaryFeedbackKind.CODE_ISSUE, "Bad practice", "EI_EXPOSE_REP: May expose internal representation", -0.5, "src/Sort.java:12-14", false,
                        null, null, null));
        return exercise(2, "Sorting: complexity and code", ExerciseType.PROGRAMMING, 20.0, 15.5, problem, feedback, new ProgrammingSubmissionDetailsDTO(
                "0123456789abcdef0123456789abcdef01234567", "https://vcs.example.org/git/PROG/prog-ge42abc.git", false, Instant.parse("2026-12-18T09:40:00Z"), 12, 10, 2));
    }

    /**
     * The pictures of the sample document: a small class diagram for the modeling exercise and the PlantUML diagram, and a small PNG for the image of a problem statement and the
     * drag and drop answer.
     *
     * @return the pictures
     */
    static ExamSummaryPictures pictures() {
        return new ExamSummaryPictures() {

            @Override
            public Map<String, String> images() {
                return Map.of("e30.diagram", SVG, "t1", SVG, "t0", PNG, "e50.q2.picture", PNG);
            }

            @Override
            public String markdownImage(String address) {
                return IMAGE_ADDRESS.equals(address) ? "t0" : null;
            }

            @Override
            public String plantUml(String source, Map<Long, TestFeedbackInputDTO> testResults) {
                return "t1";
            }
        };
    }

    private static ExerciseSummaryDTO modelingExercise() {
        return exercise(3, "Class diagram of a library", ExerciseType.MODELING, 15.0, 12.0, "Model a library with books, members and loans.",
                List.of(review("Loan", "The association is missing its multiplicity.", -3.0, "Member -> Book", false, null)),
                new ModelingSubmissionDetailsDTO(DiagramType.ClassDiagram, "A member can borrow many books.", "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                        5231, List.of("Class Book [title; isbn]", "Class Member", "Member -> Book (association, borrows)"), false, null));
    }

    private static ExerciseSummaryDTO fileUploadExercise() {
        return exercise(4, "Upload your sketch", ExerciseType.FILE_UPLOAD, 5.0, 5.0, "Upload a photo of your sketch.", List.of(), new FileUploadSubmissionDetailsDTO(
                "sketch-\u00FCberarbeitet.png", "PNG", Instant.parse("2026-12-18T09:51:00Z"), 482113L, "2c26b46b68ffc68ff99b453c1d30413413422d706483bfa0f98a5e886266e7ae"));
    }

    private static ExerciseSummaryDTO quizExercise() {
        var multipleChoice = new MultipleChoiceAnswerDTO("Which principles apply?", "Select **all** that apply.", "Think of SOLID.", "Both are from SOLID.", 4.0, 2.0,
                ScoringType.PROPORTIONAL_WITH_PENALTY, false, false, true,
                List.of(new AnswerOptionDTO("Single responsibility", true, true, false), new AnswerOptionDTO("Global state", true, false, false),
                        new AnswerOptionDTO("Open/closed", false, true, false), new AnswerOptionDTO("Unclear", true, null, true)));
        var shortAnswer = new ShortAnswerAnswerDTO("Fill the gaps", "A [-spot 1] depends on abstractions, not on [-spot 2].", null, null, 3.0, 3.0, ScoringType.ALL_OR_NOTHING,
                false, true,
                List.of(new ShortAnswerSpotDTO(1, "module", true, List.of("module", "class"), false), new ShortAnswerSpotDTO(2, null, null, List.of("details"), true)));
        var dragAndDrop = new DragAndDropAnswerDTO("Match pattern and purpose", "Drag each purpose to its pattern.", null, null, 3.0, 2.5, ScoringType.PROPORTIONAL_WITHOUT_PENALTY,
                true, true,
                List.of(new DragItemDTO(1, "Notify dependents", false, false), new DragItemDTO(2, "Create objects", false, false), new DragItemDTO(3, null, true, true)),
                List.of(new DropLocationDTO(1, 1, true, List.of(1, 2), false), new DropLocationDTO(2, 3, false, List.of(2), false),
                        new DropLocationDTO(3, null, true, List.of(), false)));
        return exercise(5, "Quiz: design principles", ExerciseType.QUIZ, 10.0, 7.5, null, List.of(),
                new QuizSubmissionDetailsDTO(List.of(multipleChoice, shortAnswer, dragAndDrop), ExamSummaryQuizResult.VISIBLE));
    }
}
