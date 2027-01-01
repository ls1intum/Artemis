package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.Set;

import de.tum.cit.aet.artemis.atlas.dto.LearningPathOwnerDTO;
import de.tum.cit.aet.artemis.atlas.dto.RecommendableCompetencyDTO;

/**
 * A learning path together with the competencies and prerequisites of its course, which make up the path.
 *
 * @param learningPath the learning path of one user
 * @param competencies the competencies and prerequisites of the course
 */
public record LearningPathWithCompetencies(LearningPathOwnerDTO learningPath, Set<RecommendableCompetencyDTO> competencies) {
}
