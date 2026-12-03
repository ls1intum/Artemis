package de.tum.cit.aet.artemis.core.config;

import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * Suppresses the error that the Git servlet logs when a Git client hangs up in the middle of a fetch or a push.
 * <p>
 * The servlet of JGit reports every failure of a transfer through the servlet context, which Tomcat logs as an error of its context. When the client closes the connection
 * before the transfer is complete, for example because the user cancelled it or lost the network, this is a {@link ClientAbortException} ({@code Broken pipe}). The server did
 * nothing wrong and cannot do anything about it, and the client gets no answer anyway, so the log only hides the real errors of a transfer, which this filter leaves alone.
 */
public class GitClientAbortLogFilter extends TurboFilter {

    /** The logger of the context of the web application, whose path is the root, which is where the servlet context logs to. */
    private static final String SERVLET_CONTEXT_LOGGER = "org.apache.catalina.core.ContainerBase.[Tomcat].[localhost].[/]";

    private static final String UPLOAD_PACK_ERROR = "Internal error during upload-pack ";

    private static final String RECEIVE_PACK_ERROR = "Internal error during receive-pack ";

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable throwable) {
        if (Level.ERROR.equals(level) && format != null && SERVLET_CONTEXT_LOGGER.equals(logger.getName()) && isTransferError(format) && isCausedByClientAbort(throwable)) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }

    private static boolean isTransferError(String message) {
        return message.startsWith(UPLOAD_PACK_ERROR) || message.startsWith(RECEIVE_PACK_ERROR);
    }

    private static boolean isCausedByClientAbort(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof ClientAbortException) {
                return true;
            }
        }
        return false;
    }
}
