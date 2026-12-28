package de.tum.cit.aet.artemis.core.util;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Lets a test read a response into an entity whose declared type is abstract, for example an {@link Exercise}.
 * <p>
 * The entities themselves have no JSON annotations, because the server never sends or reads them. Only the tests know which subclass belongs to which name in a response.
 */
final class EntityTypeHints {

    private EntityTypeHints() {
    }

    static JsonMapper addTo(JsonMapper mapper) {
        return mapper.rebuild() //
                .addMixIn(Exercise.class, ExerciseTypes.class) //
                .addMixIn(Submission.class, SubmissionTypes.class) //
                .addMixIn(Participation.class, ParticipationTypes.class) //
                .addMixIn(LectureUnit.class, LectureUnitTypes.class) //
                .addMixIn(CourseCompetency.class, CourseCompetencyTypes.class) //
                .addMixIn(SubmissionPolicy.class, SubmissionPolicyTypes.class) //
                .addMixIn(QuizQuestion.class, QuizQuestionTypes.class) //
                .addMixIn(SubmittedAnswer.class, SubmittedAnswerTypes.class) //
                .build();
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type", visible = true)
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = ProgrammingExercise.class, name = "programming"), //
            @JsonSubTypes.Type(value = ModelingExercise.class, name = "modeling"), //
            @JsonSubTypes.Type(value = QuizExercise.class, name = "quiz"), //
            @JsonSubTypes.Type(value = TextExercise.class, name = "text"), //
            @JsonSubTypes.Type(value = FileUploadExercise.class, name = "file-upload") })
    private interface ExerciseTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "submissionExerciseType", visible = true)
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = ProgrammingSubmission.class, name = "programming"), //
            @JsonSubTypes.Type(value = ModelingSubmission.class, name = "modeling"), //
            @JsonSubTypes.Type(value = QuizSubmission.class, name = "quiz"), //
            @JsonSubTypes.Type(value = TextSubmission.class, name = "text"), //
            @JsonSubTypes.Type(value = FileUploadSubmission.class, name = "file-upload") })
    private interface SubmissionTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = StudentParticipation.class, name = "student"), //
            @JsonSubTypes.Type(value = ProgrammingExerciseStudentParticipation.class, name = "programming"), //
            @JsonSubTypes.Type(value = TemplateProgrammingExerciseParticipation.class, name = "template"), //
            @JsonSubTypes.Type(value = SolutionProgrammingExerciseParticipation.class, name = "solution"), //
            @JsonSubTypes.Type(value = ExampleParticipation.class, name = "example") })
    private interface ParticipationTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type", visible = true)
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = AttachmentVideoUnit.class, name = "attachment"), //
            @JsonSubTypes.Type(value = ExerciseUnit.class, name = "exercise"), //
            @JsonSubTypes.Type(value = TextUnit.class, name = "text"), //
            @JsonSubTypes.Type(value = OnlineUnit.class, name = "online") })
    private interface LectureUnitTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type", visible = true)
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = Competency.class, name = "competency"), //
            @JsonSubTypes.Type(value = Prerequisite.class, name = "prerequisite") })
    private interface CourseCompetencyTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = LockRepositoryPolicy.class, name = "lock_repository"), //
            @JsonSubTypes.Type(value = SubmissionPenaltyPolicy.class, name = "submission_penalty") })
    private interface SubmissionPolicyTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = MultipleChoiceQuestion.class, name = "multiple-choice"), //
            @JsonSubTypes.Type(value = DragAndDropQuestion.class, name = "drag-and-drop"), //
            @JsonSubTypes.Type(value = ShortAnswerQuestion.class, name = "short-answer") })
    private interface QuizQuestionTypes {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ //
            @JsonSubTypes.Type(value = MultipleChoiceSubmittedAnswer.class, name = "multiple-choice"), //
            @JsonSubTypes.Type(value = DragAndDropSubmittedAnswer.class, name = "drag-and-drop"), //
            @JsonSubTypes.Type(value = ShortAnswerSubmittedAnswer.class, name = "short-answer") })
    private interface SubmittedAnswerTypes {
    }
}
