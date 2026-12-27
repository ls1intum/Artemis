package de.tum.cit.aet.artemis.exam.service.summary;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.TimeZone;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonFormat;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.markdown.MathFormulaExtractor.Formula;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryRenderRequestDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryRenderRequestDTO.MathSizeDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;

/**
 * Builds the request for the exam PDF renderer service from a document and writes it as JSON.
 * <p>
 * The labels are the keys {@value #LABEL_PREFIX}* of the message bundles, so that a label added to the bundles reaches the template without a change here. Markdown texts are
 * converted by {@link ExamSummaryMarkdownConverter} and sent under the keys the template looks them up with:
 * <ul>
 * <li>{@code e<exerciseId>.problem}: the problem statement</li>
 * <li>{@code e<exerciseId>.q<n>.text}, {@code .hint}, {@code .explanation}: the texts of the n-th quiz question (from 0)</li>
 * <li>{@code e<exerciseId>.q<n>.o<m>}: the m-th option of a multiple choice question (from 0)</li>
 * </ul>
 * Timestamps are written as local times ({@code 2026-12-19T14:05:00}) in the zone of the document, because the template has no time zone database.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSummaryRenderRequestService {

    /** The prefix of the message keys of the labels. */
    static final String LABEL_PREFIX = "exam.summaryPdf.";

    // A soft budget for optional drawings. Only the renderer enforces its configured MAX_REQUEST_MB.
    private static final int DEFAULT_REQUEST_BYTES = 32 * 1024 * 1024;

    private static final JsonFormat.Value LOCAL_TIMESTAMP = JsonFormat.Value.forPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final MessageSource messageSource;

    private final JsonMapper jsonMapper;

    private final List<String> labelKeys;

    private final MathRenderingService mathRenderingService;

    private final boolean renderMath;

    public ExamSummaryRenderRequestService(MessageSource messageSource, JsonMapper jsonMapper, MathRenderingService mathRenderingService,
            @Value("${artemis.math-renderer.pdf-enabled:false}") boolean renderMath) {
        this.mathRenderingService = mathRenderingService;
        this.renderMath = renderMath;
        this.messageSource = messageSource;
        this.jsonMapper = jsonMapper.rebuild().withConfigOverride(Instant.class, override -> override.setFormat(LOCAL_TIMESTAMP)).build();
        this.labelKeys = ResourceBundle.getBundle("i18n.messages", Locale.ENGLISH).keySet().stream().filter(key -> key.startsWith(LABEL_PREFIX)).sorted().toList();
    }

    /**
     * Builds the request.
     *
     * @param document    the document
     * @param contentHash the content hash of the document
     * @param pictures    the pictures of the document, see {@link ExamSummaryPictureService}
     * @return the request
     */
    public ExamSummaryRenderRequestDTO build(ExamSummaryDocumentDTO document, String contentHash, ExamSummaryPictures pictures) {
        Locale locale = Locale.forLanguageTag(document.meta().language());
        var labels = new LinkedHashMap<String, String>();
        for (String key : labelKeys) {
            labels.put(key.substring(LABEL_PREFIX.length()), messageSource.getMessage(key, null, key, locale));
        }
        // the markdown texts add the pictures they refer to
        var formulas = new LinkedHashMap<Formula, String>();
        var markdown = markdownOf(document, pictures, renderMath ? formulas : null);
        var images = new LinkedHashMap<>(pictures.images());
        var sizes = new LinkedHashMap<String, MathSizeDTO>();
        if (!formulas.isEmpty()) {
            var results = mathRenderingService.render(List.copyOf(formulas.keySet()), false).iterator();
            for (String key : formulas.values()) {
                var result = results.next();
                if ("UNAVAILABLE".equals(result.error())) {
                    throw new ServiceUnavailableException("Math rendering is temporarily unavailable", 5);
                }
                if (result.svg() != null) {
                    images.put(key, result.svg());
                    sizes.put(key, new MathSizeDTO(result.widthEm(), result.heightEm(), result.depthEm()));
                }
            }
        }
        int version = formulas.isEmpty() ? 2 : ExamSummaryRenderRequestDTO.SCHEMA_VERSION;
        return new ExamSummaryRenderRequestDTO(version, document.meta().generatedAt().getEpochSecond(), contentHash, labels, document, markdown, images, sizes);
    }

    /**
     * Writes the request as JSON.
     *
     * @param request the request
     * @return the UTF-8 JSON of the request
     */
    public byte[] toJson(ExamSummaryRenderRequestDTO request) {
        return toJson(request, DEFAULT_REQUEST_BYTES);
    }

    byte[] toJson(ExamSummaryRenderRequestDTO request, int drawingBudget) {
        var timeZone = TimeZone.getTimeZone(ZoneId.of(request.document().meta().timeZone()));
        var writer = jsonMapper.writer().with(timeZone);
        byte[] json = writer.writeValueAsBytes(request);
        int excess = json.length - drawingBudget;
        if (excess <= 0 || request.math().isEmpty()) {
            return json;
        }

        // Keep the source nodes and unrelated pictures. Removing the largest drawings first preserves smaller formulas.
        var images = new LinkedHashMap<>(request.images());
        var sizes = new LinkedHashMap<>(request.math());
        var largestFirst = Comparator.comparingInt((String key) -> images.get(key).length()).reversed();
        for (String key : sizes.keySet().stream().sorted(largestFirst).toList()) {
            // The serialized SVG alone is a lower bound on the space saved, including escaped characters.
            excess -= jsonMapper.writeValueAsBytes(images.remove(key)).length;
            sizes.remove(key);
            if (excess <= 0) {
                break;
            }
        }
        return writer.writeValueAsBytes(new ExamSummaryRenderRequestDTO(request.schemaVersion(), request.createdAtEpochSeconds(), request.contentHash(), request.labels(),
                request.document(), request.markdown(), images, sizes));
    }

    private static Map<String, ExamSummaryMarkdownDTO> markdownOf(ExamSummaryDocumentDTO document, ExamSummaryPictures pictures, @Nullable Map<Formula, String> formulas) {
        var plain = new ExamSummaryMarkdownContext(pictures, null, null, formulas);
        var markdown = new LinkedHashMap<String, ExamSummaryMarkdownDTO>();
        for (ExerciseSummaryDTO exercise : document.exercises()) {
            String prefix = "e" + exercise.exerciseId();
            put(markdown, prefix + ".problem", exercise.problemStatement(), new ExamSummaryMarkdownContext(pictures, testResultsOf(exercise), null, formulas));
            if (exercise.submission() instanceof QuizSubmissionDetailsDTO quiz) {
                List<QuizAnswerDTO> answers = quiz.answers();
                for (int i = 0; i < answers.size(); i++) {
                    putQuestionTexts(markdown, prefix + ".q" + i, answers.get(i), plain);
                }
            }
        }
        return markdown;
    }

    /** The visible test results of an exercise, null if it has no visible result. */
    @Nullable
    private static Map<Long, TestFeedbackInputDTO> testResultsOf(ExerciseSummaryDTO exercise) {
        if (exercise.resultCompletedAt() == null) {
            return null;
        }
        var results = new HashMap<Long, TestFeedbackInputDTO>();
        for (FeedbackSummaryDTO feedback : exercise.feedback()) {
            if (feedback.testCaseId() != null) {
                results.put(feedback.testCaseId(), new TestFeedbackInputDTO(feedback.testCaseId(), Objects.requireNonNullElse(feedback.text(), ""),
                        Boolean.TRUE.equals(feedback.positive()), null, feedback.credits()));
            }
        }
        return results;
    }

    private static void putQuestionTexts(Map<String, ExamSummaryMarkdownDTO> markdown, String prefix, QuizAnswerDTO answer, ExamSummaryMarkdownContext context) {
        switch (answer) {
            case MultipleChoiceAnswerDTO mc -> {
                putTexts(markdown, prefix, mc.text(), mc.hint(), mc.explanation(), context, context);
                for (int i = 0; i < mc.options().size(); i++) {
                    put(markdown, prefix + ".o" + i, mc.options().get(i).text(), context);
                }
            }
            case ShortAnswerAnswerDTO sa -> {
                var spots = new HashMap<Integer, String>();
                sa.spots().forEach(spot -> spots.put(spot.spotNumber(), spot.submittedText()));
                putTexts(markdown, prefix, sa.text(), sa.hint(), sa.explanation(), new ExamSummaryMarkdownContext(context.pictures(), null, spots, context.formulas()), context);
            }
            case DragAndDropAnswerDTO dnd -> putTexts(markdown, prefix, dnd.text(), dnd.hint(), dnd.explanation(), context, context);
        }
    }

    private static void putTexts(Map<String, ExamSummaryMarkdownDTO> markdown, String prefix, @Nullable String text, @Nullable String hint, @Nullable String explanation,
            ExamSummaryMarkdownContext textContext, ExamSummaryMarkdownContext context) {
        put(markdown, prefix + ".text", text, textContext);
        put(markdown, prefix + ".hint", hint, context);
        put(markdown, prefix + ".explanation", explanation, context);
    }

    private static void put(Map<String, ExamSummaryMarkdownDTO> markdown, String key, @Nullable String text, ExamSummaryMarkdownContext context) {
        ExamSummaryMarkdownDTO tree = ExamSummaryMarkdownConverter.convert(text, context);
        if (!tree.blocks().isEmpty()) {
            markdown.put(key, tree);
        }
    }
}
