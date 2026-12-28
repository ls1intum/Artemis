package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Bonus;
import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;

/**
 * DTO returned by the bonus endpoints.
 * <p>
 * Mirrors the previous {@link Bonus} entity wire shape: the weight, the bonus strategy of the {@code bonusToGradingScale}, and
 * the two grading scales. The {@code bonusToGradingScale} never carries its grade steps (matching the previous response filtering),
 * while the {@code sourceGradingScale} carries them only when requested via {@code includeSourceGradeSteps}.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record BonusResponseDTO(Long id, double weight, BonusStrategy bonusStrategy, GradingScaleForBonusDTO sourceGradingScale, GradingScaleForBonusDTO bonusToGradingScale) {

    /**
     * Creates a {@link BonusResponseDTO} from a {@link Bonus} entity.
     *
     * @param bonus                   the bonus entity to convert
     * @param includeSourceGradeSteps whether the grade steps of the source grading scale should be serialized
     * @return a DTO representation of the bonus
     */
    public static BonusResponseDTO of(@NonNull Bonus bonus, boolean includeSourceGradeSteps) {

        GradingScaleForBonusDTO source = bonus.getSourceGradingScale() == null ? null : GradingScaleForBonusDTO.of(bonus.getSourceGradingScale(), includeSourceGradeSteps);
        GradingScaleForBonusDTO bonusTo = bonus.getBonusToGradingScale() == null ? null : GradingScaleForBonusDTO.of(bonus.getBonusToGradingScale(), false);

        return new BonusResponseDTO(bonus.getId(), bonus.getWeight(), bonusTo == null ? null : bonusTo.bonusStrategy(), source, bonusTo);
    }

    /**
     * Returns a copy of this DTO that does not carry the source grading scale.
     *
     * @return the DTO without source grading scale details
     */
    public BonusResponseDTO withoutSourceGradingScale() {
        return new BonusResponseDTO(id, weight, bonusStrategy, null, bonusToGradingScale);
    }
}
