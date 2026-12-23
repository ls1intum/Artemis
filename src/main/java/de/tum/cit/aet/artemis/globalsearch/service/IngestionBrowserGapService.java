package de.tum.cit.aet.artemis.globalsearch.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.config.ArtemisConfigHelper;
import de.tum.cit.aet.artemis.core.dto.ContentTitleDTO;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateEnabled;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.MissingContentDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.MissingEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.repository.SearchMetadataRepository;
import de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageSetLoader.ExpectedSets;
import de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageSetLoader.PresentSets;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitTitleDTO;

/**
 * Names what one course is missing from the index: the entities the database expects but the index does not hold, and
 * the lecture units whose slide or transcript content was never ingested.
 * <p>
 * The coverage matrix reports these as counts. This turns the same counts into names, and it does so from the same
 * {@link IngestionCoverageSetLoader} sets, so a number in the matrix and the list behind it are two views of one
 * computation rather than two computations that ought to agree.
 * <p>
 * Titles are resolved only for the ids that are actually missing. A course is not loaded to name a gap in it.
 */
@Lazy
@Service
@Conditional(WeaviateEnabled.class)
public class IngestionBrowserGapService {

    /** The content kinds a lecture unit can be missing, matching the browser's content keys. */
    private static final String KIND_SLIDES = "slides";

    private static final String KIND_TRANSCRIPT = "transcript";

    private final SearchMetadataRepository metadataRepository;

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final ArtemisConfigHelper artemisConfigHelper = new ArtemisConfigHelper();

    private final Environment environment;

    public IngestionBrowserGapService(SearchMetadataRepository metadataRepository, Optional<LectureRepositoryApi> lectureRepositoryApi,
            Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi, Optional<ExamRepositoryApi> examRepositoryApi, Environment environment) {
        this.metadataRepository = metadataRepository;
        this.lectureRepositoryApi = lectureRepositoryApi;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
        this.examRepositoryApi = examRepositoryApi;
        this.environment = environment;
    }

