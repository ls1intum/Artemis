package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.assessment.service.ScorePageService.by;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundToNDecimalPlaces;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.assessment.service.ScorePageService;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreSummaryDTO.ExamExerciseTotalsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreSummaryDTO.ExamScoreBucketDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.ExerciseResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;

/** Summarize the exam once. The existing chart filters remain independent of the student table filters. */
public final class ExamScoreTable {

    private static final Pattern GROUP_COLUMN = Pattern.compile("exerciseGroupIdToExerciseResult[.]([0-9]{1,18})[.]achievedPoints");

    private ExamScoreTable() {
    }

    private record Attendance(boolean submitted, boolean passed, boolean nonEmpty) {
    }

    private record Assignment(long groupId, long exerciseId, boolean submitted, boolean nonEmpty) {
    }

    private static final class Totals {

        private int count;

        private int scored;

        private double points;

        void add(ExerciseResultDTO exercise) {
            count++;
            if (exercise.achievedPoints() != null && exercise.achievedScore() != null) {
                scored++;
                points += exercise.achievedPoints();
            }
        }
    }

    /**
     * Build the unfiltered statistics once for this view.
     *
     * @param exam results for the complete roster
     * @return the table with exercise totals and distributions grouped by submission and pass status
     */
    public static ScorePageService.Table<StudentResultDTO, ExamScoreSummaryDTO> table(ExamScoresDTO exam) {
        var rows = exam.studentResults();
        var bonuses = rows.stream().map(StudentResultDTO::gradeWithBonus).filter(Objects::nonNull).toList();
        var groups = rows.stream().collect(Collectors.groupingBy(row -> new Attendance(Boolean.TRUE.equals(row.submitted()), Boolean.TRUE.equals(row.hasPassed()),
                exercises(row).values().stream().anyMatch(exercise -> Boolean.TRUE.equals(exercise.hasNonEmptySubmission())))));
        var buckets = groups.entrySet().stream().map(entry -> bucket(entry.getKey(), entry.getValue(), !bonuses.isEmpty())).toList();
        var summary = new ExamScoreSummaryDTO(exam.examId(), exam.title(), exam.maxPoints(), exam.averagePointsAchieved(), exam.hasSecondCorrectionAndStarted(),
                exam.exerciseGroups(), rows.stream().anyMatch(row -> row.maxPoints() != null),
                bonuses.stream().map(BonusResultDTO::bonusStrategy).filter(Objects::nonNull).findFirst().orElse(null),
                bonuses.stream().map(BonusResultDTO::presentationScoreThreshold).filter(Objects::nonNull).findFirst().orElse(null),
                rows.stream().anyMatch(row -> row.mostSeverePlagiarismVerdict() != null), bonuses.stream().anyMatch(bonus -> bonus.mostSeverePlagiarismVerdict() != null), buckets,
                exerciseTotals(rows));
        return new ScorePageService.Table<>(rows, summary);
    }

    private static Map<Long, ExerciseResultDTO> exercises(StudentResultDTO row) {
        return row.exerciseGroupIdToExerciseResult() == null ? Map.of() : row.exerciseGroupIdToExerciseResult();
    }

    private static ExamScoreBucketDTO bucket(Attendance key, List<StudentResultDTO> rows, boolean hasBonus) {
        var scored = rows.stream().filter(row -> row.maxPoints() == null || (row.maxPoints() > 0 && row.overallPointsAchieved() != null && row.overallScoreAchieved() != null))
                .toList();
        return new ExamScoreBucketDTO(key.submitted(), key.passed(), key.nonEmpty(), rows.size(), distribution(scored, StudentResultDTO::overallPointsAchieved),
                distribution(scored, StudentResultDTO::overallScoreAchieved), distribution(scored, StudentResultDTO::overallPointsAchievedInFirstCorrection),
                distribution(scored, StudentResultDTO::overallGrade), distribution(scored, StudentResultDTO::overallGradeInFirstCorrection),
                // Both charts count the same attempts. An empty grade maps to the first bin for no-shows and missing bonuses.
                hasBonus ? distribution(scored, row -> row.gradeWithBonus() == null ? "" : Objects.toString(row.gradeWithBonus().finalGrade(), "")) : List.of());
    }

