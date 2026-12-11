package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class PlantUmlService {

    private final PlantUmlClientService client;

    public PlantUmlService(PlantUmlClientService client) {
        this.client = client;
    }

    /**
     * Generates a PNG diagram, cached per node by source and theme (see BlobCacheConfiguration).
     *
     * @param plantUml     PlantUML source
     * @param useDarkTheme whether the dark theme should be used
     * @return the generated PNG
     */
    @Cacheable(value = "plantUmlPng", unless = "#result == null || #result.length == 0")
    public byte[] generatePng(String plantUml, boolean useDarkTheme) {
        return client.renderPng(plantUml, useDarkTheme);
    }

    /**
     * Generates an SVG diagram, cached per node by source and theme.
     *
     * @param plantUml     PlantUML source
     * @param useDarkTheme whether the dark theme should be used
     * @return the generated SVG
     */
    @Cacheable(value = "plantUmlSvg", unless = "#result == null || #result.isEmpty() || #result.contains('Syntax Error') || #result.contains('Cannot load')")
    public String generateSvg(String plantUml, boolean useDarkTheme) {
        return client.renderSvg(plantUml, useDarkTheme);
    }
}
