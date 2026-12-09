package de.tum.cit.aet.artemis.hyperion.service;

import java.io.IOException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescriptions;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.Part;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;

/**
 * Asks the quiz question pool's generator model what the figure on each page of a lecture unit's slides shows beyond the page's text, for a
 * course with visual analysis on. The model sees the rendered page and its text and answers with one sentence per fact, or with none when the
 * figure adds nothing, such as a logo or a decorative photo. Every page is described, since telling figure pages apart by their images and
 * paths missed half of them. The descriptions are made once per version of the unit's material and stored with the unit's record; a change
 * of the material clears them (see {@link HyperionQuizQuestionPoolPlanService}). A page whose description fails is left without one and
 * described again by a later build that prepares the unit's material again, which a build does when it generates or checks questions of
 * the unit.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolFigureService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolFigureService.class);

    private static final String PROMPT_DESCRIBE_SYSTEM = "/prompts/hyperion/describe_slide_figure_system.st";

    private static final String PROMPT_DESCRIBE_USER = "/prompts/hyperion/describe_slide_figure_user.st";

    private static final String DESCRIPTION_PIPELINE_ID = "HYPERION_QUIZ_POOL_FIGURE_DESCRIPTION";

    /** Calls a page gets before its figure counts as not described in this build. */
    static final int MAX_ATTEMPTS = 3;

    /**
     * Pages in a row whose description fails before a build stops describing the unit's pages, such as when the generator's endpoint refuses
     * images; the remaining pages wait for a later build.
     */
    static final int MAX_FAILED_PAGES_IN_A_ROW = 3;

    /** The most sentences a description keeps; the prompt asks for at most 120 words. */
    static final int MAX_SENTENCES = 10;

    /** The output of a description call. */
    static final OutputShape<FigureOutput> FIGURE_OUTPUT = HyperionStructuredOutputs.shapeOf(FigureOutput.class);

    private final HyperionQuizQuestionPoolModelService modelService;

    private final HyperionPromptTemplateService templateService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    public HyperionQuizQuestionPoolFigureService(HyperionQuizQuestionPoolModelService modelService, HyperionPromptTemplateService templateService,
            LLMTokenUsageService llmTokenUsageService, QuizQuestionPoolLectureUnitRepository lectureUnitRepository, HyperionQuizQuestionPoolMaterialService materialService) {
        this.modelService = modelService;
        this.templateService = templateService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.lectureUnitRepository = lectureUnitRepository;
        this.materialService = materialService;
    }

    /**
     * Returns the descriptions of the figures on the slide pages of a lecture unit. Stored descriptions are returned as they are; every page
     * of the unit's PDF without one is described from its rendered image and its text, and the descriptions are stored with the unit after
     * each described page, while the unit's record names the material they were made from. Stored descriptions of other material are not
     * taken over. A page whose rendering or description fails is logged and left out; after {@link #MAX_FAILED_PAGES_IN_A_ROW} pages in a row
     * whose description failed, pages that cannot be rendered not counted, the remaining pages are left to a later build that prepares the
     * unit's material again. Once the build may not go on, the remaining pages are left as well; the descriptions stored until then are kept.
     *
     * @param course        the course
     * @param userId        the user the token usage is attributed to; may be {@code null}
     * @param unit          the lecture unit, with a stored PDF
     * @param material      the unit's numbered slides, see {@link HyperionQuizQuestionPoolMaterial#numberSlides}, with the fingerprint of the
     *                          sources they were read from
     * @param afterEachCall runs after every model call and returns whether the build may go on, such as while it still holds its lease
     * @return the sentences of the description of every described page, by page; a page whose figure shows nothing beyond its text has none
     */
    public Map<Integer, List<String>> descriptionsOf(Course course, @Nullable Long userId, AttachmentVideoUnit unit, NumberedMaterial material, BooleanSupplier afterEachCall) {
        Map<Integer, List<String>> described = new TreeMap<>();
        // stored descriptions belong to the material the unit's record names; the descriptions of other material are not taken over
        lectureUnitRepository.findByCourseIdAndLectureUnitId(course.getId(), unit.getId())
                .filter(unitRecord -> material.fingerprint().equals(unitRecord.getFingerprint()) && unitRecord.getFigureDescriptions() != null)
                .ifPresent(unitRecord -> unitRecord.getFigureDescriptions().pages().forEach(page -> described.put(page.page(), page.sentences())));
        int pageCount;
        try {
            pageCount = materialService.pageCount(unit);
        }
        catch (IOException e) {
            log.warn("Quiz question pool of course [{}]: the figures of lecture unit [{}] cannot be described, since its PDF cannot be read: {}", course.getId(), unit.getId(),
                    e.getMessage());
            return described;
        }
        int newlyDescribed = 0;
        int failedInARow = 0;
        for (int page = 1; page <= pageCount && failedInARow < MAX_FAILED_PAGES_IN_A_ROW; page++) {
            PageOutcome outcome = describePage(course, userId, unit, page, material, described, afterEachCall);
            if (outcome == PageOutcome.STOPPED) {
                break;
            }
            switch (outcome) {
                // a described page separates the failed pages, which are then no longer in a row
                case DESCRIBED_BEFORE -> failedInARow = 0;
                case DESCRIBED -> {
                    failedInARow = 0;
                    newlyDescribed++;
                }
                case FAILED -> failedInARow++;
                default -> {
                    // a page that cannot be rendered says nothing about whether the generator accepts images, so it is not counted as a failed page
                }
            }
        }
        if (failedInARow >= MAX_FAILED_PAGES_IN_A_ROW) {
            log.warn("Quiz question pool of course [{}]: the figures of {} pages of lecture unit [{}] in a row got no description, so the generator model may not accept images; "
                    + "the pages left wait for a later build", course.getId(), failedInARow, unit.getId());
        }
        if (newlyDescribed > 0) {
            log.info("Quiz question pool of course [{}]: described the figures of {} pages of lecture unit [{}]; {} of {} pages show something beyond their text", course.getId(),
                    newlyDescribed, unit.getId(), described.values().stream().filter(sentences -> !sentences.isEmpty()).count(), pageCount);
        }
        return described;
    }

    /** What became of a page of the unit in {@link #descriptionsOf}. */
    private enum PageOutcome {
        /** The page had a description already. */
        DESCRIBED_BEFORE,
        /** The page could not be rendered and is left to a later build. */
        NOT_RENDERED,
        /** The page got no usable description and is left to a later build. */
        FAILED,
        /** The page was described and the descriptions of the unit were stored. */
        DESCRIBED,
        /** The build may not go on; the page and the pages after it are left to a later build. */
        STOPPED
    }

    /**
     * Describes the figure on one page of the unit that has no description yet and stores the descriptions of the unit with the new one, see
     * {@link #descriptionsOf}.
     *
     * @param described the descriptions of the unit by page, which receives the new one
     * @return what became of the page
     */
    private PageOutcome describePage(Course course, @Nullable Long userId, AttachmentVideoUnit unit, int page, NumberedMaterial material, Map<Integer, List<String>> described,
            BooleanSupplier afterEachCall) {
        if (described.containsKey(page)) {
            return PageOutcome.DESCRIBED_BEFORE;
        }
        byte[] jpeg = render(course, unit, page);
        if (jpeg == null) {
            return PageOutcome.NOT_RENDERED;
        }
        Answer<FigureOutput> answer = describe(course, userId, unit, page, jpeg, material.lines(), afterEachCall);
        if (answer != null && answer.reading() == Reading.STOPPED) {
            log.info("Quiz question pool of course [{}]: the build stopped while it described the figures of lecture unit [{}]; page {} and the pages after it wait for a "
                    + "later build", course.getId(), unit.getId(), page);
            return PageOutcome.STOPPED;
        }
        if (answer == null) {
            log.warn("Quiz question pool of course [{}]: page {} of lecture unit [{}] stays without a description of its figure until a later build", course.getId(), page,
                    unit.getId());
            return PageOutcome.FAILED;
        }
        described.put(page, sentencesOf(answer.output()));
        List<QuizQuestionPoolFigureDescriptions.Page> pages = new ArrayList<>();
        described.forEach((number, text) -> pages.add(new QuizQuestionPoolFigureDescriptions.Page(number, text)));
        lectureUnitRepository.updateFigureDescriptions(course.getId(), unit.getId(), material.fingerprint(), new QuizQuestionPoolFigureDescriptions(pages),
                ZonedDateTime.now(ZoneId.systemDefault()));
        return PageOutcome.DESCRIBED;
    }

    /** Renders one page of the unit's PDF; {@code null} when it cannot be rendered, which leaves the page to a later build. */
    private byte @Nullable [] render(Course course, AttachmentVideoUnit unit, int page) {
        try {
            return materialService.renderPage(unit, page);
        }
        catch (IOException | RuntimeException e) {
            log.warn("Quiz question pool of course [{}]: page {} of lecture unit [{}] cannot be rendered to describe its figure: {}", course.getId(), page, unit.getId(),
                    e.getMessage());
            return null;
        }
    }

    /**
     * Describes the figure on one rendered page, asking the generator model up to {@link #MAX_ATTEMPTS} times.
     *
     * @return the first usable answer, or the {@link Reading#STOPPED} answer once the build may not go on; {@code null} when no call gave a usable
     *         answer
     */
    private @Nullable Answer<FigureOutput> describe(Course course, @Nullable Long userId, AttachmentVideoUnit unit, int page, byte[] jpeg, List<MaterialLine> slides,
            BooleanSupplier afterEachCall) {
        List<MaterialLine> pageLines = slides.stream().filter(line -> line.part() == Part.SLIDES && line.page() == page).toList();
        String systemPrompt = templateService.render(PROMPT_DESCRIBE_SYSTEM, Map.of());
        String userPrompt = templateService.render(PROMPT_DESCRIBE_USER,
                Map.of("page", String.valueOf(page), "groundingBlock",
                        HyperionQuizQuestionPoolMaterial.groundingBlock(unit, HyperionQuizQuestionPoolMaterial.render(pageLines, Integer.MAX_VALUE, Map.of())), "format",
                        FIGURE_OUTPUT.format()));
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                Answer<FigureOutput> answer = modelService.askAboutImage(Model.GENERATOR, systemPrompt, userPrompt, jpeg, FIGURE_OUTPUT,
                        HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, DESCRIPTION_PIPELINE_ID, course.getId(), userId), afterEachCall);
                if (answer.reading() == Reading.STOPPED || answer.output() != null && answer.output().sentences() != null) {
                    return answer;
                }
                log.info("Quiz question pool of course [{}]: figure description {} of page {} of lecture unit [{}] cannot be read ({})", course.getId(), attempt, page,
                        unit.getId(), answer.reading());
            }
            catch (RuntimeException e) {
                log.warn("Quiz question pool of course [{}]: figure description call {} for page {} of lecture unit [{}] failed: {}", course.getId(), attempt, page, unit.getId(),
                        e.getMessage());
            }
        }
        return null;
    }

    /** The sentences of a usable description, blank ones dropped and at most {@link #MAX_SENTENCES} kept. */
    private static List<String> sentencesOf(@Nullable FigureOutput output) {
        if (output == null || output.sentences() == null) {
            return List.of();
        }
        return output.sentences().stream().filter(sentence -> sentence != null && !sentence.isBlank()).map(String::strip).limit(MAX_SENTENCES).toList();
    }

    /**
     * The output of a description call.
     *
     * @param sentences what the figure shows beyond the page's text, one fact per sentence
     */
    record FigureOutput(@JsonPropertyDescription("what the figure shows beyond the page's text, one fact per sentence; empty when it shows nothing more") List<String> sentences) {
    }
}
