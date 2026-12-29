package de.tum.cit.aet.artemis.iris.service.session;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;

public interface IrisChatBasedFeatureInterface<S extends IrisSession> extends IrisSubFeatureInterface<S> {

    /**
     * Sends a message that the user wrote over the websocket to this user
     *
     * @param session               that the message belongs to
     * @param message               that should be sent over the websocket
     * @param messageDifferentiator the value from the request with which the client recognizes its own message
     */
    void sendOverWebsocket(S session, IrisMessage message, @Nullable Integer messageDifferentiator);

    /**
     * Sends a request to Iris to get a message for the given session.
     *
     * @param irisSession The session to get a message for
     */
    void requestAndHandleResponse(S irisSession);
}
