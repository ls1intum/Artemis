package de.tum.cit.aet.artemis.fileupload.dto;

import java.time.ZonedDateTime;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing a participation in a file upload exercise.
 *
 * @param id                    the ID of the participation
 * @param initializationState   the initialization state of the participation (e.g. INITIALIZED, FINISHED)
 * @param initializationDate    the date and time when the participation was initialized
 * @param individualDueDate     the individual due date (if extended for this participation)
 * @param presentationScore     the score for presentation (if applicable)
 * @param type                  the participation type (e.g. student, programming)
 * @param testRun               whether the participation is a test run (for instructors/tutors)
 * @param participantName       the name of the participant (user or team)
 * @param participantIdentifier the identifier of the participant (login or team short name)
 * @param isOwner               whether the current user owns this participation
 * @param exercise              the exercise context of this participation
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadParticipationDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable InitializationState initializationState,
        @Nullable ZonedDateTime initializationDate, @Nullable ZonedDateTime individualDueDate, @Nullable Double presentationScore,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String type, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean testRun, @Nullable String participantName,
        @Nullable String participantIdentifier, @Nullable Boolean isOwner, @Nullable FileUploadExerciseContextDTO exercise) {

    /**
     * Maps a participation with explicit participant identity visibility.
     *
     * @param participation       the participation entity to map, can be null
     * @param includeExercise     whether to include the exercise details
     * @param isOwner             whether the current user owns the participation
     * @param isAtLeastTutor      whether the current user has at least tutor privileges
     * @param isAtLeastEditor     whether the current user has at least editor privileges
     * @param isAtLeastInstructor whether the current user has at least instructor privileges
     * @param includeParticipant  whether to include participant names and identifiers
     * @return the mapped DTO, or null if the input was null
     */
    static @Nullable FileUploadParticipationDTO of(@Nullable Participation participation, boolean includeExercise, @Nullable Boolean isOwner, @Nullable Boolean isAtLeastTutor,
            @Nullable Boolean isAtLeastEditor, @Nullable Boolean isAtLeastInstructor, boolean includeParticipant) {
        if (participation == null) {
            return null;
        }

        Double presentationScore = null;
        String participantName = null;
        String participantIdentifier = null;
        if (participation instanceof StudentParticipation studentParticipation) {
            presentationScore = studentParticipation.getPresentationScore();
            if (includeParticipant) {
                participantName = studentParticipation.getParticipantName();
                participantIdentifier = studentParticipation.getParticipantIdentifier();
            }
        }

        FileUploadExerciseContextDTO exerciseDTO = null;
        Exercise exercise = participation.getExercise();
        if (includeExercise && exercise instanceof FileUploadExercise fileUploadExercise && Hibernate.isInitialized(fileUploadExercise)) {
            exerciseDTO = FileUploadExerciseContextDTO.of(fileUploadExercise, true, isAtLeastTutor, isAtLeastEditor, isAtLeastInstructor);
        }

        return new FileUploadParticipationDTO(participation.getId(), participation.getInitializationState(), participation.getInitializationDate(),
                participation.getIndividualDueDate(), presentationScore, participation.getType(), participation.isTestRun(), participantName, participantIdentifier, isOwner,
                exerciseDTO);
    }

    /**
     * Maps a participation that was read as a projection.
     *
     * @param participation      the participation
     * @param includeParticipant whether to include participant names and identifiers
     * @param isOwner            whether the current user owns the participation, null if the response does not report it
     * @param exercise           the exercise, null if the response does not report it
     * @return the participation
     */
    static FileUploadParticipationDTO of(ParticipationRowDTO participation, boolean includeParticipant, @Nullable Boolean isOwner,
            @Nullable FileUploadExerciseContextDTO exercise) {
        return new FileUploadParticipationDTO(participation.id(), participation.initializationState(), participation.initializationDate(), participation.individualDueDate(),
                participation.presentationScore(), participation.type(), participation.testRun(), includeParticipant ? participation.participantName() : null,
                includeParticipant ? participation.participantIdentifier() : null, isOwner, exercise);
    }
}
