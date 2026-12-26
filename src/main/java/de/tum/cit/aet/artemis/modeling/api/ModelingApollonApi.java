package de.tum.cit.aet.artemis.modeling.api;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.modeling.config.ModelingWithApollonEnabled;
import de.tum.cit.aet.artemis.modeling.service.apollon.ApollonConversionService;

/**
 * API for Apollon conversion operations.
 */
@Conditional(ModelingWithApollonEnabled.class)
@Controller
@Lazy
public class ModelingApollonApi extends AbstractModelingApi {

    private final ApollonConversionService apollonConversionService;

    public ModelingApollonApi(ApollonConversionService apollonConversionService) {
        this.apollonConversionService = apollonConversionService;
    }

    /**
     * Converts a modeling submission model to PDF.
     *
     * @param model the model JSON string to convert
     * @return an InputStream containing the PDF data
     * @throws IOException if the conversion fails
     */
    public InputStream convertModel(String model) throws IOException {
        return apollonConversionService.convertModel(model);
    }

    /**
     * Draws a modeling submission model as SVG.
     *
     * @param model the model JSON string to draw
     * @return the SVG document
     * @throws IOException if the conversion fails
     */
    public String convertModelToSvg(String model) throws IOException {
        return apollonConversionService.convertModelToSvg(model);
    }
}
