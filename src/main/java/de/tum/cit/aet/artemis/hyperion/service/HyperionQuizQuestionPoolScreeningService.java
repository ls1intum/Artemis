package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeInput;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Asks the quiz question pool's judge model which ranges of a lecture unit's material offer nothing to test: title pages, schedules, outlines,
 * learning goals, references, organisational notes and closing slides. The screening runs once per unit and version of its material and is
 * stored with the unit's record; a change of the material clears it (see {@link HyperionQuizQuestionPoolPlanService}). A unit longer than the
 * prompt's character budget is screened in pieces. A screening that yields no usable answer is not stored, so the next build tries again.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolScreeningService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolScreeningService.class);

    private static final String PROMPT_SCREEN_SYSTEM = "/prompts/hyperion/screen_lecture_material_system.st";

    private static final String PROMPT_SCREEN_USER = "/prompts/hyperion/screen_lecture_material_user.st";

    private static final String SCREENING_PIPELINE_ID = "HYPERION_QUIZ_POOL_SCREENING";

    /** Calls a piece of material gets before its screening counts as unusable. */
    static final int MAX_ATTEMPTS = 3;

    private final HyperionQuizQuestionPoolModelService modelService;

    private final HyperionPromptTemplateService templateService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    public HyperionQuizQuestionPoolScreeningService(HyperionQuizQuestionPoolModelService modelService, HyperionPromptTemplateService templateService,
            LLMTokenUsageService llmTokenUsageService, QuizQuestionPoolLectureUnitRepository lectureUnitRepository, HyperionQuizQuestionPoolMaterialService materialService) {
        this.modelService = modelService;
        this.templateService = templateService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.lectureUnitRepository = lectureUnitRepository;
        this.materialService = materialService;
    }

    /**
     * Returns the screening of a lecture unit's material. A screening is stored with the unit's record for the material the record names: a
     * stored screening is returned as it is when the record's fingerprint is that of the given material. Otherwise the material is screened in
     * pieces of at most the prompt's character budget, each answer's ranges are checked against its piece, and the result is stored with the unit
     * on the fingerprint of the screened material, which leaves a record that names other material untouched; material that changed after the
     * build reconciled the unit is so screened for this build only, and the next build, which reconciles the change, screens it again.
     *
     * @param course        the course
     * @param userId        the user the token usage is attributed to; may be {@code null}
     * @param unit          the lecture unit
     * @param material      the unit's numbered material with the fingerprint of the sources it was read from
     * @param afterEachCall runs after every model call and returns whether the build may go on; once it returns {@code false}, the screening
     *                          stops and stores nothing
     * @return the screening, or {@code null} when a piece got no usable answer in {@link #MAX_ATTEMPTS} calls or the build may not go on; nothing
     *         is stored then
     */
    @Nullable
    public QuizQuestionPoolScreening screeningOf(Course course, @Nullable Long userId, LectureUnit unit, NumberedMaterial material, BooleanSupplier afterEachCall) {
        List<MaterialLine> lines = material.lines();
        Optional<QuizQuestionPoolLectureUnit> unitRecord = lectureUnitRepository.findByCourseIdAndLectureUnitId(course.getId(), unit.getId());
        if (unitRecord.isPresent() && material.fingerprint().equals(unitRecord.get().getFingerprint()) && unitRecord.get().getScreening() != null) {
            return unitRecord.get().getScreening();
        }
        List<Range> ranges = new ArrayList<>();
        for (List<MaterialLine> piece : pieces(lines, materialService.maxMaterialCharacters())) {
            Answer<ScreeningOutput> answer = screenPiece(course, userId, unit, piece, afterEachCall);
            if (answer == null) {
                log.warn(
                        "Quiz question pool of course [{}]: the screening of lecture unit [{}] got no usable answer; only repeats, titles and credits are marked until the next build",
                        course.getId(), unit.getId());
                return null;
            }
            if (answer.reading() == Reading.STOPPED) {
                log.info("Quiz question pool of course [{}]: the build stopped while it screened lecture unit [{}]; the screening is not stored", course.getId(), unit.getId());
                return null;
            }
            ranges.addAll(rangesIn(answer.output(), piece));
        }
        QuizQuestionPoolScreening screening = new QuizQuestionPoolScreening(ranges);
        if (lectureUnitRepository.updateScreening(course.getId(), unit.getId(), material.fingerprint(), screening, ZonedDateTime.now(ZoneId.systemDefault())) == 0) {
            log.info("Quiz question pool of course [{}]: the material of lecture unit [{}] changed after the build reconciled it; its screening is used by this build only",
                    course.getId(), unit.getId());
        }
        log.info("Quiz question pool of course [{}]: screened {} lines of lecture unit [{}]; ranges that offer nothing to test: {}", course.getId(), lines.size(), unit.getId(),
                ranges.size());
        return screening;
    }

    /**
     * Asks the judge model to screen one piece of the material, up to {@link #MAX_ATTEMPTS} times.
     *
     * @return the first usable answer, or the {@link Reading#STOPPED} answer once the build may not go on; {@code null} when no answer was usable
     */
    private @Nullable Answer<ScreeningOutput> screenPiece(Course course, @Nullable Long userId, LectureUnit unit, List<MaterialLine> piece, BooleanSupplier afterEachCall) {
        String systemPrompt = templateService.render(PROMPT_SCREEN_SYSTEM, Map.of());
        String material = HyperionQuizQuestionPoolMaterial.render(piece, Integer.MAX_VALUE, Map.of());
        String userPrompt = templateService.render(PROMPT_SCREEN_USER,
                Map.of("groundingBlock", HyperionQuizQuestionPoolMaterial.groundingBlock(unit, material), "format", SCREENING_OUTPUT.format()));
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                Answer<ScreeningOutput> answer = modelService.ask(Model.JUDGE, systemPrompt, userPrompt, SCREENING_OUTPUT,
                        HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, SCREENING_PIPELINE_ID, course.getId(), userId), afterEachCall);
                if (answer.reading() == Reading.STOPPED || isUsable(answer.output(), piece)) {
                    return answer;
                }
                log.info("Quiz question pool of course [{}]: screening answer {} for lecture unit [{}] cannot be read or names no range of the material ({})", course.getId(),
                        attempt, unit.getId(), answer.reading());
            }
            catch (RuntimeException e) {
                log.warn("Quiz question pool of course [{}]: screening call {} for lecture unit [{}] failed: {}", course.getId(), attempt, unit.getId(), e.getMessage());
            }
        }
        return null;
    }

    /**
     * Whether a screening answer can be used: one that names no range, or one with at least one range whose ends are lines of the piece. An
     * answer whose every range names other lines, or lacks an end, is asked again rather than taken for a material without such ranges.
     */
    private static boolean isUsable(@Nullable ScreeningOutput output, List<MaterialLine> piece) {
        return output != null && output.ranges() != null && (output.ranges().isEmpty() || !rangesIn(output, piece).isEmpty());
    }

    /**
     * The ranges of one answer, each from its first to its last line in the order of the piece. A range whose first or last line is not a line
     * ID of the piece is dropped; reversed ends are swapped.
     */
    private static List<Range> rangesIn(ScreeningOutput output, List<MaterialLine> piece) {
        List<Range> ranges = new ArrayList<>();
        for (ScreenedRangeOutput range : output.ranges()) {
            if (range == null || range.from() == null || range.to() == null) {
                continue;
            }
            List<String> ids = HyperionQuizQuestionPoolMaterial.idsIn(piece, range.from().strip(), range.to().strip());
            if (!ids.isEmpty()) {
                ranges.add(new Range(ids.getFirst(), ids.getLast(), categoryOf(range.category()), sanitizeInput(range.reason())));
            }
        }
        return ranges;
    }

    private static Category categoryOf(@Nullable String category) {
        if (category == null) {
            return Category.OTHER;
        }
        try {
            return Category.valueOf(category.strip().toUpperCase(Locale.ROOT).replace(' ', '_'));
        }
        catch (IllegalArgumentException _) {
            return Category.OTHER;
        }
    }

    /**
     * Cuts the material into consecutive pieces of at most the given number of characters as {@link HyperionQuizQuestionPoolMaterial#render} shows
     * them, at page or paragraph boundaries; a page larger than that is cut between its lines, and a line larger than that is cut short, keeping
     * its ID.
     *
     * @param material      the numbered material
     * @param maxCharacters the most characters a piece may take
     * @return the pieces, in order
     */
    static List<List<MaterialLine>> pieces(List<MaterialLine> material, int maxCharacters) {
        List<MaterialLine> lines = material.stream().map(line -> cutTo(line, maxCharacters)).toList();
        List<List<MaterialLine>> pieces = new ArrayList<>();
        List<MaterialLine> piece = new ArrayList<>();
        int used = 0;
        int index = 0;
        while (index < lines.size()) {
            int end = index;
            int pageCharacters = 0;
            while (end < lines.size() && lines.get(end).part() == lines.get(index).part() && lines.get(end).page() == lines.get(index).page()) {
                pageCharacters += renderedLength(lines.get(end));
                end++;
            }
            if (!piece.isEmpty() && used + pageCharacters > maxCharacters) {
                pieces.add(piece);
                piece = new ArrayList<>();
                used = 0;
            }
            for (MaterialLine line : lines.subList(index, end)) {
                if (!piece.isEmpty() && used + renderedLength(line) > maxCharacters) {
                    pieces.add(piece);
                    piece = new ArrayList<>();
                    used = 0;
                }
                piece.add(line);
                used += renderedLength(line);
            }
            index = end;
        }
        if (!piece.isEmpty()) {
            pieces.add(piece);
        }
        return pieces;
    }

    /** The line with its text cut short so that it takes at most the given number of characters, see {@link #renderedLength}; its ID stays. */
    private static MaterialLine cutTo(MaterialLine line, int maxCharacters) {
        int excess = renderedLength(line) - maxCharacters;
        if (excess <= 0) {
            return line;
        }
        return new MaterialLine(line.id(), line.part(), line.page(), HyperionQuizQuestionPoolMaterial.prefixOf(line.text(), line.text().length() - excess));
    }

    /** The characters a line takes as {@link HyperionQuizQuestionPoolMaterial#render} shows it, {@code [p14.16] text}, with its line break. */
    private static int renderedLength(MaterialLine line) {
        return ("[" + line.id() + "] " + line.text()).length() + 1;
    }

    /** The output of a screening call: the ranges that offer nothing to test, or a bare array of them. */
    static final OutputShape<ScreeningOutput> SCREENING_OUTPUT = HyperionStructuredOutputs.listShapeOf(ScreeningOutput.class, ScreenedRangeOutput.class, ScreeningOutput::new);

    record ScreeningOutput(@JsonPropertyDescription("every range of lines that offers nothing to test; empty when every line offers something") List<ScreenedRangeOutput> ranges) {
    }

    /**
     * One range a screening reports. A grammar engine generates the fields in the order of the schema, which is fixed here rather than alphabetical,
     * so the range is named before it is classified.
     */
    @JsonPropertyOrder({ "from", "to", "category", "reason" })
    record ScreenedRangeOutput(@JsonPropertyDescription("the ID of the range's first line, such as p2.1") String from,
            @JsonPropertyDescription("the ID of the range's last line; the same as from for a single line") String to, @Schema(allowableValues = {
                    "TITLE", "SCHEDULE", "OUTLINE", "LEARNING_GOALS", "REFERENCES", "ORGANISATIONAL", "CLOSING",
                    "OTHER" }) @JsonPropertyDescription("what the range holds") String category,
            @JsonPropertyDescription("why the range offers nothing to test, in one sentence") String reason){
    }
}
