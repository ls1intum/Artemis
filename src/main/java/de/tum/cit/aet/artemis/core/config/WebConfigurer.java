package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static java.net.URLDecoder.decode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterRegistration;
import jakarta.servlet.ServletContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.MimeMappings;
import org.springframework.boot.web.server.WebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.util.CollectionUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopesInterceptor;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolsInterceptor;
import de.tum.cit.aet.artemis.core.security.filter.CachingHttpHeadersFilter;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsageInterceptor;

/**
 * Configuration of web application with Servlet 3.0 APIs.
 */
@Profile(PROFILE_CORE)
@Configuration
@Lazy
public class WebConfigurer implements ServletContextInitializer, WebServerFactoryCustomizer<WebServerFactory>, WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebConfigurer.class);

    private final Environment env;

    private final ArtemisProperties jHipsterProperties;

    private final ToolsInterceptor toolsInterceptor;

    private final LegacyApiPathDeprecationInterceptor legacyApiPathDeprecationInterceptor;

    private final FeatureUsageInterceptor featureUsageInterceptor;

    public WebConfigurer(Environment env, ArtemisProperties jHipsterProperties, ToolsInterceptor toolsInterceptor,
            LegacyApiPathDeprecationInterceptor legacyApiPathDeprecationInterceptor, FeatureUsageInterceptor featureUsageInterceptor) {
        this.env = env;
        this.jHipsterProperties = jHipsterProperties;
        this.toolsInterceptor = toolsInterceptor;
        this.legacyApiPathDeprecationInterceptor = legacyApiPathDeprecationInterceptor;
        this.featureUsageInterceptor = featureUsageInterceptor;
    }

    @Override
    public void onStartup(ServletContext servletContext) {
        if (env.getActiveProfiles().length != 0) {
            log.debug("Web application configuration, using profiles: {}", (Object[]) env.getActiveProfiles());
        }
        setCachingHttpHeaders(servletContext);
        log.debug("Web application fully configured");
    }

    /**
     * Customize the Servlet engine: Mime types, the document root, the cache.
     */
    @Override
    public void customize(WebServerFactory server) {
        setMimeMappings(server);
        // When running in an IDE or with ./gradlew bootRun, set location of the static web assets.
        setLocationForStaticAssets(server);
    }

    private void setCachingHttpHeaders(ServletContext server) {
        FilterRegistration.Dynamic cachingHttpHeadersFilter = server.addFilter("cachingHttpHeadersFilter", new CachingHttpHeadersFilter(jHipsterProperties));
        EnumSet<DispatcherType> dispatcherTypes = EnumSet.of(DispatcherType.REQUEST, DispatcherType.FORWARD, DispatcherType.ASYNC);
        cachingHttpHeadersFilter.addMappingForUrlPatterns(dispatcherTypes, true, "*.js", "*.css", "/i18n/*");
        cachingHttpHeadersFilter.setAsyncSupported(true);
    }

    private void setMimeMappings(WebServerFactory server) {
        if (server instanceof ConfigurableServletWebServerFactory servletWebServer) {
            MimeMappings mappings = new MimeMappings(MimeMappings.DEFAULT);
            // IE issue, see https://github.com/jhipster/generator-jhipster/pull/711
            mappings.add("html", MediaType.TEXT_HTML_VALUE + ";charset=" + StandardCharsets.UTF_8.name().toLowerCase(Locale.ROOT));
            // CloudFoundry issue, see https://github.com/cloudfoundry/gorouter/issues/64
            mappings.add("json", MediaType.TEXT_HTML_VALUE + ";charset=" + StandardCharsets.UTF_8.name().toLowerCase(Locale.ROOT));
            servletWebServer.setMimeMappings(mappings);
        }
    }

    private void setLocationForStaticAssets(WebServerFactory server) {
        if (server instanceof ConfigurableServletWebServerFactory servletWebServer) {
            String prefixPath = resolvePathPrefix();
            boolean isWindows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
            String INVALID_PREFIX_ON_WINDOWS = "/";
            boolean isInvalidPrefixOnWindows = prefixPath.startsWith(INVALID_PREFIX_ON_WINDOWS);
            if (isWindows && isInvalidPrefixOnWindows) {
                prefixPath = prefixPath.substring(INVALID_PREFIX_ON_WINDOWS.length());
            }
            Path root = Path.of(prefixPath + "build/resources/main/static/");
            if (Files.exists(root) && Files.isDirectory(root)) {
                servletWebServer.setDocumentRoot(root.toFile());
            }
        }
    }

    /**
     * Resolve path prefix to static resources.
     */
    private String resolvePathPrefix() {
        String fullExecutablePath = decode(this.getClass().getResource("").getPath(), StandardCharsets.UTF_8);
        String rootPath = Path.of(".").toUri().normalize().getPath();
        String extractedPath = fullExecutablePath.replace(rootPath, "");
        int extractionEndIndex = extractedPath.indexOf("build/");
        if (extractionEndIndex <= 0) {
            return "";
        }
        return extractedPath.substring(0, extractionEndIndex);
    }

    /**
     * @return register the cors filter bean
     */
    @Bean
    public CorsFilter corsFilter() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Interactive slides run in a sandboxed frame with an opaque origin, so every request of the slides, including the scripts and fonts they load, is a cross origin request
        // that carries the origin "null". Their files are public to whoever holds the token in the path and are fetched without credentials, so any origin may read them.
        // This has to be registered first: the source answers with the first matching pattern, and the deployment's own configuration matches all of /api/**.
        CorsConfiguration interactiveSlidesConfig = new CorsConfiguration();
        interactiveSlidesConfig.setAllowedOrigins(List.of("*")); // NOSONAR java:S5122 - reviewed, the comment above explains why any origin may read these files
        interactiveSlidesConfig.setAllowedMethods(List.of("GET", "HEAD", "OPTIONS"));
        interactiveSlidesConfig.setAllowedHeaders(List.of("Range"));
        interactiveSlidesConfig.setExposedHeaders(List.of("Content-Range", "Accept-Ranges", "Content-Length"));
        interactiveSlidesConfig.setAllowCredentials(false);
        interactiveSlidesConfig.setMaxAge(1800L);
        source.registerCorsConfiguration("/api/lecture/public/interactive-slides/**", interactiveSlidesConfig);
        CorsConfiguration config = jHipsterProperties.getCors();
        if (!CollectionUtils.isEmpty(config.getAllowedOrigins()) || !CollectionUtils.isEmpty(config.getAllowedOriginPatterns())) {
            log.debug("Registering CORS filter");
            source.registerCorsConfiguration("/api/**", config);
            source.registerCorsConfiguration("/management/**", config);
            source.registerCorsConfiguration("/api-docs/**", config);
            source.registerCorsConfiguration("/api-docs.yaml", config);
        }
        return new CorsFilter(source);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // First, so that a request rejected by one of the interceptors below is still counted (as an error). Requests
        // rejected earlier, in the security filter chain, never reach an interceptor and are not counted at all.
        // Not only /api/**: the app-site-association resources are annotated @FeatureUsage but map to /.well-known/
        // deliberately, outside the api prefix, so an /api-only registration never saw their requests and their feature
        // was reported as unused however often clients fetched it. The interceptor discards handlers the registry does
        // not track, so widening the patterns cannot start counting anything unintended.
        registry.addInterceptor(featureUsageInterceptor).addPathPatterns("/api/**", "/.well-known/**");
        registry.addInterceptor(toolsInterceptor).addPathPatterns("/api/**").excludePathPatterns("/api/*/public/**");
        // Default-deny for agent tokens: only endpoints annotated with @AllowedScopes are reachable with one.
        // Includes /api/*/public/** on purpose; a token never needs a public endpoint and none opts in.
        registry.addInterceptor(new AllowedScopesInterceptor()).addPathPatterns("/api/**");
        // Tags responses on every API request that resolved to a multi-path controller (legacy + canonical
        // prefix). The interceptor reads the controller's @RequestMapping to derive the successor URL,
        // so adding a new module migration requires only updating that controller's mapping.
        registry.addInterceptor(legacyApiPathDeprecationInterceptor).addPathPatterns("/api/**");
    }

    /**
     * In Spring Framework 7, the default message converter ordering causes ResponseEntity&lt;String&gt;
     * responses to be serialized as JSON strings (wrapped in quotes) instead of plain text.
     * This happens because the Jackson converter is tried before StringHttpMessageConverter
     * and both support String types.
     * <p>
     * {@code configureMessageConvertersList} is the Spring 7 replacement for the deprecated
     * {@code extendMessageConverters(List)}: it hands over the selected converters before they are configured
     * individually, which is the same point in the lifecycle the old hook ran at.
     * <p>
     * This method moves all StringHttpMessageConverter instances before the Jackson converter
     * so that String responses are written as plain text by default, matching the behavior
     * expected by the client and tests.
     */
    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.configureMessageConvertersList(converters -> {
            // Collect all StringHttpMessageConverters and remove them from their current positions
            var stringConverters = converters.stream().filter(StringHttpMessageConverter.class::isInstance).toList();
            converters.removeAll(stringConverters);
            // Re-add them at the beginning so they take priority over Jackson for String responses
            converters.addAll(0, stringConverters);
        });
    }
}
