package de.tum.cit.aet.artemis.metis.service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Gatherers;
import java.util.stream.Stream;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.metis.config.MetisEnabled;
import de.tum.cit.aet.artemis.metis.domain.MetisCheck;
import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;
import de.tum.cit.aet.artemis.metis.domain.MetisExerciseConfig;
import de.tum.cit.aet.artemis.metis.domain.MetisFailureReason;
import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;
import de.tum.cit.aet.artemis.metis.dto.MetisCheckDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisDashboardDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisDashboardRowDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisDashboardSummaryDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisExerciseFactsDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisParticipationRowDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionFiguresDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisRatingDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisReviewPageDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisReviewRowDTO;
import de.tum.cit.aet.artemis.metis.repository.MetisCheckRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisExerciseConfigRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisGroupWindowRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisQuestionRepository;
import de.tum.cit.aet.artemis.metis.service.MetisWindowService.EffectiveWindow;
import de.tum.cit.aet.artemis.metis.service.MetisWindowService.ShownGroup;

/**
 * The comprehension checks of one exercise as staff see them: the dashboard with its summary, the questions of one check, the pages of the review, and the
 * export of every question and answer as CSV.
 * <p>
 * All of them list one entry per check, ordered by the student's login: the student's name and login, the tutorial group shown for the student (the group of
 * the student's window, else the alphabetically first group, chosen like the student's own window) and the check with the snapshot of its generation. A
 * participation without a check has no entry; the poller creates the checks of all eligible participations shortly after their due date. Questions are shown
 * only for checks whose questions belong to the current generation (in review, ready, in progress or completed): a check that went back into the queue still
 * holds the questions of its earlier run until its next run deletes them, and so does one whose run failed unexpectedly before.
 * <p>
 * A check skipped for missing consent shows the student's current AI decision as its reason (opted out, undecided, or local AI only under a cloud model)
 * instead of the stored {@code NO_AI_CONSENT}, so that instructors see what keeps the check from being generated.
 * <p>
 * An exercise can have thousands of students, and a question carries up to 11,000 characters of text, so no request holds the texts of a whole exercise: a row
 * of the dashboard has the ratings of its main questions and the number of its follow-ups, the texts of a check are read when its row is opened, the review
 * reads the questions of one page, and the export those of {@value #EXPORT_BATCH_SIZE} checks at a time. Apart from the batches of the export, no request needs more
 * statements for more students.
 */
@Conditional(MetisEnabled.class)
@Lazy
@Service
public class MetisDashboardService {

    /** How many checks the export reads the questions of at a time. */
    private static final int EXPORT_BATCH_SIZE = 50;

    /** The average score is rounded to one decimal, as the client rounds it. */
    private static final double ONE_DECIMAL = 10.0;

    /** The states of a check whose questions belong to its current generation; the questions of any other state are leftovers of an earlier run. */
    private static final Set<MetisCheckStatus> STATES_WITH_QUESTIONS = Set.of(MetisCheckStatus.IN_REVIEW, MetisCheckStatus.READY, MetisCheckStatus.IN_PROGRESS,
            MetisCheckStatus.COMPLETED);

    /** The states of a check its student has not opened yet. */
    private static final Set<MetisCheckStatus> NOT_STARTED_STATES = Set.of(MetisCheckStatus.PENDING, MetisCheckStatus.GENERATING, MetisCheckStatus.IN_REVIEW,
            MetisCheckStatus.READY);

    /** The states of a check that has no questions for its student and therefore nothing to review or rate. */
    private static final Set<MetisCheckStatus> SKIPPED_OR_FAILED_STATES = Set.of(MetisCheckStatus.SKIPPED, MetisCheckStatus.FAILED);

    /** The first columns of the export, which describe the check and repeat on every line of it. */
    private static final List<String> CHECK_COLUMNS = List.of("participation_id", "student_login", "student_name", "tutorial_group", "check_status", "failure_reason",
            "commit_hash", "llm_model", "prompt_version", "generated_at", "started_at", "completed_at");

    /** The last columns of the export, which describe the question of a line; a check without questions leaves them empty. */
    private static final List<String> QUESTION_COLUMNS = List.of("question_order", "question_kind", "parent_question_order", "focus_file_path", "focus_file_changed_lines",
            "question_text", "time_limit_seconds", "regeneration_count", "approved_at", "shown_at", "answered_at", "answer_seconds", "answer_text", "llm_score", "llm_rationale",
            "llm_rated_at");

