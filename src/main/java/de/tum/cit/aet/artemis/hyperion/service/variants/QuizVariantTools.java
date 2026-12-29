package de.tum.cit.aet.artemis.hyperion.service.variants;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSolution;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.AnswerOptionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.DragAndDropQuestionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.DragItemFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.DropLocationFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.MultipleChoiceQuestionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.QuizQuestionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.ShortAnswerQuestionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.ShortAnswerSolutionFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.ShortAnswerSpotFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;

/**
 * The quiz-exercise toolset for one agent round. One instance is created per round by
 * {@link QuizVariantAdapterService#createTools}; it is NOT a Spring bean.
 *
 * Questions are exchanged as {@link QuizQuestionFromEditorDTO}, the format of the quiz editor (discriminated by
 * {@code "type": "multiple-choice" | "drag-and-drop" | "short-answer"}), so edits are schema-checked simply by
 * reading them. Validation errors are returned TO THE MODEL as the tool result. DnD background/item images are
 * carried over unchanged — image paths must not be added or altered.
 *
 * Cancellation: once the cancel flag is set, every tool short-circuits with an instruction to stop and the
 * round's internal tool loop ends after that result; the pipeline performs the actual abort at the next round
 * boundary.
 */
class QuizVariantTools implements VariantToolset {

    private static final Logger log = LoggerFactory.getLogger(QuizVariantTools.class);

    /** Per-round tool-call budget (see {@link VariantRoundBudget}); lower than the programming budget — no repository work. */
    private static final int TOOL_CALL_BUDGET = 25;

    private final long quizExerciseId;

    private final String jobId;

    private final ExerciseVariantJobService jobService;

    private final QuizExerciseRepository quizExerciseRepository;

    private final QuizExerciseService quizExerciseService;

    private final JsonMapper objectMapper;

    private volatile String finishSummary;

    private final ConcurrentHashMap<String, VariantJob.CallStat> toolCallStats = new ConcurrentHashMap<>();

    private final VariantRoundBudget budget;

    QuizVariantTools(long quizExerciseId, String jobId, ExerciseVariantJobService jobService, QuizExerciseRepository quizExerciseRepository,
            QuizExerciseService quizExerciseService, JsonMapper objectMapper) {
        this.quizExerciseId = quizExerciseId;
        this.jobId = jobId;
        this.jobService = jobService;
        this.quizExerciseRepository = quizExerciseRepository;
        this.quizExerciseService = quizExerciseService;
        this.objectMapper = objectMapper;
        this.budget = new VariantRoundBudget(TOOL_CALL_BUDGET, jobId, jobService);
    }

    @Override
    public List<ToolCallback> toolCallbacks() {
        return VariantToolset.withTiming(MethodToolCallbackProvider.builder().toolObjects(this).build().getToolCallbacks(), toolCallStats, budget::roundOver);
    }

    @Override
    public Map<String, VariantJob.CallStat> toolCallStats() {
        return Map.copyOf(toolCallStats);
    }

    @Override
    public String finishSummary() {
        return finishSummary;
    }

    @Tool(description = "Get all questions of the variant quiz as a JSON array (the quiz editor format, discriminated by \"type\"). "
            + "Array order is the question order; use the array index with updateQuestion. Preserve the ids of elements you keep. "
            + "Mappings refer to spots, solutions, drag items and drop locations by their \"tempID\"; give an element you add a \"tempID\" of its own and no \"id\".")
    public String getQuestions() {
        String stop = stopNotice();
        if (stop != null) {
            return stop;
        }
        try {
            QuizExercise quiz = quizExerciseRepository.findByIdWithQuestionsElseThrow(quizExerciseId);
            return serializeQuestions(objectMapper, quiz.getQuizQuestions());
        }
        catch (Exception e) {
            return "Error: could not read the quiz questions: " + e.getMessage();
        }
    }

