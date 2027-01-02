package de.tum.cit.aet.artemis.lecture.api;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.NonUniqueResultException;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureUnitSearchableEntityDTO;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitCitationDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitIngestedVersionsDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitTitleDTO;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitCompletionRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitProgressRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.videosource.service.VideoSourceResolverService;

/**
 * API for managing lecture units.
 */
@Conditional(LectureEnabled.class)
@Controller
@Lazy
public class LectureUnitRepositoryApi extends AbstractLectureApi {

    private final LectureUnitRepository lectureUnitRepository;

    private final LectureUnitCompletionRepository lectureUnitCompletionRepository;

    private final LectureUnitProgressRepository lectureUnitProgressRepository;

    private final VideoSourceResolverService videoSourceResolver;

    public LectureUnitRepositoryApi(LectureUnitRepository lectureUnitRepository, LectureUnitCompletionRepository lectureUnitCompletionRepository,
            LectureUnitProgressRepository lectureUnitProgressRepository, VideoSourceResolverService videoSourceResolver) {
        this.lectureUnitRepository = lectureUnitRepository;
        this.lectureUnitCompletionRepository = lectureUnitCompletionRepository;
        this.lectureUnitProgressRepository = lectureUnitProgressRepository;
        this.videoSourceResolver = videoSourceResolver;
    }

    /**
     * @param userId the user whose data is being exported
     * @return all private recording summaries for this user's personal data export
     */
    public List<LectureUnitProgressRowDTO> findPlaybackForExport(long userId) {
        return lectureUnitProgressRepository.findForUser(userId, null);
    }

    /**
     * Load each released recording once per student even when several competencies use it.
     *
     * @param studentIds learners in the current batch
     * @param unitIds    unchecked units in the batch
     * @return the fraction watched by student and unit, excluding obsolete recordings
     */
    public Map<Long, Map<Long, Double>> findVideoFractions(Set<Long> studentIds, Set<Long> unitIds) {
        if (studentIds.isEmpty() || unitIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> revisions = new HashMap<>();
        Map<Long, Map<Long, Double>> fractions = new HashMap<>();
        for (var entry : lectureUnitProgressRepository.findCoverage(studentIds, unitIds, ZonedDateTime.now(ZoneOffset.UTC))) {
            if (entry.mediaRevision().equals(revisions.computeIfAbsent(entry.unitId(), id -> videoSourceResolver.mediaRevision(entry.videoSource())))) {
                fractions.computeIfAbsent(entry.userId(), id -> new HashMap<>()).put(entry.unitId(), entry.fraction());
            }
        }
        return fractions;
    }

    /**
     * @param userId  owner of the learning path
     * @param unitIds unchecked units in the path
     * @return fully watched recordings that no longer need to be recommended
     */
    public Set<Long> findWatchedUnits(long userId, Set<Long> unitIds) {
        return findVideoFractions(Set.of(userId), unitIds).getOrDefault(userId, Map.of()).entrySet().stream().filter(row -> row.getValue() == 1.0).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    public void deletePlaybackByCourseId(long courseId) {
        lectureUnitProgressRepository.deletePlaybackByCourseId(courseId);
    }

    public Set<Long> findViewers(long unitId) {
        return lectureUnitProgressRepository.findViewers(unitId, new byte[0]);
    }

    public Set<User> findCompletedUsersForLectureUnit(LectureUnit lectureUnit) {
        return lectureUnitCompletionRepository.findCompletedUsersForLectureUnit(lectureUnit);
    }

    public Optional<LectureUnit> findByNameAndLectureTitleAndCourseIdWithCompetencies(String name, String lectureTitle, long courseId) throws NonUniqueResultException {
        return lectureUnitRepository.findByNameAndLectureTitleAndCourseIdWithCompetencies(name, lectureTitle, courseId);
    }

    /**
     * Checks which of the given ids is currently indexable, for the pass that removes index rows with no backing entity.
     *
     * @param entityIds the ids to check
     * @return the subset that is currently indexable
     */
    public Set<Long> findIndexableUnitIds(Collection<Long> entityIds) {
        return lectureUnitRepository.findIndexableUnitIds(entityIds);
    }

    /**
     * Walks the ids expected to be indexed, one page at a time, for the reconcile passes.
     *
     * @param afterId the id the previous page stopped at
     * @param limit   the page size
     * @return the next indexable lecture unit ids in ascending order
     */
    public List<Long> findIndexableUnitIdsAfter(long afterId, int limit) {
        return lectureUnitRepository.findIndexableUnitIdsAfter(afterId, PageRequest.ofSize(limit));
    }

    public LectureUnit findByIdElseThrow(long lectureUnitId) {
        return lectureUnitRepository.findByIdElseThrow(lectureUnitId);
    }

    public List<LectureUnit> findAllByIdsWithLecture(Collection<Long> ids) {
        return lectureUnitRepository.findAllByIdsWithLecture(ids);
    }

    public Optional<LectureUnit> findWithLectureById(long lectureUnitId) {
        return lectureUnitRepository.findWithLectureById(lectureUnitId);
    }

    public List<LectureUnitIngestedVersionsDTO> findIngestedVersionsByCourseId(long courseId) {
        return lectureUnitRepository.findIngestedVersionsByCourseId(courseId);
    }

    public LectureUnit save(LectureUnit lectureUnit) {
        return lectureUnitRepository.save(lectureUnit);
    }

    public List<CourseEntityIdDTO> findIndexableUnitIdCourseIdPairsForCourses(Collection<Long> courseIds) {
        return lectureUnitRepository.findIndexableUnitIdCourseIdPairsForCourses(courseIds);
    }

    public List<CourseEntityIdDTO> findUnitIdCourseIdPairsWithPdfAttachmentForCourses(Collection<Long> courseIds) {
        return lectureUnitRepository.findUnitIdCourseIdPairsWithPdfAttachmentForCourses(courseIds);
    }

    /**
     * @param ids items to label
     * @return unit labels and parent lecture ids
     */
    public List<LectureUnitTitleDTO> findUnitTitles(Collection<Long> ids) {
        return lectureUnitRepository.findUnitTitles(ids);
    }

    /**
     * @param ids cited lecture unit ids
     * @return labels and identifiers for the requested citations
     */
    public List<LectureUnitCitationDTO> findCitationMetadata(Collection<Long> ids) {
        return lectureUnitRepository.findCitationMetadata(ids);
    }

    /**
     * @param unitId item to index
     * @return current metadata if the item is indexable
     */
    public Optional<LectureUnitSearchableEntityDTO> findLectureUnitForIndex(long unitId) {
        return lectureUnitRepository.findLectureUnitForIndex(unitId);
    }
}