    /** The header line of the export, the check columns followed by the question columns. */
    private static final String[] CSV_HEADER = Stream.concat(CHECK_COLUMNS.stream(), QUESTION_COLUMNS.stream()).toArray(String[]::new);

    private static final CSVFormat CSV_FORMAT = CSVFormat.DEFAULT.builder().setHeader(CSV_HEADER).get();

    /** Makes a spreadsheet such as Excel read the export as UTF-8. */
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    /** The first characters with which a spreadsheet reads a cell as a formula. */
    private static final String FORMULA_TRIGGERS = "=+-@\t\r";

    /** The kind of a main question in the export. */
    private static final String MAIN = "MAIN";

    /** The kind of a follow-up question in the export. */
    private static final String FOLLOW_UP = "FOLLOW_UP";

    /** The characters a file name of the export must not contain: everything but letters, digits, dots, underscores and hyphens. */
    private static final Pattern UNSAFE_FILE_NAME_CHARACTERS = Pattern.compile("[^A-Za-z0-9._-]");

    private static final String FILE_NAME_SUFFIX = "-comprehension-check.csv";

    private final MetisExerciseConfigRepository configRepository;

    private final MetisGroupWindowRepository groupWindowRepository;

    private final MetisCheckRepository checkRepository;

    private final MetisQuestionRepository questionRepository;

    private final MetisWindowService windowService;

    private final MetisAiConsentService consentService;

    private final TempFileUtilService tempFileUtilService;

    public MetisDashboardService(MetisExerciseConfigRepository configRepository, MetisGroupWindowRepository groupWindowRepository, MetisCheckRepository checkRepository,
            MetisQuestionRepository questionRepository, MetisWindowService windowService, MetisAiConsentService consentService, TempFileUtilService tempFileUtilService) {
        this.configRepository = configRepository;
        this.groupWindowRepository = groupWindowRepository;
        this.checkRepository = checkRepository;
        this.questionRepository = questionRepository;
        this.windowService = windowService;
        this.consentService = consentService;
        this.tempFileUtilService = tempFileUtilService;
    }

    /**
     * The export of an exercise as a file.
     *
     * @param fileName      the name of the file, made of letters, digits, dots, underscores and hyphens only
     * @param contentLength the size of the file in bytes
     * @param content       the CSV encoded as UTF-8, starting with a byte order mark; the caller closes it, which also removes the temporary file it is read from
     */
    public record CsvExport(String fileName, long contentLength, InputStream content) {
    }

    /**
     * The dashboard of an exercise: one row per check with its student, its tutorial group, the ratings of its main questions and the number of its follow-ups,
     * and the summary of all rows.
     *
     * @param exerciseId the exercise
     * @return the summary and the rows, ordered by the student's login; no rows while the exercise has no check
     */
    public MetisDashboardDTO getDashboard(long exerciseId) {
        ExerciseChecks exercise = load(exerciseId);
        Map<Long, List<MetisQuestionFiguresDTO>> questionsByCheck = questionRepository.findFiguresByExerciseId(exerciseId).stream()
                .collect(Collectors.groupingBy(MetisQuestionFiguresDTO::checkId));
        List<MetisDashboardRowDTO> rows = exercise.checks().stream().map(check -> toDashboardRow(exercise, check, questionsByCheck.getOrDefault(check.checkId(), List.of())))
                .toList();
        MetisExerciseConfig config = configRepository.findById(exerciseId).orElse(null);
        return new MetisDashboardDTO(summarize(rows, latestOpenWindowEnd(exercise, config, TimeUtil.now())), rows);
    }

    /**
     * The questions of one check with their answers and ratings, for its opened row on the dashboard.
     *
     * @param exerciseId the exercise the caller is authorized for
     * @param checkId    the check
     * @return the questions in thread order; none while the check has no questions of its current generation
     * @throws EntityNotFoundException if the exercise has no such check
     */
    public List<MetisQuestionDTO> getQuestions(long exerciseId, long checkId) {
        MetisCheck check = checkRepository.findByIdAndExerciseIdElseThrow(checkId, exerciseId);
        if (!hasCurrentQuestions(check.getStatus())) {
            return List.of();
        }
        return toThread(questionRepository.findAllByCheckIdOrderByQuestionOrderAsc(checkId));
    }

