package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record OnlineUnitDTO(Long id, String name, ZonedDateTime releaseDate, @Size(max = 1000) String description, @Size(max = 2048) String source,
        Set<CompetencyLinkDTO> competencyLinks, @JsonProperty("type") @Schema(allowableValues = "online") String type) implements LectureUnitDTO {

    public OnlineUnitDTO {
        type = "online";
    }

    public static OnlineUnitDTO of(OnlineUnit onlineUnit) {
        return new OnlineUnitDTO(onlineUnit.getId(), onlineUnit.getName(), onlineUnit.getReleaseDate(), onlineUnit.getDescription(), onlineUnit.getSource(),
                onlineUnit.getCompetencyLinks().stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet()), onlineUnit.getType());
    }
}
