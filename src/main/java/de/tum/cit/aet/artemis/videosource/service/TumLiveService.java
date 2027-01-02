package de.tum.cit.aet.artemis.videosource.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.lecture.dto.TumLivePlaylistDTO;
import de.tum.cit.aet.artemis.videosource.config.TumLiveEnabled;

@Service
@Lazy
@Conditional(TumLiveEnabled.class)
public class TumLiveService {

    private static final Logger log = LoggerFactory.getLogger(TumLiveService.class);

    private static final Pattern TUM_LIVE_PATTERN = Pattern.compile("/w/([^/]+)/([0-9]+)");

    /** Hosts that serve TUM Live watch pages, the same list the lecture unit form accepts. */
    private static final Set<String> TUM_LIVE_HOSTS = Set.of("live.rbg.tum.de", "tum.live");

    private final RestClient restClient;

    /** The host of the configured TUM Live API, accepted as a watch page host too (a self-hosted or test instance). */
    private final String apiHost;

    private final String apiBaseUrl;

    public TumLiveService(RestClient.Builder restClientBuilder, @Value("${artemis.tum-live.api-base-url:#{null}}") String tumLiveApiBaseUrl) {
        this.apiBaseUrl = tumLiveApiBaseUrl;
        if (tumLiveApiBaseUrl == null || tumLiveApiBaseUrl.isBlank()) {
            log.warn(
                    "TUM Live API base URL is not configured. TUM Live integration will be disabled and transcription generation will not work. Please set 'artemis.tum-live.api-base-url' in your configuration.");
            this.restClient = null;
            this.apiHost = null;
        }
        else {
            log.info("TUM Live API base URL is set to '{}'", tumLiveApiBaseUrl);
            this.restClient = restClientBuilder.baseUrl(tumLiveApiBaseUrl).build();
            this.apiHost = hostOf(tumLiveApiBaseUrl);
        }
    }

    /**
     * Fetch the playlist URL of a TUM Live watch page and keep the reason when there is none, so a caller can tell a stream that is not public or has no
     * recording yet from a TUM Live that is down.
     *
     * @param videoUrl the public TUM Live video URL to resolve
     * @return the playlist URL, or the reason why there is none
     */
    public TumLivePlaylistLookup lookUpPlaylist(String videoUrl) {
        if (restClient == null) {
            log.warn("TUM Live API client is not configured. Cannot fetch requested playlist URL.");
            return TumLivePlaylistLookup.failed(TumLivePlaylistLookup.Outcome.NOT_APPLICABLE);
        }

        StreamInfo info = extractCourseSlugAndStreamId(videoUrl);
        if (info == null) {
            log.warn("Could not extract courseSlug and streamId from the given video URL.");
            return TumLivePlaylistLookup.failed(TumLivePlaylistLookup.Outcome.NOT_APPLICABLE);
        }

        try {
            TumLivePlaylistDTO response = restClient.get().uri("/streams/{courseSlug}/{streamId}", info.courseSlug(), info.streamId()).retrieve().body(TumLivePlaylistDTO.class);

            if (response != null && response.stream() != null && response.stream().playlistUrl() != null && !response.stream().playlistUrl().isBlank()) {
                return TumLivePlaylistLookup.resolved(response.stream().playlistUrl());
            }
            // The API sends an unset playlist as an empty string, as it does for a stream without a recording yet
            log.info("No 'playlistUrl' found in API response for stream {}", info.streamId());
            return TumLivePlaylistLookup.failed(TumLivePlaylistLookup.Outcome.NOT_AVAILABLE);
        }
        catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            // The course is not public (401/403), or the API does not know the stream (404). Expected for a course whose recordings are not
            // released yet, so no stack trace.
            if (status == 401 || status == 403 || status == 404) {
                log.info("TUM Live API refused stream {} with status {}", info.streamId(), status);
                return TumLivePlaylistLookup.failed(status == 404 ? TumLivePlaylistLookup.Outcome.NOT_AVAILABLE : TumLivePlaylistLookup.Outcome.NOT_ACCESSIBLE);
            }
            // Rate limiting (429), a request timeout (408), or a status this client does not expect: worth trying again later
            log.warn("TUM Live API answered stream {} with status {}", info.streamId(), status);
            return TumLivePlaylistLookup.failed(TumLivePlaylistLookup.Outcome.TEMPORARILY_UNAVAILABLE);
        }
        catch (RestClientException e) {
            log.warn("TUM Live API call failed for stream {}: {}", info.streamId(), e.getMessage());
            return TumLivePlaylistLookup.failed(TumLivePlaylistLookup.Outcome.TEMPORARILY_UNAVAILABLE);
        }
    }

    /**
     * Whether the URL is a TUM Live watch page: a TUM Live host and the path {@code /w/<courseSlug>/<streamId>}. Checks only the URL, without calling the TUM
     * Live API, so it also holds while that API is unreachable.
     *
     * @param videoUrl the video URL to check
     * @return true if the URL names a TUM Live stream
     */
    public boolean isTumLiveUrl(String videoUrl) {
        return extractCourseSlugAndStreamId(videoUrl) != null;
    }

    /**
     * @param videoUrl the watch page of a recording
     * @return the thumbnail on the configured server, without contacting it during a Home request
     */
    public Optional<String> thumbnail(String videoUrl) {
        if (apiHost == null) {
            return Optional.empty();
        }
        return findWatchPage(videoUrl).filter(stream -> !stream.courseSlug().equals("..") && !stream.courseSlug().equals("."))
                .map(stream -> UriComponentsBuilder.fromUriString(apiBaseUrl).userInfo(null).replaceQuery(null).fragment(null)
                        .pathSegment("streams", stream.courseSlug(), stream.streamId(), "thumbs").build().encode().toUriString());
    }

    /**
     * The TUM Live lecture a watch page URL names, without calling the TUM Live API.
     *
     * @param videoUrl the video URL
     * @return the course slug and lecture ID, or empty if the URL is not a TUM Live watch page
     */
    public Optional<StreamInfo> findWatchPage(String videoUrl) {
        return Optional.ofNullable(extractCourseSlugAndStreamId(videoUrl));
    }

    /**
     * Extracts courseSlug and streamId from TUM Live public video URLs. A watch page path on any other host is not a TUM Live video.
     */
    private StreamInfo extractCourseSlugAndStreamId(String videoUrl) {
        try {
            URI uri = new URI(videoUrl);
            String path = uri.getPath();
            if (path == null || !isTumLiveHost(uri.getHost())) {
                // An opaque URI such as "mailto:..." has no path to match
                return null;
            }
            Matcher matcher = TUM_LIVE_PATTERN.matcher(path);
            if (matcher.find()) {
                return new StreamInfo(matcher.group(1), matcher.group(2));
            }
        }
        catch (URISyntaxException e) {
            log.warn("Malformed TUM Live URL: {} at index {}", e.getReason(), e.getIndex());
        }
        return null;
    }

    private boolean isTumLiveHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        return normalized.equals(apiHost) || TUM_LIVE_HOSTS.stream().anyMatch(known -> normalized.equals(known) || normalized.endsWith("." + known));
    }

    private static String hostOf(String url) {
        try {
            String host = new URI(url).getHost();
            return host != null ? host.toLowerCase(Locale.ROOT) : null;
        }
        catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * The course slug and lecture ID of a TUM Live watch page.
     *
     * @param courseSlug the TUM Live course slug
     * @param streamId   the TUM Live lecture ID, digits only
     */
    public record StreamInfo(String courseSlug, String streamId) {
    }
}
