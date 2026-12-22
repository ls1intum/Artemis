package de.tum.cit.aet.artemis.exam.service.summary;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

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

    private static final DateTimeFormatter LOCAL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final MessageSource messageSource;

    private final JsonMapper jsonMapper;

    private final Map<ZoneId, JsonMapper> mappersByZone = new ConcurrentHashMap<>();

    private final List<String> labelKeys;

    public ExamSummaryRenderRequestService(MessageSource messageSource, JsonMapper jsonMapper) {
        this.messageSource = messageSource;
        this.jsonMapper = jsonMapper;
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
        var markdown = markdownOf(document, pictures);
        return new ExamSummaryRenderRequestDTO(ExamSummaryRenderRequestDTO.SCHEMA_VERSION, document.meta().generatedAt().getEpochSecond(), contentHash, labels, document, markdown,
                pictures.images());
    }

    /**
     * Writes the request as JSON.
     *
     * @param request the request
     * @return the UTF-8 JSON of the request
     */
    public byte[] toJson(ExamSummaryRenderRequestDTO request) {
        ZoneId zone = ZoneId.of(request.document().meta().timeZone());
        return mappersByZone.computeIfAbsent(zone, this::mapperFor).writeValueAsBytes(request);
    }

    private JsonMapper mapperFor(ZoneId zone) {
        var module = new SimpleModule();
        module.addSerializer(Instant.class, new LocalTimestampSerializer(zone));
        return jsonMapper.rebuild().addModule(module).build();
    }

    private static Map<String, ExamSummaryMarkdownDTO> markdownOf(ExamSummaryDocumentDTO document, ExamSummaryPictures pictures) {
        var plain = new ExamSummaryMarkdownContext(pictures);
        var markdown = new LinkedHashMap<String, ExamSummaryMarkdownDTO>();
        for (ExerciseSummaryDTO exercise : document.exercises()) {
            String prefix = "e" + exercise.exerciseId();
            put(markdown, prefix + ".problem", exercise.problemStatement(), new ExamSummaryMarkdownContext(pictures, testResultsOf(exercise), null));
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
                putTexts(markdown, prefix, sa.text(), sa.hint(), sa.explanation(), new ExamSummaryMarkdownContext(context.pictures(), null, spots), context);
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

    /** Writes an instant as the local time in the zone of the document. */
    private static final class LocalTimestampSerializer extends StdSerializer<Instant> {

        private final ZoneId zone;

        LocalTimestampSerializer(ZoneId zone) {
            super(Instant.class);
            this.zone = zone;
        }

        @Override
        public void serialize(Instant value, JsonGenerator generator, SerializationContext context) {
            generator.writeString(LOCAL_TIMESTAMP.format(value.atZone(zone)));
        }
    }
}
