package de.tum.cit.aet.artemis.iris.service;

import static de.tum.cit.aet.artemis.iris.web.IrisWebsocketTopics.COMPETENCY_GENERATION;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.dto.IrisCompetencyGenerationStatusDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisJobService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisPipelineService;
import de.tum.cit.aet.artemis.iris.service.pyris.client.PyrisHttpClient;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.competency.PyrisCompetencyExtractionPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.competency.PyrisCompetencyRecommendationDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.competency.PyrisCompetencyStatusUpdateDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.job.CompetencyExtractionJob;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisWebsocketService;

/**
 * Service to handle the Competency generation subsystem of Iris.
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisCompetencyGenerationService {

    private final PyrisPipelineService pyrisPipelineService;

    private final UserAiPreferenceService userAiPreferenceService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final CourseRepository courseRepository;

    private final IrisWebsocketService websocketService;

    private final PyrisJobService pyrisJobService;

    private final UserRepository userRepository;

    private final IrisSettingsService irisSettingsService;

    public IrisCompetencyGenerationService(PyrisPipelineService pyrisPipelineService, LLMTokenUsageService llmTokenUsageService, CourseRepository courseRepository,
            IrisWebsocketService websocketService, PyrisJobService pyrisJobService, UserRepository userRepository, IrisSettingsService irisSettingsService,
            UserAiPreferenceService userAiPreferenceService) {
        this.pyrisPipelineService = pyrisPipelineService;
        this.userAiPreferenceService = userAiPreferenceService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.courseRepository = courseRepository;
        this.websocketService = websocketService;
        this.pyrisJobService = pyrisJobService;
        this.userRepository = userRepository;
        this.irisSettingsService = irisSettingsService;
    }

    /**
     * Executes the competency extraction pipeline on Pyris for a given course, user and course description
     *
     * @param user                the user for which the pipeline should be executed
     * @param course              the course for which the pipeline should be executed
     * @param courseDescription   the description of the course
     * @param currentCompetencies the current competencies of the course (to avoid re-extraction)
     */
    public void executeCompetencyExtractionPipeline(User user, Course course, String courseDescription, List<PyrisCompetencyRecommendationDTO> currentCompetencies) {
        var settings = irisSettingsService.getSettingsForCourse(course);
        if (!settings.enabled()) {
            throw new ConflictException("Competency extraction is disabled for this course", "Iris", "irisDisabled");
        }

        // @formatter:off
        boolean started = pyrisPipelineService.executePipeline(
                "competency-extraction",
                userAiPreferenceService.findDecision(user.getId()),
                settings.variant().jsonValue(),
                settings.supportLevel().jsonValue(),
                pyrisJobService.addJob(runId -> new CompetencyExtractionJob(runId, course.getId(), user.getId())),
                executionDto -> new PyrisCompetencyExtractionPipelineExecutionDTO(executionDto, courseDescription, currentCompetencies, List.of(CompetencyTaxonomy.values()), 5),
                PyrisHttpClient::runCompetencyExtraction,
                (runId, runState, error) -> websocketService.send(user.getLogin(), COMPETENCY_GENERATION.at(course.getId()),
                        new IrisCompetencyGenerationStatusDTO(runState, error, null))
        );
        // @formatter:on
        if (!started) {
            // The client subscribes to the topic only after this request succeeded, so it does not receive the failure sent there
            throw new InternalServerErrorAlertException("The competency generation could not be started", "Iris", "competencyGenerationFailed");
        }
    }

    /**
     * Takes a status update from Pyris containing a new competency extraction result and sends it to the client via websocket
     *
     * @param job          Job related to the status update
     * @param statusUpdate the status update containing the new competency recommendations
     * @return the same job that was passed in
     */
    public CompetencyExtractionJob handleStatusUpdate(CompetencyExtractionJob job, PyrisCompetencyStatusUpdateDTO statusUpdate) {
        Course course = courseRepository.findByIdForUpdateElseThrow(job.courseId());
        if (statusUpdate.tokens() != null && !statusUpdate.tokens().isEmpty()) {
            llmTokenUsageService.saveLLMTokenUsage(statusUpdate.tokens(), LLMServiceType.IRIS, builder -> builder.withCourse(course.getId()).withUser(job.userId()));
        }

        var user = userRepository.findById(job.userId()).orElseThrow();
        websocketService.send(user.getLogin(), COMPETENCY_GENERATION.at(job.courseId()), IrisCompetencyGenerationStatusDTO.of(statusUpdate));

        return job;
    }

}
