package de.tum.cit.aet.artemis.iris.service.pyris.dto.chat;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionSettingsDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisCourseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisLectureDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisMessageDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisSubmissionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisTextExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisUserDTO;

/**
 * Everything Pyris needs for one chat run.
 *
 * @param answeredOffer              the offer the latest message answers, by click or text, or null if it answers none
 * @param solutionChoice             the button the student clicked on that offer, or null for a typed message
 * @param explainsSolution           whether the latest message follows the request to summarize the solution in the student's own words
 * @param solutionChoiceEnabled      whether Pyris may offer and execute the solution workflow for this run
 * @param solutionArm                the group of the study while the workflow is enabled: OFFER lets the student choose the solution, CONTROL refuses with the same reasoning
 * @param deliveredSolutionMessageId the answer that delivered the solution, for the run after a push that checks whether the push applied it
 * @param fallbackEvent              the legacy event that run handles instead when the push did not apply the solution, so that one push starts one run
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PyrisChatPipelineExecutionDTO(IrisChatMode chatMode, List<PyrisMessageDTO> chatHistory, PyrisPipelineExecutionSettingsDTO settings, @Nullable String sessionTitle,
        PyrisUserDTO user, @Nullable String customInstructions, PyrisCourseDTO course, @Nullable PyrisProgrammingExerciseDTO programmingExercise,
        @Nullable PyrisTextExerciseDTO textExercise, @Nullable PyrisLectureDTO lecture, @Nullable Long lectureUnitId, @Nullable PyrisSubmissionDTO programmingExerciseSubmission,
        @Nullable String textExerciseSubmission, @Nullable List<IrisMessageContextDTO> context, @Nullable IrisSolutionOfferDTO answeredOffer,
        @Nullable IrisSolutionChoice solutionChoice, boolean explainsSolution, boolean solutionChoiceEnabled, @Nullable IrisSolutionGroup solutionArm,
        @Nullable Long deliveredSolutionMessageId, @Nullable String fallbackEvent) {
}
