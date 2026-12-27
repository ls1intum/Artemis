package de.tum.cit.aet.artemis.admin.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.regex.Pattern;

import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.TransformedResource;

import de.tum.cit.aet.artemis.admin.service.ExerciseStatementStylesheetService;

/** Serves a coherent snapshot of the editable stylesheet, revalidating it by content even for edits within one second. */
@Configuration(proxyBeanMethods = false)
@Profile(PROFILE_CORE)
@Lazy
public class ExerciseStatementStylesheetResourceConfiguration {

    /** Registers the public handler at startup. The first request obtains the stylesheet service and its distributed lock. */
    @Bean
    static WebMvcConfigurer exerciseStatementStylesheetMapping(ObjectProvider<ExerciseStatementStylesheetService> stylesheetService) {
        return new WebMvcConfigurer() {

            @Override
            public void addResourceHandlers(ResourceHandlerRegistry registry) {
                // The constrained segment matches this file alone and lets Spring resolve its name relative to public/.
                String pattern = "/public/{file:" + Pattern.quote(ExerciseStatementStylesheetService.FILENAME) + "}";
                registry.addResourceHandler(pattern).addResourceLocations("classpath:/public/").setCacheControl(CacheControl.noCache()).setUseLastModified(false)
                        .setEtagGenerator(resource -> DigestUtils.sha256Hex(((TransformedResource) resource).getByteArray())).resourceChain(false)
                        .addTransformer((request, packaged, chain) -> new TransformedResource(packaged, stylesheetService.getObject().readPublicStylesheet()));
            }
        };
    }
}