    /**
     * The entities the database expects to be indexed for a course that the index does not hold, resolved to their
     * titles and sorted by type then id.
     * <p>
     *
     * @param courseId the course to inspect
     * @param expected what the database expects indexed, already loaded
     * @param present  what the index holds, already loaded
     * @return the missing entities, named
     */
    public List<MissingEntityDTO> missingEntities(long courseId, ExpectedSets expected, PresentSets present) {
        Map<String, Set<Long>> presentByType = present.metadataByCourse().getOrDefault(courseId, Map.of());

        List<MissingEntityDTO> missing = new ArrayList<>();
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.EXERCISE, expected.exercises().get(courseId), presentByType, metadataRepository::findExerciseTitles));
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.LECTURE, expected.lectures().get(courseId), presentByType,
                ids -> lectureRepositoryApi.map(api -> api.findLectureTitles(ids)).orElseGet(List::of)));
        missing.addAll(resolveLectureUnits(expected.lectureUnits().get(courseId), presentByType));
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.EXAM, expected.exams().get(courseId), presentByType,
                ids -> examRepositoryApi.map(api -> api.findExamTitles(ids)).orElseGet(List::of)));
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.FAQ, expected.faqs().get(courseId), presentByType, metadataRepository::findFaqTitles));
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.CHANNEL, expected.channels().get(courseId), presentByType, metadataRepository::findChannelTitles));
        // The course itself is always expected to be indexed as a single object.
        missing.addAll(resolve(SearchableEntitySchema.TypeValues.COURSE, Set.of(courseId), presentByType, metadataRepository::findCourseTitles));

        missing.sort(Comparator.comparing(MissingEntityDTO::type).thenComparingLong(MissingEntityDTO::entityId));
        return missing;
    }

    /**
     * The lecture units of a course that should have ingested content but do not: a PDF attachment with no slides
     * indexed, or a video source with no transcript indexed. Sorted by kind then unit id.
     * <p>
     * Empty when Iris is not enabled, and for a course outside the ingestion window. Without Iris nothing ingests lecture
     * content in the first place, and the ingestion path does not catch up on older courses, so reporting their units
     * with a PDF as gaps would describe content nobody is going to write rather than a problem to fix.
     *
     * @param courseId the course to inspect
     * @param expected what the database expects indexed, already loaded
     * @param present  what the index holds, already loaded
     * @return the per-unit content gaps, named
     */
    public List<MissingContentDTO> contentGaps(long courseId, ExpectedSets expected, PresentSets present) {
        if (!artemisConfigHelper.isIrisEnabled(environment) || !expected.requiresContent(courseId)) {
            return List.of();
        }
        Set<Long> missingSlides = difference(expected.pdfUnits().get(courseId), present.slides().get(courseId));
        Set<Long> missingTranscript = difference(expected.videoUnits().get(courseId), present.transcript().get(courseId));
        if (missingSlides.isEmpty() && missingTranscript.isEmpty()) {
            return List.of();
        }

        Set<Long> allMissingUnits = new HashSet<>(missingSlides);
        allMissingUnits.addAll(missingTranscript);
        Map<Long, LectureUnitTitleDTO> units = unitTitles(allMissingUnits);

        List<MissingContentDTO> gaps = new ArrayList<>();
        missingSlides.forEach(unitId -> gaps.add(new MissingContentDTO(unitId, unitName(units.get(unitId)), KIND_SLIDES)));
        missingTranscript.forEach(unitId -> gaps.add(new MissingContentDTO(unitId, unitName(units.get(unitId)), KIND_TRANSCRIPT)));

        gaps.sort(Comparator.comparing(MissingContentDTO::kind).thenComparingLong(MissingContentDTO::lectureUnitId));
        return gaps;
    }

    /**
     * Diffs one type's expected ids against what the index holds and names whatever is absent. The title lookup runs only
     * when something is missing, so a fully indexed type costs no query at all.
     */
    private List<MissingEntityDTO> resolve(String type, Set<Long> expectedIds, Map<String, Set<Long>> presentByType,
            Function<Collection<Long>, List<ContentTitleDTO>> titleLookup) {
        Set<Long> missingIds = difference(expectedIds, presentByType.get(type));
        if (missingIds.isEmpty()) {
            return List.of();
        }
        Map<Long, String> titles = new HashMap<>();
        for (var item : titleLookup.apply(missingIds)) {
            titles.put(item.id(), item.title());
        }
        return missingIds.stream().map(id -> new MissingEntityDTO(type, id, titles.get(id), null)).toList();
    }

    /**
     * Lecture units are resolved with their parent lecture as well as their name.
     * <p>
     * The browser draws its tree from lecture to unit, so a unit the index does not hold still needs to say which
     * lecture it sits under. Without that the only thing distinguishing it from content whose unit the database has
     * lost is an absence, and the browser would have to call a unit that still exists deleted.
     */
    private List<MissingEntityDTO> resolveLectureUnits(Set<Long> expectedIds, Map<String, Set<Long>> presentByType) {
        Set<Long> missingIds = difference(expectedIds, presentByType.get(SearchableEntitySchema.TypeValues.LECTURE_UNIT));
        if (missingIds.isEmpty()) {
            return List.of();
        }
        var units = unitTitles(missingIds);
        return missingIds.stream().map(id -> {
            var unit = units.get(id);
            return new MissingEntityDTO(SearchableEntitySchema.TypeValues.LECTURE_UNIT, id, unitName(unit), unit == null ? null : unit.lectureId());
        }).toList();
    }

    private Map<Long, LectureUnitTitleDTO> unitTitles(Collection<Long> ids) {
        return lectureUnitRepositoryApi.map(api -> api.findUnitTitles(ids)).orElseGet(List::of).stream().collect(Collectors.toMap(LectureUnitTitleDTO::id, Function.identity()));
    }

    private static @Nullable String unitName(@Nullable LectureUnitTitleDTO unit) {
        return unit == null ? null : unit.title();
    }

    /** Expected minus present, treating either side's absence as an empty set. */
    private static Set<Long> difference(Set<Long> expected, Set<Long> present) {
        if (expected == null || expected.isEmpty()) {
            return Set.of();
        }
        if (present == null || present.isEmpty()) {
            return Set.copyOf(expected);
        }
        return expected.stream().filter(id -> !present.contains(id)).collect(Collectors.toSet());
    }
}
