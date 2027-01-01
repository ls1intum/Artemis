package de.tum.cit.aet.artemis.iris.service.pyris.dto.data;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

// The Pyris wire format calls the base64 image pdfFile. Accept the earlier Artemis spelling when reading existing data.
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PyrisImageMessageContentDTO(@JsonProperty("pdfFile") @JsonAlias("imageData") String imageData) implements PyrisMessageContentBaseDTO {
}