    @Tool(description = "Replace one question of the variant quiz with the given question JSON (same format as getQuestions returns, "
            + "including the \"type\" discriminator). The question type must stay the same. Keep the ids of all elements you do not remove. "
            + "For drag-and-drop questions, image paths (background and drag item pictures) must remain exactly as they are — only text and mappings may change.")
    public String updateQuestion(@ToolParam(description = "the 0-based index of the question to replace (order of getQuestions)") Integer index,
            @ToolParam(description = "the full new question as JSON, in the same format getQuestions returns") String questionJson) {
        String stop = stopNotice();
        if (stop != null) {
            return stop;
        }
        // Boxed parameter on purpose: with a primitive int, a model omitting "index" crashes argument
        // unboxing inside Spring AI and kills the whole round; a null must go back to the model instead.
        if (index == null) {
            return "Error: the \"index\" argument is required — pass the 0-based question index from getQuestions.";
        }
        if (questionJson == null || questionJson.isBlank()) {
            return "Error: the \"questionJson\" argument is required — pass the full question JSON.";
        }
        try {
            // Categories and batches MUST be fetched eagerly: QuizExerciseService.save walks both, and a lazy
            // proxy on this detached instance would throw a LazyInitializationException on save.
            QuizExercise quiz = quizExerciseRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExerciseId);
            String error = replaceQuestion(quiz, index, questionJson);
            if (error != null) {
                return "Error: " + error;
            }
            quizExerciseService.save(quiz);
            log.debug("Variant job {}: replaced quiz question {} of exercise {}", jobId, index, quizExerciseId);
            return "Question " + index + " updated. " + (quiz.isValid() ? "The quiz is currently valid." : "The quiz is NOT valid yet — use validateQuiz for details.");
        }
        catch (Exception e) {
            return "Error: could not update question " + index + ": " + e.getMessage();
        }
    }

    /** One question replacement for the batch {@link #updateQuestions} tool: the target index and its new JSON. */
    public record QuestionEdit(@JsonPropertyDescription("the 0-based index of the question to replace (order of getQuestions)") Integer index,
            @JsonPropertyDescription("the full new question as JSON, in the same format getQuestions returns, including the \"type\" discriminator") String questionJson) {
    }

    @Tool(description = "Replace MULTIPLE questions of the variant quiz in a SINGLE call. Strongly prefer this over several updateQuestion calls when re-theming more than one "
            + "question: pass all the { index, questionJson } edits at once. Edits are applied in order and each is reported independently as updated or with a precise error; "
            + "a failed edit never blocks the others, and only the successful edits are persisted (once, at the end). Same rules as updateQuestion: keep each question's type and "
            + "element ids, and keep drag-and-drop image paths exactly as they are.")
    public String updateQuestions(@ToolParam(description = "the question replacements to apply; each has index and questionJson") List<QuestionEdit> edits) {
        String stop = stopNotice();
        if (stop != null) {
            return stop;
        }
        if (edits == null || edits.isEmpty()) {
            return "Error: no question edits were provided. Pass at least one { index, questionJson } edit.";
        }
        try {
            // Categories and batches MUST be fetched eagerly (see updateQuestion).
            QuizExercise quiz = quizExerciseRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExerciseId);
            StringBuilder report = new StringBuilder();
            int appliedCount = 0;
            for (int position = 0; position < edits.size(); position++) {
                QuestionEdit edit = edits.get(position);
                report.append("Edit ").append(position + 1);
                if (edit == null || edit.index() == null) {
                    report.append(": Error: the \"index\" argument is required — pass the 0-based question index from getQuestions.\n");
                    continue;
                }
                report.append(" (question ").append(edit.index()).append("): ");
                if (edit.questionJson() == null || edit.questionJson().isBlank()) {
                    report.append("Error: the \"questionJson\" argument is required — pass the full question JSON.\n");
                    continue;
                }
                String error = replaceQuestion(quiz, edit.index(), edit.questionJson());
                if (error != null) {
                    report.append("Error: ").append(error).append('\n');
                    continue;
                }
                appliedCount++;
                report.append("updated.\n");
            }
            if (appliedCount > 0) {
                quizExerciseService.save(quiz);
                log.debug("Variant job {}: replaced {} quiz question(s) of exercise {}", jobId, appliedCount, quizExerciseId);
            }
            report.append(appliedCount).append(" of ").append(edits.size()).append(" question(s) updated. ")
                    .append(quiz.isValid() ? "The quiz is currently valid." : "The quiz is NOT valid yet — use validateQuiz for details.");
            return report.toString();
        }
        catch (Exception e) {
            return "Error: could not update the questions: " + e.getMessage();
        }
    }

    /**
     * Replaces the question at {@code index} of {@code quiz} in memory with the deserialized {@code questionJson}
     * (id and child back-references restored). Shared by the single {@link #updateQuestion} and the
     * batch {@link #updateQuestions} tools so the validation and reconnection rules are defined once; the caller
     * saves the quiz. Returns a precise, model-facing reason (WITHOUT an "Error: " prefix) on rejection, or
     * {@code null} when the replacement was applied.
     */
    private String replaceQuestion(QuizExercise quiz, int index, String questionJson) {
        List<QuizQuestion> questions = quiz.getQuizQuestions();
        if (index < 0 || index >= questions.size()) {
            return "question index " + index + " is out of range — the quiz has " + questions.size() + " question(s) (indices 0-" + (questions.size() - 1) + ").";
        }
        QuizQuestion existing = questions.get(index);
        QuizQuestionFromEditorDTO update;
        QuizQuestion updated;
        try {
            update = objectMapper.readValue(questionJson, QuizQuestionFromEditorDTO.class);
            if (!update.getClass().equals(QuizQuestionFromEditorDTO.of(existing).getClass())) {
                return "the question type must not change (existing question " + index + " is of type '" + existing.getClass().getSimpleName() + "').";
            }
            updated = update.toDomainObject();
        }
        catch (Exception parseError) {
            // Schema violations and mappings to unknown elements go back to the model as the tool result.
            return "the question JSON is invalid: " + parseError.getMessage() + " Use exactly the format getQuestions returns, including the \"type\" field.";
        }
        String imageError = checkImagesUnchanged(existing, updated);
        if (imageError != null) {
            return imageError;
        }
        updated.setId(existing.getId());
        // Grading metadata is invariant across a variant: the plan and the prompt both declare it, but a
        // replacement that changes points or scoring type still deserializes and still passes isValid(), and
        // QuizExerciseService.save recomputes the quiz maximum from the question points. Restore both from the
        // source question rather than trusting the model to have left them alone.
        updated.setPoints(existing.getPoints());
        updated.setScoringType(existing.getScoringType());
        keepInvalidMarks(existing, update, updated);
        if (!updated.isValid()) {
            return "the updated question is not valid (check: non-empty title/text, at least one correct multiple-choice option, "
                    + "consistent drag-and-drop/short-answer mappings, valid scoring type). Fix the question and try again.";
        }
        var replacements = new ArrayList<>(questions);
        replacements.set(index, updated);
        quiz.setQuizQuestions(replacements);
        return null;
    }

    @Tool(description = "Validate the variant quiz: overall validity and a per-question report. Fix all reported problems before you finish.")
    public String validateQuiz() {
        String stop = stopNotice();
        if (stop != null) {
            return stop;
        }
        try {
            QuizExercise quiz = quizExerciseRepository.findByIdWithQuestionsElseThrow(quizExerciseId);
            return renderValidationReport(quiz);
        }
        catch (Exception e) {
            return "Error: could not validate the quiz: " + e.getMessage();
        }
    }

    // returnDirect ends the internal tool loop immediately — no extra LLM round after the model finishes,
    // and the "budget exhausted, call finish" directive has a guaranteed exit.
    @Tool(returnDirect = true, description = "Signal that you are done with this round and provide a short summary of what you changed and verified.")
    public String finish(@ToolParam(description = "a short summary of the changes made in this round") String summary) {
        this.finishSummary = summary;
        return "Summary recorded. You are done with this round.";
    }

    /**
     * Serializes questions with the DECLARED {@code List<QuizQuestionFromEditorDTO>} type: {@code writeValueAsString}'s
     * erased runtime type makes Jackson skip the {@code @JsonTypeInfo} discriminator, so the emitted JSON
     * would lack exactly the {@code "type"} field {@link #updateQuestion} requires the model to echo back.
     */
    static String serializeQuestions(JsonMapper objectMapper, List<QuizQuestion> questions) {
        return objectMapper.writerWithDefaultPrettyPrinter().forType(new TypeReference<List<QuizQuestionFromEditorDTO>>() {
        }).writeValueAsString(questions.stream().map(QuizQuestionFromEditorDTO::of).toList());
    }

    /**
     * Renders the same per-question validity report the verifier uses, so the agent can self-check with
     * exactly the signal it will be gated on.
     */
    static String renderValidationReport(QuizExercise quiz) {
        StringBuilder report = new StringBuilder();
        List<QuizQuestion> questions = quiz.getQuizQuestions();
        for (int i = 0; i < questions.size(); i++) {
            QuizQuestion question = questions.get(i);
            report.append("Question ").append(i).append(" (").append(question.getClass().getSimpleName()).append(", \"").append(question.getTitle()).append("\"): ")
                    .append(question.isValid() ? "valid" : "INVALID").append('\n');
        }
        report.append(quiz.isValid() ? "The quiz is valid." : "The quiz is NOT valid overall (every question must be valid; title and duration must be set).");
        return report.toString();
    }

    /**
     * Enforces the image non-goal: the DnD background path must not change, and every drag item must keep the
     * picture path it was carried over with. An item may be dropped along with its picture, but a picture must
     * never be added, repointed, or moved to another item — the files belong to the source exercise.
     */
    private static String checkImagesUnchanged(QuizQuestion existing, QuizQuestion updated) {
        if (!(existing instanceof DragAndDropQuestion existingDnd) || !(updated instanceof DragAndDropQuestion updatedDnd)) {
            return null;
        }
        if (!Objects.equals(existingDnd.getBackgroundFilePath(), updatedDnd.getBackgroundFilePath())) {
            return "the background image path of a drag-and-drop question must not change (keep \"" + existingDnd.getBackgroundFilePath() + "\").";
        }
        Map<Long, String> existingPathsByItemId = picturePathsByItemId(existingDnd);
        for (DragItem updatedItem : updatedDnd.getDragItems() == null ? List.<DragItem>of() : updatedDnd.getDragItems()) {
            // Identity, not membership: a path that merely still EXISTS somewhere may have been moved to another
            // item or attached to a newly invented one. A retained item that drops its path to null is the same
            // kind of change — removal is only permitted together with the item itself.
            if (!Objects.equals(existingPathsByItemId.get(updatedItem.getId()), updatedItem.getPictureFilePath())) {
                return "each drag item must keep its own image path — images must not be added, changed, moved between items, or removed from an item you keep. "
                        + "Only text and mappings may be edited. Existing picture paths per drag item id: " + existingPathsByItemId;
            }
        }
        return null;
    }

    private static Map<Long, String> picturePathsByItemId(DragAndDropQuestion question) {
        if (question.getDragItems() == null) {
            return Map.of();
        }
        Map<Long, String> pathsByItemId = new HashMap<>();
        question.getDragItems().stream().filter(item -> item.getId() != null && item.getPictureFilePath() != null)
                .forEach(item -> pathsByItemId.put(item.getId(), item.getPictureFilePath()));
        return pathsByItemId;
    }

    /** The editor format has no "invalid" marks. Each part that stays keeps its mark, because an invalid part must not count towards the score of the variant. */
    private static void keepInvalidMarks(QuizQuestion existing, QuizQuestionFromEditorDTO update, QuizQuestion updated) {
        updated.setInvalid(existing.isInvalid());
        switch (update) {
            case MultipleChoiceQuestionFromEditorDTO multipleChoice ->
                keepInvalidMarks(((MultipleChoiceQuestion) existing).getAnswerOptions(), multipleChoice.answerOptions().stream().map(AnswerOptionFromEditorDTO::id),
                        ((MultipleChoiceQuestion) updated).getAnswerOptions(), AnswerOption::isInvalid, AnswerOption::setInvalid);
            case DragAndDropQuestionFromEditorDTO dragAndDrop -> {
                keepInvalidMarks(((DragAndDropQuestion) existing).getDropLocations(), dragAndDrop.dropLocations().stream().map(DropLocationFromEditorDTO::id),
                        ((DragAndDropQuestion) updated).getDropLocations(), DropLocation::isInvalid, DropLocation::setInvalid);
                keepInvalidMarks(((DragAndDropQuestion) existing).getDragItems(), dragAndDrop.dragItems().stream().map(DragItemFromEditorDTO::id),
                        ((DragAndDropQuestion) updated).getDragItems(), DragItem::isInvalid, DragItem::setInvalid);
            }
            case ShortAnswerQuestionFromEditorDTO shortAnswer -> {
                keepInvalidMarks(((ShortAnswerQuestion) existing).getSpots(), shortAnswer.spots().stream().map(ShortAnswerSpotFromEditorDTO::id),
                        ((ShortAnswerQuestion) updated).getSpots(), ShortAnswerSpot::isInvalid, ShortAnswerSpot::setInvalid);
                keepInvalidMarks(((ShortAnswerQuestion) existing).getSolutions(), shortAnswer.solutions().stream().map(ShortAnswerSolutionFromEditorDTO::id),
                        ((ShortAnswerQuestion) updated).getSolutions(), ShortAnswerSolution::isInvalid, ShortAnswerSolution::setInvalid);
            }
        }
    }

    /** Uses the ids that the update names, because a new part has none yet and can later get the id of a removed part. */
    private static <T extends DomainObject> void keepInvalidMarks(List<T> existing, Stream<Long> idsInUpdate, List<T> updated, Predicate<T> isInvalid,
            BiConsumer<T, Boolean> setInvalid) {
        Set<Long> invalidIds = existing.stream().filter(isInvalid).map(DomainObject::getId).collect(Collectors.toSet());
        Set<Long> keptInvalidIds = idsInUpdate.filter(invalidIds::contains).collect(Collectors.toSet());
        updated.stream().filter(part -> keptInvalidIds.contains(part.getId())).forEach(part -> setInvalid.accept(part, true));
    }

    /** Cancellation / tool-budget check every tool except finish short-circuits on; see {@link VariantRoundBudget}. */
    private String stopNotice() {
        return budget.stopNotice();
    }
}