    /**
     * One page of the review of an exercise: the checks that match the filters, each with its main questions, and the figures the page shows next to the
     * filters, which cover every check of the exercise.
     *
     * @param exerciseId         the exercise
     * @param tutorialGroupTitle the tutorial group the students have to be shown with, or null for every student
     * @param statuses           the states the checks have to be in, or null for every state
     * @param page               the page, from 0; a page past the last one, which an approval can empty, is answered with the last one
     * @param size               how many checks a page has, at least 1
     * @return the page, its checks ordered by the student's login
     */
    public MetisReviewPageDTO getReviewPage(long exerciseId, @Nullable String tutorialGroupTitle, @Nullable Collection<MetisCheckStatus> statuses, int page, int size) {
        ExerciseChecks exercise = load(exerciseId);
        List<MetisParticipationRowDTO> matching = exercise.checks().stream()
                .filter(check -> tutorialGroupTitle == null || tutorialGroupTitle.equals(exercise.tutorialGroupTitle(check)))
                .filter(check -> statuses == null || statuses.contains(check.status())).toList();
        int lastPage = Math.max(0, (matching.size() - 1) / size);
        int shownPage = Math.min(page, lastPage);
        List<MetisParticipationRowDTO> shown = matching.stream().skip((long) shownPage * size).limit(size).toList();
        Map<Long, List<MetisQuestion>> questionsByCheck = questionsByCheck(shown);
        List<MetisReviewRowDTO> rows = shown.stream().map(check -> toReviewRow(exercise, check, questionsByCheck.getOrDefault(check.checkId(), List.of()))).toList();

        Map<MetisCheckStatus, Long> statusCounts = exercise.checks().stream().collect(Collectors.groupingBy(MetisParticipationRowDTO::status, Collectors.counting()));
        List<String> tutorialGroupTitles = exercise.checks().stream().map(exercise::tutorialGroupTitle).filter(Objects::nonNull).distinct().sorted().toList();
        return new MetisReviewPageDTO(shownPage, matching.size(), statusCounts, tutorialGroupTitles, rows);
    }

    /**
     * Exports the dashboard of an exercise as CSV, one line per question in thread order, with the columns of the check repeated on every line. A check without
     * questions, for example a skipped one, has one line whose question columns are empty. Times are written in ISO-8601 in UTC, and the answer time is the whole
     * seconds between showing and answering the question.
     * <p>
     * The file starts with a byte order mark, so that a spreadsheet reads it as UTF-8. A text cell that a spreadsheet would read as a formula, because it starts
     * with {@code =}, {@code +}, {@code -}, {@code @}, a tab or a carriage return, gets a leading apostrophe, so that opening the export never evaluates what a
     * student or the model wrote.
     * <p>
     * The lines go to a temporary file, batch by batch, so that the size of the export never decides how much memory it takes, and so that a failure is
     * reported before the response starts rather than leaving the browser with half a file.
     *
     * @param exerciseId the exercise
     * @return the file name, the short name of the exercise (or {@code exercise-} and its id without one) followed by {@code -comprehension-check.csv}, and the
     *         content, which the caller closes
     * @throws UncheckedIOException if the temporary file cannot be written or read; like after any other failure, nothing of it is left then
     */
    public CsvExport exportCsv(long exerciseId) {
        ExerciseChecks exercise = load(exerciseId);
        Path file = null;
        try {
            file = tempFileUtilService.createTempFile("metis-export-", ".csv");
            writeCsv(file, exercise);
            // The file holds the logins and the answers of the students, so it goes with the stream instead of waiting for a clean-up
            return new CsvExport(fileName(exerciseId, exercise.facts()), Files.size(file), Files.newInputStream(file, StandardOpenOption.DELETE_ON_CLOSE));
        }
        catch (IOException e) {
            deleteQuietly(file);
            throw new UncheckedIOException("Could not write the Metis export of exercise " + exerciseId, e);
        }
        catch (RuntimeException e) {
            deleteQuietly(file);
            throw e;
        }
    }

    private static void deleteQuietly(@Nullable Path file) {
        if (file != null) {
            FileUtils.deleteQuietly(file.toFile());
        }
    }

