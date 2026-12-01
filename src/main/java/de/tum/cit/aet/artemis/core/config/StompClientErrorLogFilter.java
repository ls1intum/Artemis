package de.tum.cit.aet.artemis.core.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * Logs the errors that a STOMP client causes itself, or that only report a connection that is closed already, with a lower level than the error that Spring uses.
 * <p>
 * Spring logs these at the error level, although the server did nothing wrong, and they hid real errors in the error analysis:
 * <ul>
 * <li>A client that sends a frame after its session was closed, which Spring reports as {@code No decoder for session id}. It is a warning.</li>
 * <li>A client that subscribes twice to the same destination with the same subscription id, or unsubscribes from an id that does not exist. The web client never
 * does either, it uses one subscription per destination and a unique id for each, so these are other STOMP clients. The message broker answers with an error frame, which Spring
 * logs with the id of the session, and closes the connection. It is a warning.</li>
 * <li>The frames that the relay cannot forward on that connection afterwards, which it reports as {@code Failed to forward SUBSCRIBE}, and the
 * {@code Transport failure} that the closed connection causes on the thread of the relay. They are only warnings for a session that the broker rejected before. Without
 * that, they can mean that the connection to the broker was lost, which is an error of the server.</li>
 * <li>The DISCONNECT frame of a client that the relay cannot forward, which it reports as {@code Failed to forward DISCONNECT}. The relay logs it only when it has dropped
 * the connection to the broker already, which it reported when it happened. The client wants to end its session anyway, so nothing is lost. It is a debug message.</li>
 * </ul>
 * Every other error of the two loggers, for example a lost connection to the message broker, stays an error. A message with the lower level is only logged if no other
 * filter vetoes it and the logger logs that level. An error that would have no log at all because of this is kept, unless it is a debug message.
 */
public class StompClientErrorLogFilter extends TurboFilter {

    private static final String SUB_PROTOCOL_HANDLER = "org.springframework.web.socket.messaging.StompSubProtocolHandler";

    private static final String BROKER_RELAY = "org.springframework.messaging.simp.stomp.StompBrokerRelayMessageHandler";

    private static final String FAILED_TO_PARSE_FRAME = "Failed to parse TextMessage payload=";

    private static final String NO_DECODER_FOR_SESSION = "No decoder for session id";

    /** The start of the messages that the broker relay logs when the broker rejected a frame of a client that broke the protocol. */
    private static final List<String> BROKER_REJECTIONS = List.of("Received ERROR {message=[There already is a subscription for: ",
            "Received ERROR {message=[Cannot unsubscribe as no subscription exists for id: ");

    /** The start of the message that the broker relay logs when it cannot forward the DISCONNECT frame of a client. */
    private static final String FAILED_FORWARD_OF_DISCONNECT = "Failed to forward DISCONNECT";

    /** The start of the message that the broker relay logs when it cannot forward the SUBSCRIBE frame of a client. */
    private static final String FAILED_FORWARD_OF_SUBSCRIBE = "Failed to forward SUBSCRIBE ";

    /** The start of the message that the broker relay logs when its connection to the broker failed, after it dropped that connection. */
    private static final String TRANSPORT_FAILURE = "Transport failure: ";

    private static final Pattern SESSION = Pattern.compile("session=([0-9a-fA-F-]{36})");

    /** The prefix of the key of a rejection by the thread that logged it, as the transport failure that follows it does not name its session. */
    private static final String THREAD_KEY_PREFIX = "thread:";

    /** How long a session stays remembered, which is far more than the frames that follow a rejection need. */
    private static final long SESSION_MEMORY_NANOS = Duration.ofMinutes(10).toNanos();

    /** How long the thread of a rejection is remembered. The transport failure follows the rejection within milliseconds on the same thread of the relay. */
    private static final long THREAD_MEMORY_NANOS = Duration.ofSeconds(5).toNanos();

    private static final int MAX_REMEMBERED_REJECTIONS = 10_000;

