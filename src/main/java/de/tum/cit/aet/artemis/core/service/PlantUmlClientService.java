package de.tum.cit.aet.artemis.core.service;

import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import de.tum.cit.aet.artemis.core.config.CoreOrHyperionWorkerEnabled;

/** Calls the private PlantUML service shared by the core server and the generation worker. */
@Lazy
@Service
@Conditional(CoreOrHyperionWorkerEnabled.class)
public class PlantUmlClientService {

    private static final int MAX_SOURCE_LENGTH = 10_000;

    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;

    private static final MediaType SVG = MediaType.parseMediaType("image/svg+xml");

    private final RestClient client;

    private record DiagramRequest(String source, boolean dark) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ValidationResponse(@Nullable Boolean valid) {
    }

    public PlantUmlClientService(@Qualifier("plantUmlRestClient") RestClient client) {
        this.client = client;
    }

    /**
     * Checks a diagram's syntax. Transport and protocol failures propagate so callers can retry.
     *
     * @param source the PlantUML source
     * @return whether the diagram is valid
     */
    public boolean isValid(String source) {
        if (!StringUtils.hasText(source) || source.length() > MAX_SOURCE_LENGTH) {
            return false;
        }
        var result = client.post().uri("/validate").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(new DiagramRequest(source, false)).retrieve()
                .onStatus(status -> status.value() != 200, (_, response) -> {
                    throw new RestClientException("PlantUML validation returned HTTP " + response.getStatusCode().value());
                }).body(ValidationResponse.class);
        if (result == null || result.valid() == null) {
            throw new RestClientException("PlantUML validation response is missing its verdict");
        }
        return result.valid();
    }

    /**
     * Renders the diagram, including any syntax-error image produced by PlantUML.
     *
     * @param source the PlantUML source
     * @param dark   whether to apply the dark theme
     * @return the UTF-8 SVG image
     */
    public String renderSvg(String source, boolean dark) {
        return new String(render("/render/svg", SVG, source, dark), StandardCharsets.UTF_8);
    }

    /**
     * Renders the diagram, including any syntax-error image produced by PlantUML.
     *
     * @param source the PlantUML source
     * @param dark   whether to apply the dark theme
     * @return the PNG image
     */
    public byte[] renderPng(String source, boolean dark) {
        return render("/render/png", MediaType.IMAGE_PNG, source, dark);
    }

    private byte[] render(String path, MediaType format, String source, boolean dark) {
        if (!StringUtils.hasText(source)) {
            throw new IllegalArgumentException("The plantUml input cannot be empty"); // NOSONAR - input validation
        }
        if (source.length() > MAX_SOURCE_LENGTH) {
            throw new IllegalArgumentException("Cannot parse plantUml input longer than 10.000 characters"); // NOSONAR - input validation
        }
        return client.post().uri(path).contentType(MediaType.APPLICATION_JSON).accept(format).body(new DiagramRequest(source, dark)).exchange((_, response) -> {
            var status = response.getStatusCode();
            if (!(status.equals(HttpStatus.OK) || status.equals(HttpStatus.UNPROCESSABLE_CONTENT)) || !format.equalsTypeAndSubtype(response.getHeaders().getContentType())) {
                throw new RestClientException("PlantUML renderer returned HTTP " + status.value() + " without the expected image");
            }
            byte[] image = response.getBody().readNBytes(MAX_IMAGE_BYTES + 1);
            if (image.length == 0 || image.length > MAX_IMAGE_BYTES) {
                throw new RestClientException("PlantUML renderer returned an empty or oversized image");
            }
            return image;
        });
    }
}