    private void writeCsv(Path file, ExerciseChecks exercise) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file)) {
            writer.append(BYTE_ORDER_MARK);
            try (CSVPrinter printer = new CSVPrinter(writer, CSV_FORMAT)) {
                for (List<MetisParticipationRowDTO> batch : exercise.checks().stream().gather(Gatherers.windowFixed(EXPORT_BATCH_SIZE)).toList()) {
                    Map<Long, List<MetisQuestion>> questionsByCheck = questionsByCheck(batch);
                    for (MetisParticipationRowDTO check : batch) {
                        printLines(printer, checkCells(exercise, check), toThread(questionsByCheck.getOrDefault(check.checkId(), List.of())));
                    }
                }
            }
        }
    }

    /**
     * The checks of an exercise and what staff see about their students, without any question.
     *
     * @param facts          the facts about the exercise, or null when it is no programming exercise
     * @param checks         the checks with their students, ordered by the student's login
     * @param groups         the tutorial group shown for each student who is in one, by the student's id
     * @param consentReasons the reason shown for each check that is skipped for missing consent, by the student's id
     */
    private record ExerciseChecks(@Nullable MetisExerciseFactsDTO facts, List<MetisParticipationRowDTO> checks, Map<Long, ShownGroup> groups, Map<Long, String> consentReasons) {

        /** The title of the tutorial group shown for the student of a check, or null for a student without one. */
        @Nullable
        String tutorialGroupTitle(MetisParticipationRowDTO check) {
            ShownGroup group = groups.get(check.studentId());
            return group != null ? group.title() : null;
        }

        /** The check as staff see it: one that is skipped for missing consent names the student's current AI decision as its reason. */
        MetisCheckDTO staffView(MetisParticipationRowDTO check) {
            return MetisCheckDTO.of(check, isSkippedForMissingConsent(check) ? consentReasons.get(check.studentId()) : check.failureReason());
        }
    }

    /**
     * Reads the checks of an exercise with at most five statements, however many students it has: the facts about the exercise, the checks with their students,
     * the windows of the tutorial groups, the registrations in the tutorial groups of the course (left out for an exercise without a course), and the AI
     * decisions of the students whose checks are skipped for missing consent (left out while there is none).
     */
    private ExerciseChecks load(long exerciseId) {
        MetisExerciseFactsDTO facts = configRepository.findExerciseFacts(exerciseId).orElse(null);
        List<MetisParticipationRowDTO> checks = checkRepository.findDashboardRows(exerciseId);
        Long courseId = facts != null ? facts.courseId() : null;
        Map<Long, ShownGroup> groups = windowService.shownGroupsByStudent(courseId, groupWindowRepository.findAllByExerciseId(exerciseId));
        Map<Long, String> consentReasons = consentService
                .staffSkipReasons(checks.stream().filter(MetisDashboardService::isSkippedForMissingConsent).map(MetisParticipationRowDTO::studentId).collect(Collectors.toSet()));
        return new ExerciseChecks(facts, checks, groups, consentReasons);
    }

    /**
     * The questions of a page or a batch of checks by their check, without the ones a check still holds from an earlier generation.
     */
    private Map<Long, List<MetisQuestion>> questionsByCheck(List<MetisParticipationRowDTO> checks) {
        List<Long> checkIds = checks.stream().filter(check -> hasCurrentQuestions(check.status())).map(MetisParticipationRowDTO::checkId).toList();
        if (checkIds.isEmpty()) {
            return Map.of();
        }
        return questionRepository.findAllByCheckIdIn(checkIds).stream().collect(Collectors.groupingBy(MetisQuestion::getCheckId));
    }

    private static List<MetisQuestionDTO> toThread(List<MetisQuestion> questions) {
        return MetisQuestionThreads.inThreadOrder(questions).stream().map(MetisQuestionDTO::ofStaff).toList();
    }

    private static boolean hasCurrentQuestions(MetisCheckStatus status) {
        return STATES_WITH_QUESTIONS.contains(status);
    }

    /**
     * The latest end among the windows that are open now for the students who have not started their check, which tells until when those students can still be
     * expected. A window that has ended, one that opens later, one without end and the window of a student who has started do not count. Each student's window
     * is resolved like the student's own view resolves it, with the individual due date of the participation where it has one.
     */
    @Nullable
    private static ZonedDateTime latestOpenWindowEnd(ExerciseChecks exercise, @Nullable MetisExerciseConfig config, ZonedDateTime now) {
        ZonedDateTime dueDate = exercise.facts() != null ? exercise.facts().dueDate() : null;
        return exercise.checks().stream().filter(check -> NOT_STARTED_STATES.contains(check.status()))
                .map(check -> MetisWindowService.resolveForShownGroup(config, exercise.groups().get(check.studentId()),
                        check.individualDueDate() != null ? check.individualDueDate() : dueDate))
                .filter(window -> window.isOpen(now)).map(EffectiveWindow::end).filter(Objects::nonNull).max(Comparator.comparing(ZonedDateTime::toInstant)).orElse(null);
    }

    /**
     * Whether a check is skipped because its student's AI decision did not allow the model at generation time.
     */
    private static boolean isSkippedForMissingConsent(MetisParticipationRowDTO check) {
        return check.status() == MetisCheckStatus.SKIPPED && MetisFailureReason.NO_AI_CONSENT.name().equals(check.failureReason());
    }

    /**
     * The name of the student of a check, which falls back to the login when the account has no name.
     */
    private static String studentName(MetisParticipationRowDTO check) {
        return Objects.requireNonNullElse(User.displayName(check.firstName(), check.lastName(), check.studentLogin()), check.studentLogin());
    }

    /**
     * One row of the dashboard.
     *
     * @param storedQuestions the figures of every stored question of the check in their order, main questions and follow-ups alike, also the ones the check still
     *                            holds from an earlier generation, which the row leaves out
     */
    private static MetisDashboardRowDTO toDashboardRow(ExerciseChecks exercise, MetisParticipationRowDTO check, List<MetisQuestionFiguresDTO> storedQuestions) {
        List<MetisQuestionFiguresDTO> questions = hasCurrentQuestions(check.status()) ? storedQuestions : List.of();
        List<MetisRatingDTO> ratings = questions.stream().filter(question -> question.parentQuestionId() == null)
                .map(question -> new MetisRatingDTO(question.focusFilePath(), question.llmScore())).toList();
        return new MetisDashboardRowDTO(check.participationId(), studentName(check), check.studentLogin(), exercise.tutorialGroupTitle(check), exercise.staffView(check), ratings,
                questions.size() - ratings.size());
    }

    /**
     * One student on the review page. Follow-ups are asked during the conversation and never reviewed, so only the main questions are listed.
     */
    private static MetisReviewRowDTO toReviewRow(ExerciseChecks exercise, MetisParticipationRowDTO check, List<MetisQuestion> questions) {
        List<MetisQuestionDTO> mainQuestions = MetisQuestionThreads.mainQuestions(questions).stream().map(MetisQuestionDTO::ofReview).toList();
        return new MetisReviewRowDTO(check.participationId(), studentName(check), exercise.tutorialGroupTitle(check), exercise.staffView(check), mainQuestions);
    }

    /**
     * The tiles of the dashboard, computed from its rows.
     */
    private static MetisDashboardSummaryDTO summarize(List<MetisDashboardRowDTO> rows, @Nullable ZonedDateTime windowEnd) {
        int completed = countWithStatus(rows, Set.of(MetisCheckStatus.COMPLETED));
        int inProgress = countWithStatus(rows, Set.of(MetisCheckStatus.IN_PROGRESS));
        int notStarted = countWithStatus(rows, NOT_STARTED_STATES);
        int skippedOrFailed = countWithStatus(rows, SKIPPED_OR_FAILED_STATES);
        int followUps = rows.stream().mapToInt(MetisDashboardRowDTO::followUps).sum();
        return new MetisDashboardSummaryDTO(rows.size(), completed, inProgress, notStarted, skippedOrFailed, averageScore(rows), followUps, windowEnd);
    }

    private static int countWithStatus(List<MetisDashboardRowDTO> rows, Set<MetisCheckStatus> statuses) {
        return (int) rows.stream().filter(row -> statuses.contains(row.check().status())).count();
    }

    /**
     * The mean score of the main questions of the completed checks, the first answer to each question, rounded to one decimal. Follow-ups and the checks that
     * are still in progress do not count.
     *
     * @return the rounded mean, or null when no main question of a completed check has a score
     */
    @Nullable
    private static Double averageScore(List<MetisDashboardRowDTO> rows) {
        OptionalDouble mean = rows.stream().filter(row -> row.check().status() == MetisCheckStatus.COMPLETED).flatMap(row -> row.ratings().stream()).map(MetisRatingDTO::llmScore)
                .filter(Objects::nonNull).mapToInt(Integer::intValue).average();
        if (mean.isEmpty()) {
            return null;
        }
        return Math.round(mean.getAsDouble() * ONE_DECIMAL) / ONE_DECIMAL;
    }

    /**
     * Prints the lines of one check: one per question, or one with empty question columns for a check without questions.
     */
    private static void printLines(CSVPrinter printer, List<Object> checkCells, List<MetisQuestionDTO> questions) throws IOException {
        if (questions.isEmpty()) {
            List<Object> cells = new ArrayList<>(checkCells);
            cells.addAll(Collections.nCopies(QUESTION_COLUMNS.size(), null));
            printLine(printer, cells);
            return;
        }
        Map<Long, Integer> orderById = questions.stream().collect(Collectors.toMap(MetisQuestionDTO::id, MetisQuestionDTO::questionOrder));
        for (MetisQuestionDTO question : questions) {
            List<Object> cells = new ArrayList<>(checkCells);
            cells.addAll(questionCells(question, orderById));
            printLine(printer, cells);
        }
    }

    /**
     * Prints one line of the export. Every text cell passes through {@link #cell(Object)}, whichever column it belongs to, so that no column can be left out of
     * the protection against formulas.
     */
    private static void printLine(CSVPrinter printer, List<Object> cells) throws IOException {
        printer.printRecord(cells.stream().map(MetisDashboardService::cell).toList());
    }

    /**
     * The cells of the columns that describe a check; a null cell is printed empty.
     */
    private static List<Object> checkCells(ExerciseChecks exercise, MetisParticipationRowDTO check) {
        return Arrays.asList(check.participationId(), check.studentLogin(), studentName(check), exercise.tutorialGroupTitle(check), check.status().name(),
                exercise.staffView(check).failureReason(), check.commitHash(), check.llmModel(), check.promptVersion(), timestamp(check.generatedAt()),
                timestamp(check.startedAt()), timestamp(check.completedAt()));
    }

    /**
     * The cells of the columns that describe one question; a null cell is printed empty.
     *
     * @param question  the question of the line
     * @param orderById the order of every question of the same check, by id, for the order of the main question a follow-up belongs to
     */
    private static List<Object> questionCells(MetisQuestionDTO question, Map<Long, Integer> orderById) {
        Long parentId = question.parentQuestionId();
        String kind = parentId != null ? FOLLOW_UP : MAIN;
        Integer parentOrder = parentId != null ? orderById.get(parentId) : null;
        return Arrays.asList(question.questionOrder(), kind, parentOrder, question.focusFilePath(), question.focusFileChangedLines(), question.questionText(),
                question.timeLimitSeconds(), question.regenerationCount(), timestamp(question.approvedAt()), timestamp(question.shownAt()), timestamp(question.answeredAt()),
                answerSeconds(question), question.answerText(), question.llmScore(), question.llmRationale(), timestamp(question.llmRatedAt()));
    }

    /**
     * A cell as it is printed. Text that a spreadsheet would read as a formula gets a leading apostrophe, which the spreadsheet shows as text; numbers, other
     * text and null, which is printed empty, stay as they are.
     */
    @Nullable
    private static Object cell(@Nullable Object value) {
        if (value instanceof String text && !text.isEmpty() && FORMULA_TRIGGERS.indexOf(text.charAt(0)) >= 0) {
            return "'" + text;
        }
        return value;
    }

    /**
     * A time in ISO-8601 in UTC, for example {@code 2024-03-01T10:15:30Z}.
     */
    @Nullable
    private static String timestamp(@Nullable ZonedDateTime time) {
        return time != null ? time.toInstant().toString() : null;
    }

    /**
     * The whole seconds between showing a question and storing its answer, or null for a question that has not been answered.
     */
    @Nullable
    private static Long answerSeconds(MetisQuestionDTO question) {
        ZonedDateTime shownAt = question.shownAt();
        ZonedDateTime answeredAt = question.answeredAt();
        if (shownAt == null || answeredAt == null) {
            return null;
        }
        return Duration.between(shownAt, answeredAt).toSeconds();
    }

    /**
     * The file name of the export: the short name of the exercise, reduced to the characters a file name may safely contain, or {@code exercise-} followed by
     * the exercise id when no such character is left or the exercise has no short name.
     */
    private static String fileName(long exerciseId, @Nullable MetisExerciseFactsDTO facts) {
        String shortName = facts != null && facts.shortName() != null ? UNSAFE_FILE_NAME_CHARACTERS.matcher(facts.shortName()).replaceAll("") : "";
        String exercise = shortName.isEmpty() ? "exercise-" + exerciseId : shortName;
        return exercise + FILE_NAME_SUFFIX;
    }
}
