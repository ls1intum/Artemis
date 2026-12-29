package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamWithIdAndCourseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupWithIdAndExamDTO;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseDetailsDTO(@JsonUnwrapped QuizExerciseWithoutQuestionsDTO quizExercise, List<QuizQuestionWithSolutionDTO> quizQuestions, Set<String> categories,
        Set<CompetencyExerciseLinkDTO> competencyLinks, List<GradingCriterionDTO> gradingCriteria, String channelName, Boolean testRunParticipationsExist, Boolean isEditable,
        Boolean canBeEvaluated, @Nullable ExerciseGroupWithIdAndExamDTO exerciseGroup) {

    /**
     * Converts a quiz exercise entity to the instructor-facing details DTO, without the name of its channel.
     *
     * @param quizExercise the quiz exercise entity
     * @return the corresponding quiz exercise details
     */
    public static QuizExerciseDetailsDTO of(QuizExercise quizExercise) {
        return of(quizExercise, (String) null);
    }

    /**
     * Converts a quiz exercise entity to the instructor-facing details DTO.
     *
     * @param quizExercise the quiz exercise entity
     * @param channelName  the name of the channel of the quiz, which is stored with the channel, or null if it is not reported
     * @return the corresponding quiz exercise details
     */
    public static QuizExerciseDetailsDTO of(QuizExercise quizExercise, @Nullable String channelName) {
        List<QuizQuestionWithSolutionDTO> questionDTOs = quizExercise.getQuizQuestions().stream().map(QuizQuestionWithSolutionDTO::of).toList();
        Set<String> categories = quizExercise.getCategories();
        Set<CompetencyExerciseLinkDTO> competencyExerciseLinkDTOs = null;
        if (Hibernate.isInitialized(quizExercise.getCompetencyLinks())) {
            competencyExerciseLinkDTOs = quizExercise.getCompetencyLinks().stream().map(CompetencyExerciseLinkDTO::of).collect(Collectors.toSet());
        }
        List<GradingCriterionDTO> gradingCriterionDTOs = null;
        if (Hibernate.isInitialized(quizExercise.getGradingCriteria())) {
            gradingCriterionDTOs = GradingCriterionDTO.ofAll(quizExercise.getGradingCriteria());
        }

        ExerciseGroupWithIdAndExamDTO exerciseGroup = null;
        if (quizExercise.isExamExercise()) {
            var group = quizExercise.getExerciseGroup();
            var exam = group.getExam();
            exerciseGroup = new ExerciseGroupWithIdAndExamDTO(group.getId(), new ExamWithIdAndCourseDTO(exam.getId(), new CourseWithIdDTO(exam.getCourse().getId())));
        }
        return new QuizExerciseDetailsDTO(QuizExerciseWithoutQuestionsDTO.of(quizExercise), questionDTOs, categories, competencyExerciseLinkDTOs, gradingCriterionDTOs, channelName,
                null, null, null, exerciseGroup);
    }

    /**
     * Creates the record written into the exercise details file of an archive or an export: the details without the ids of the grading
     * criteria and their instructions, which are rows of this instance and mean nothing in a file read back elsewhere. The question ids
     * stay, because the export names the image folders of the drag and drop questions after them.
     *
     * @param quizExercise the quiz exercise to export
     * @return the details of the quiz for the export
     */
    public static QuizExerciseDetailsDTO forExport(QuizExercise quizExercise) {
        QuizExerciseDetailsDTO dto = of(quizExercise);
        List<GradingCriterionDTO> gradingCriteria = dto.gradingCriteria == null ? null : dto.gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList();
        return new QuizExerciseDetailsDTO(dto.quizExercise, dto.quizQuestions, dto.categories, dto.competencyLinks, gradingCriteria, dto.channelName,
                dto.testRunParticipationsExist, dto.isEditable, dto.canBeEvaluated, dto.exerciseGroup);
    }

    public static QuizExerciseDetailsDTO of(QuizExercise quizExercise, Boolean isEditable) {
        QuizExerciseDetailsDTO dto = of(quizExercise);
        return new QuizExerciseDetailsDTO(dto.quizExercise, dto.quizQuestions, dto.categories, dto.competencyLinks, dto.gradingCriteria, dto.channelName,
                dto.testRunParticipationsExist, isEditable, null, dto.exerciseGroup);
    }

    /**
     * Converts a quiz exercise entity to the instructor-facing details DTO, including what the instructor may do with the quiz right now.
     *
     * @param quizExercise       the quiz exercise entity
     * @param channelName        the name of the channel of the quiz, or null if it has none
     * @param isEditable         whether the quiz can still be edited
     * @param effectiveQuizEnded whether the quiz is over; for an exam quiz this is the end of the exam of all students rather than a due date
     * @param canBeEvaluated     whether the quiz can be evaluated now, so the client only offers the action when the server accepts it
     * @param testRunsExist      whether instructors already took the quiz in a test run of the exam
     * @return the corresponding quiz exercise details
     */
    public static QuizExerciseDetailsDTO of(QuizExercise quizExercise, @Nullable String channelName, Boolean isEditable, boolean effectiveQuizEnded, boolean canBeEvaluated,
            boolean testRunsExist) {
        QuizExerciseDetailsDTO dto = of(quizExercise, channelName);
        return new QuizExerciseDetailsDTO(QuizExerciseWithoutQuestionsDTO.of(quizExercise, effectiveQuizEnded), dto.quizQuestions, dto.categories, dto.competencyLinks,
                dto.gradingCriteria, dto.channelName, testRunsExist ? true : null, isEditable, canBeEvaluated, dto.exerciseGroup);
    }
}

@JsonInclude(JsonInclude.Include.NON_EMPTY)
record CompetencyExerciseLinkDTO(double weight, boolean generatedByAi, CourseCompetencyDTO competency) {

    public static CompetencyExerciseLinkDTO of(CompetencyExerciseLink competencyExerciseLink) {
        return new CompetencyExerciseLinkDTO(competencyExerciseLink.getWeight(), competencyExerciseLink.isGeneratedByAi(),
                CourseCompetencyDTO.of(competencyExerciseLink.getCompetency()));
    }
}

@JsonInclude(JsonInclude.Include.NON_EMPTY)
record CourseCompetencyDTO(@JsonUnwrapped BaseCompetencyDTO baseCompetency, ZonedDateTime softDueDate, int masteryThreshold, boolean optional, boolean generatedByAi, String type) {

    public static CourseCompetencyDTO of(CourseCompetency courseCompetency) {
        String type = null;
        if (courseCompetency instanceof Competency) {
            type = "competency";
        }
        else if (courseCompetency instanceof Prerequisite) {
            type = "prerequisite";
        }
        return new CourseCompetencyDTO(BaseCompetencyDTO.of(courseCompetency), courseCompetency.getSoftDueDate(), courseCompetency.getMasteryThreshold(),
                courseCompetency.isOptional(), courseCompetency.isGeneratedByAi(), type);
    }
}

@JsonInclude(JsonInclude.Include.NON_EMPTY)
record BaseCompetencyDTO(Long id, String title, String description, CompetencyTaxonomy taxonomy) {

    public static BaseCompetencyDTO of(CourseCompetency courseCompetency) {
        return new BaseCompetencyDTO(courseCompetency.getId(), courseCompetency.getTitle(), courseCompetency.getDescription(), courseCompetency.getTaxonomy());
    }
}
