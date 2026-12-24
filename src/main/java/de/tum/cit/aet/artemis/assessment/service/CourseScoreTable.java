package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.assessment.service.ScorePageService.by;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundToNDecimalPlaces;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.assessment.dto.CourseScoreContextDTO;
import de.tum.cit.aet.artemis.assessment.dto.StudentCourseScoreInputDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreSummaryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/** Builds the instructor table and its two distributions from the same released exercises and credited totals. */
public final class CourseScoreTable {

    private CourseScoreTable() {
    }

    static CourseScoreRowDTO row(StudentDTO student, StudentCoursePointsDTO points, CourseScoreContextDTO context, StudentCourseScoreInputDTO input,
            Map<Long, CourseGradeScoreDTO> bestGrades) {
        var cases = input.plagiarismCases().stream().collect(Collectors.toMap(PlagiarismCaseScoreDTO::exerciseId, value -> value, PlagiarismCaseScoreDTO::moreSevere));
        boolean plagiarism = cases.values().stream().anyMatch(value -> value.verdict() == PlagiarismVerdict.PLAGIARISM);
        int participated = 0;
        int successful = 0;
        // The "Total" distribution also includes exercises excluded from the credited score.
        var total = new VariantGroupCappedSum();
        for (var exercise : context.exercises()) {
            var grade = bestGrades.get(exercise.id());
            if (grade == null) {
                continue;
            }
            if (exercise.includedInOverallScore() != IncludedInOverallScore.NOT_INCLUDED) {
                participated++;
                if (grade.score() >= 100) {
                    successful++;
                }
            }
            if (!plagiarism) {
                double achieved = CourseScoreCalculator.calculatePointsAchievedFromExercise(exercise, grade.score(), cases.get(exercise.id()), context.settings());
                total.add(exercise.variantGroupId(), exercise.variantGroupMaxPoints(), achieved);
            }
        }
        double maximum = context.maxAndReachablePoints().maxPoints();
        double score = maximum > 0 ? roundToNDecimalPlaces(points.overallPoints() / maximum * 100, context.settings().accuracyOfScores()) : 0;
        return new CourseScoreRowDTO(student, points, score, total.total() + points.presentationPoints(), participated, successful, plagiarism);
    }

    /**
     * Build the unfiltered statistics once for this view.
     *
     * @param rows results for the complete roster
     * @return the table with the credited and total point distributions and reference row
     */
    public static ScorePageService.Table<CourseScoreRowDTO, CourseScoreSummaryDTO> table(List<CourseScoreRowDTO> rows) {
        var types = new EnumMap<ExerciseType, Double>(ExerciseType.class);
        for (var type : ExerciseType.values()) {
            types.put(type, average(rows, row -> row.points().pointsByType().getOrDefault(type, 0.0)));
        }
        var average = new StudentCoursePointsDTO(average(rows, row -> row.points().overallPoints()), average(rows, row -> row.points().uncappedPoints()),
                average(rows, row -> row.points().presentationPoints()), types);
        var summary = new CourseScoreSummaryDTO(rows.stream().map(row -> row.points().overallPoints()).sorted().toList(),
                rows.stream().map(CourseScoreRowDTO::totalPoints).sorted().toList(), average, average(rows, CourseScoreRowDTO::participated),
                average(rows, CourseScoreRowDTO::successful));
        return new ScorePageService.Table<>(rows, summary);
    }

    private static double average(List<CourseScoreRowDTO> rows, ToDoubleFunction<CourseScoreRowDTO> field) {
        return rows.stream().mapToDouble(field).average().orElse(0);
    }

    public static boolean matches(ScorePageRequestDTO request, CourseScoreRowDTO row) {
        var student = row.student();
        return request.matches(student.name(), student.login(), student.email(), student.registrationNumber(), row.score());
    }

    /**
     * Resolve a supported column, including points by exercise type.
     *
     * @param column sort field sent by the table
     * @return the comparator for that field
     */
    public static Comparator<CourseScoreRowDTO> order(String column) {
        return switch (column) {
            case "student.name" -> Comparator.comparing(row -> row.student().name(), String.CASE_INSENSITIVE_ORDER);
            case "student.login" -> Comparator.comparing(row -> row.student().login(), String.CASE_INSENSITIVE_ORDER);
            case "numberOfParticipatedExercises" -> by(CourseScoreRowDTO::participated);
            case "numberOfSuccessfulExercises" -> by(CourseScoreRowDTO::successful);
            case "presentationPoints" -> by(row -> row.points().presentationPoints());
            case "overallPointsUncapped" -> by(row -> row.points().uncappedPoints());
            case "excessVariantPoints" -> by(row -> row.points().uncappedPoints() - row.points().overallPoints());
            case "overallPoints" -> by(row -> row.points().overallPoints());
            default -> {
                var type = Arrays.stream(ExerciseType.values()).filter(value -> column.equals("sumPointsPerExerciseType." + value.getValue())).findFirst()
                        .orElseThrow(ScorePageService::invalidSort);
                yield by(row -> row.points().pointsByType() == null ? 0.0 : row.points().pointsByType().getOrDefault(type, 0.0));
            }
        };
    }
}
