package de.tum.cit.aet.artemis.iris.api;

import java.util.List;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.dto.IrisCompetencyRecommendationDTO;
import de.tum.cit.aet.artemis.iris.service.IrisCompetencyGenerationService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.competency.PyrisCompetencyRecommendationDTO;

@Conditional(IrisEnabled.class)
@Controller
@Lazy
public class IrisCompetencyApi extends AbstractIrisApi {

    private final IrisCompetencyGenerationService irisCompetencyGenerationService;

    public IrisCompetencyApi(IrisCompetencyGenerationService irisCompetencyGenerationService) {
        this.irisCompetencyGenerationService = irisCompetencyGenerationService;
    }

    /**
     * Starts the generation of competency recommendations with Iris.
     *
     * @param user                the user who receives the recommendations
     * @param course              the course for which competencies are recommended
     * @param courseDescription   the description of the course
     * @param currentCompetencies the existing competencies, which Iris does not recommend again
     */
    public void executeCompetencyExtractionPipeline(User user, Course course, String courseDescription, List<IrisCompetencyRecommendationDTO> currentCompetencies) {
        // Description and taxonomy are optional in Artemis, but Pyris requires both. It only uses these competencies to avoid suggesting them again.
        var pyrisCompetencies = currentCompetencies.stream().map(competency -> new PyrisCompetencyRecommendationDTO(competency.title(),
                StringUtils.defaultIfEmpty(competency.description(), competency.title()), Objects.requireNonNullElse(competency.taxonomy(), CompetencyTaxonomy.UNDERSTAND)))
                .toList();
        irisCompetencyGenerationService.executeCompetencyExtractionPipeline(user, course, courseDescription, pyrisCompetencies);
    }
}
