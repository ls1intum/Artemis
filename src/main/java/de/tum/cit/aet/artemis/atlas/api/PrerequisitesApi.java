package de.tum.cit.aet.artemis.atlas.api;

import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.repository.PrerequisiteRepository;
import de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteDTO;

@Controller
@Conditional(AtlasEnabled.class)
@Lazy
public class PrerequisitesApi extends AbstractAtlasApi {

    private final PrerequisiteRepository prerequisiteRepository;

    public PrerequisitesApi(PrerequisiteRepository prerequisiteRepository) {
        this.prerequisiteRepository = prerequisiteRepository;
    }

    public long countByCourseId(long courseId) {
        return prerequisiteRepository.countByCourseId(courseId);
    }

    public void deleteAllByCourseId(long courseId) {
        prerequisiteRepository.deleteAllByCourseId(courseId);
    }

    public Set<CoursePrerequisiteDTO> findSummariesByCourseId(long courseId) {
        return prerequisiteRepository.findSummariesByCourseId(courseId);
    }
}