    /** The sessions and the threads whose frame the broker rejected, with the time of the rejection in nanoseconds. */
    private final Map<String, Long> rejections = new ConcurrentHashMap<>();

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable throwable) {
        if (!Level.ERROR.equals(level) || format == null) {
            return FilterReply.NEUTRAL;
        }
        Optional<Level> lowerLevel = lowerLevel(logger.getName(), format, throwable);
        if (lowerLevel.isEmpty()) {
            return FilterReply.NEUTRAL;
        }
        Level newLevel = lowerLevel.get();
        // The message must pass the filters that the error would have passed, with its own level. A filter that vetoes it keeps the veto.
        FilterReply reply = decisionOfOtherFilters(marker, logger, newLevel, format, params, throwable);
        if (reply == FilterReply.DENY) {
            return FilterReply.DENY;
        }
        if (reply == FilterReply.NEUTRAL && !newLevel.isGreaterOrEqual(logger.getEffectiveLevel())) {
            // A warning that is not logged would hide the error, which says more than nothing. A debug message is not wanted by anyone who does not log that level.
            return Level.DEBUG.equals(newLevel) ? FilterReply.DENY : FilterReply.NEUTRAL;
        }
        // A turbo filter cannot change the level of an event, so the event is passed on with the new level, and the error is denied. Handing the event to the appenders
        // directly does not run the filters again.
        var lowerLevelEvent = new LoggingEvent(StompClientErrorLogFilter.class.getName(), logger, newLevel, format, throwable, params);
        if (marker != null) {
            lowerLevelEvent.addMarker(marker);
        }
        logger.callAppenders(lowerLevelEvent);
        return FilterReply.DENY;
    }

    /** The decision of the first other filter that does not stay neutral about the message with the new level, as the chain of the context decides. */
    private FilterReply decisionOfOtherFilters(Marker marker, Logger logger, Level newLevel, String format, Object[] params, Throwable throwable) {
        for (TurboFilter filter : logger.getLoggerContext().getTurboFilterList()) {
            if (filter == this) {
                continue;
            }
            FilterReply reply = filter.decide(marker, logger, newLevel, format, params, throwable);
            if (reply != FilterReply.NEUTRAL) {
                return reply;
            }
        }
        return FilterReply.NEUTRAL;
    }

    /** The level that the error is logged with instead, or empty if it is a real error. */
    private Optional<Level> lowerLevel(String loggerName, String message, Throwable throwable) {
        return switch (loggerName) {
            case SUB_PROTOCOL_HANDLER -> isFrameAfterEndOfSession(message, throwable) ? Optional.of(Level.WARN) : Optional.empty();
            case BROKER_RELAY -> lowerLevelOfBrokerRelayError(message);
            default -> Optional.empty();
        };
    }

    private static boolean isFrameAfterEndOfSession(String message, Throwable throwable) {
        return message.startsWith(FAILED_TO_PARSE_FRAME) && throwable instanceof IllegalStateException && throwable.getMessage() != null
                && throwable.getMessage().startsWith(NO_DECODER_FOR_SESSION);
    }

    private Optional<Level> lowerLevelOfBrokerRelayError(String message) {
        if (isBrokerRejection(message)) {
            return Optional.of(Level.WARN);
        }
        if (message.startsWith(FAILED_FORWARD_OF_DISCONNECT)) {
            return Optional.of(Level.DEBUG);
        }
        if (message.startsWith(FAILED_FORWARD_OF_SUBSCRIBE) && isSessionRejected(message)) {
            return Optional.of(Level.WARN);
        }
        if (message.startsWith(TRANSPORT_FAILURE) && isThreadRejected()) {
            return Optional.of(Level.WARN);
        }
        return Optional.empty();
    }

    private boolean isBrokerRejection(String message) {
        if (BROKER_REJECTIONS.stream().noneMatch(message::startsWith)) {
            return false;
        }
        sessionOf(message).ifPresent(this::remember);
        remember(threadKey());
        return true;
    }

    private boolean isSessionRejected(String message) {
        return sessionOf(message).map(session -> wasRejectedWithin(session, SESSION_MEMORY_NANOS)).orElse(false);
    }

    private boolean isThreadRejected() {
        return wasRejectedWithin(threadKey(), THREAD_MEMORY_NANOS);
    }

    private boolean wasRejectedWithin(String key, long memoryNanos) {
        Long rejectedAt = rejections.get(key);
        return rejectedAt != null && System.nanoTime() - rejectedAt < memoryNanos;
    }

    private static String threadKey() {
        return THREAD_KEY_PREFIX + Thread.currentThread().getName();
    }

    private static Optional<String> sessionOf(String message) {
        Matcher matcher = SESSION.matcher(message);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private void remember(String key) {
        long now = System.nanoTime();
        if (rejections.size() >= MAX_REMEMBERED_REJECTIONS) {
            // An entry that is older than the longer memory is of no use for a session or a thread.
            rejections.values().removeIf(rejectedAt -> now - rejectedAt >= SESSION_MEMORY_NANOS);
            if (rejections.size() >= MAX_REMEMBERED_REJECTIONS) {
                rejections.clear();
            }
        }
        rejections.put(key, now);
    }
}
