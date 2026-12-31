package de.tum.cit.aet.artemis.core.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Locale;

import jakarta.validation.Valid;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.dto.MarkdownRenderRequestDTO;
import de.tum.cit.aet.artemis.core.dto.RenderedMarkdownDTO;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinute;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService;

/**
 * REST controller that renders the Markdown texts of the web app.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MARKDOWN_UPLOADS)
@RestController
@RequestMapping("api/core/")
public class MarkdownRenderingResource {

    private final MarkdownRenderingService markdownRenderingService;

    public MarkdownRenderingResource(MarkdownRenderingService markdownRenderingService) {
        this.markdownRenderingService = markdownRenderingService;
    }

    /**
     * POST markdown/render : Renders the texts of a page. The caller already has the texts, so the server neither reads nor stores anything.
     *
     * @param request the texts and how to show them
     * @return the ResponseEntity with status 200 (OK) and with body the rendered texts in the same order
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @PostMapping("markdown/render")
    @EnforceAtLeastStudent
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING, perUser = true)
    public ResponseEntity<List<RenderedMarkdownDTO>> renderMarkdown(@Valid @RequestBody MarkdownRenderRequestDTO request) {
        List<MarkdownRenderingService.Text> texts = request.texts().stream().map(text -> new MarkdownRenderingService.Text(text.markdown(), text.format())).toList();
        Locale locale = request.locale() == null ? Locale.ENGLISH : Locale.forLanguageTag(request.locale());
        List<RenderedMarkdownDTO> rendered = markdownRenderingService.render(texts, locale, request.darkMode()).stream().map(RenderedMarkdownDTO::of).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rendered);
    }
}
