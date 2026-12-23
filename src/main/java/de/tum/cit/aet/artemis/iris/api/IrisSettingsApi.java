package de.tum.cit.aet.artemis.iris.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.dto.IrisCourseSettingsWithRateLimitDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisChatExportRowDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisChatSessionExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisMessageExportDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisCourseSettingsRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisProactiveEpisodeRepository;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;

@Conditional(IrisEnabled.class)
@Controller
@Lazy
public class IrisSettingsApi extends AbstractIrisApi {

    private final IrisSettingsService irisSettingsService;

    private final IrisCourseSettingsRepository irisCourseSettingsRepository;

    private final IrisChatSessionRepository irisChatSessionRepository;

    private final IrisProactiveEpisodeRepository irisProactiveEpisodeRepository;

    public IrisSettingsApi(IrisSettingsService irisSettingsService, IrisCourseSettingsRepository irisCourseSettingsRepository, IrisChatSessionRepository irisChatSessionRepository,
            IrisProactiveEpisodeRepository irisProactiveEpisodeRepository) {
        this.irisSettingsService = irisSettingsService;
        this.irisCourseSettingsRepository = irisCourseSettingsRepository;
        this.irisChatSessionRepository = irisChatSessionRepository;
        this.irisProactiveEpisodeRepository = irisProactiveEpisodeRepository;
    }

    public IrisCourseSettingsWithRateLimitDTO getSettingsForCourse(long courseId) {
        return irisSettingsService.getCourseSettingsWithRateLimit(courseId);
    }

    /**
     * Keeps only the course IDs whose Iris course settings are enabled; a course without a settings row counts as enabled.
     *
     * @param courseIds the course IDs to filter
     * @return the subset whose Iris settings are enabled
     */
    public List<Long> filterCourseIdsWithIrisEnabled(Collection<Long> courseIds) {
        return irisSettingsService.filterCourseIdsWithIrisEnabled(courseIds);
    }

    public boolean isIrisEnabledForCourse(long courseId) {
        return irisSettingsService.isEnabledForCourse(courseId);
    }

    /**
     * Deletes the Iris course settings for a given course.
     *
     * @param courseId the ID of the course
     */
    public void deleteCourseSettings(long courseId) {
        irisCourseSettingsRepository.deleteByCourseId(courseId);
    }

    /**
     * Deletes all Iris course chat sessions for a given course.
     *
     * @param courseId the ID of the course
     */
    public void deleteCourseChatSessions(long courseId) {
        irisChatSessionRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Deletes the proactive struggle episodes of a course's own exercises.
     *
     * <p>
     * Separate from the chat sessions because an episode is not one: it is registered when a struggle trigger is
     * accepted, outlives the session it was decided in, and is keyed on the exercise rather than the session. A
     * student-data reset preserves the course's exercises, so nothing else would remove these rows.
     *
     * <p>
     * The scope is the delete query's, see {@code IrisProactiveEpisodeRepository#deleteAllByCourseId}.
     *
     * @param courseId the ID of the course
     * @return number of episodes deleted
     */
    public int deleteCourseProactiveEpisodes(long courseId) {
        return irisProactiveEpisodeRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Counts the number of Iris course chat sessions for a given course.
     *
     * @param courseId the ID of the course
     * @return the number of chat sessions in the course
     */
    public long countCourseChatSessionsByCourseId(long courseId) {
        return irisChatSessionRepository.countByCourseId(courseId);
    }

    /**
     * Finds all Iris course chat sessions with messages for export.
     *
     * @param courseId the ID of the course
     * @return list of chat session export DTOs with messages, sorted by creation date
     */
    public List<IrisChatSessionExportDTO> findCourseChatSessionsForExport(long courseId) {
        var sessions = irisChatSessionRepository.findChatRowsForCourseExport(courseId).stream()
                .collect(Collectors.groupingBy(IrisChatExportRowDTO::sessionId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        return sessions.values().stream().map(this::convertToExportDTO).toList();
    }

    private IrisChatSessionExportDTO convertToExportDTO(List<IrisChatExportRowDTO> sessionRows) {
        var session = sessionRows.getFirst();
        var messages = sessionRows.stream().filter(row -> row.messageId() != null)
                .collect(Collectors.groupingBy(IrisChatExportRowDTO::messageId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        return new IrisChatSessionExportDTO(session.sessionId(), session.userId(), session.creationDate(), messages.values().stream().map(this::exportMessage).toList());
    }

    private IrisMessageExportDTO exportMessage(List<IrisChatExportRowDTO> parts) {
        var message = parts.getFirst();
        // An absent content list exports as null. A list containing only empty parts exports as an empty string.
        String content = message.partId() == null ? null
                : parts.stream().map(IrisChatExportRowDTO::content).filter(text -> text != null && !text.isEmpty()).collect(Collectors.joining("\n"));
        return new IrisMessageExportDTO(message.messageId(), message.sentAt(), message.sender() == null ? null : message.sender().name(), content, message.helpful());
    }
}