    private static <T extends Comparable<? super T>> List<T> distribution(List<StudentResultDTO> rows, Function<StudentResultDTO, T> field) {
        return rows.stream().map(field).filter(Objects::nonNull).sorted().toList();
    }

    private static List<ExamExerciseTotalsDTO> exerciseTotals(List<StudentResultDTO> rows) {
        var totals = new HashMap<Assignment, Totals>();
        for (var row : rows) {
            exercises(row).forEach((groupId, exercise) -> {
                var key = new Assignment(groupId, exercise.exerciseId(), Boolean.TRUE.equals(row.submitted()), Boolean.TRUE.equals(exercise.hasNonEmptySubmission()));
                totals.computeIfAbsent(key, ignored -> new Totals()).add(exercise);
            });
        }
        return totals.entrySet().stream().map(entry -> {
            var key = entry.getKey();
            var value = entry.getValue();
            return new ExamExerciseTotalsDTO(key.groupId(), key.exerciseId(), key.submitted(), key.nonEmpty(), value.count, value.scored, value.points);
        }).toList();
    }

    /**
     * Match inclusive percentage bounds at the precision displayed to instructors.
     *
     * @param request          submitted status, student search and score filters
     * @param row              student result to check
     * @param accuracyOfScores number of decimal places displayed for the course
     * @return whether the result satisfies all active filters
     */
    public static boolean matches(ScorePageRequestDTO request, StudentResultDTO row, int accuracyOfScores) {
        if (request.submitted() != null && request.submitted() != Boolean.TRUE.equals(row.submitted())) {
            return false;
        }
        Double score = row.overallScoreAchieved();
        if (score != null && (request.minScore() != null || request.maxScore() != null)) {
            score = roundToNDecimalPlaces(score, accuracyOfScores);
        }
        return request.matches(row.name(), row.login(), row.email(), row.registrationNumber(), score);
    }

    /**
     * Resolve a supported column, including an exercise group identified by id.
     *
     * @param column sort field sent by the table
     * @return the comparator for that field
     */
    public static Comparator<StudentResultDTO> order(String column) {
        return switch (column) {
            case "name" -> Comparator.comparing(StudentResultDTO::name, String.CASE_INSENSITIVE_ORDER);
            case "login" -> Comparator.comparing(StudentResultDTO::login, String.CASE_INSENSITIVE_ORDER);
            case "email" -> by(StudentResultDTO::email);
            case "registrationNumber" -> by(StudentResultDTO::registrationNumber);
            case "overallPointsAchieved" -> by(StudentResultDTO::overallPointsAchieved);
            case "overallScoreAchieved" -> by(StudentResultDTO::overallScoreAchieved);
            case "maxPoints" -> by(StudentResultDTO::maxPoints);
            case "mostSeverePlagiarismVerdict" -> by(StudentResultDTO::mostSeverePlagiarismVerdict);
            case "gradeWithBonus.achievedPresentationScore" -> by(row -> row.gradeWithBonus() == null ? null : row.gradeWithBonus().achievedPresentationScore());
            case "gradeWithBonus.bonusGrade" -> by(row -> row.gradeWithBonus() == null ? null : row.gradeWithBonus().bonusGrade());
            case "gradeWithBonus.finalGrade" -> by(row -> row.gradeWithBonus() == null ? null : row.gradeWithBonus().finalGrade());
            case "gradeWithBonus.mostSeverePlagiarismVerdict" -> by(row -> row.gradeWithBonus() == null ? null : row.gradeWithBonus().mostSeverePlagiarismVerdict());
            default -> {
                var matcher = GROUP_COLUMN.matcher(column);
                if (!matcher.matches()) {
                    throw ScorePageService.invalidSort();
                }
                long groupId = Long.parseLong(matcher.group(1));
                yield by(row -> {
                    var exercise = exercises(row).get(groupId);
                    return exercise == null ? null : exercise.achievedPoints();
                });
            }
        };
    }
}
