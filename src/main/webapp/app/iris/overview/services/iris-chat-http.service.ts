import { Service, inject } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { IrisUserMessage } from 'app/iris/shared/entities/iris-message.model';
import { McqResponseData } from 'app/iris/shared/entities/iris-content-type.model';
import { IrisSession } from 'app/iris/shared/entities/iris-session.model';
import { IrisSessionDTO } from 'app/iris/shared/entities/iris-session-dto.model';
import { randomInt } from 'app/foundation/util/utils';
import { ChatServiceMode, IrisSessionMode } from 'app/iris/shared/entities/iris-session-context.model';
import { IrisChatSessionApi } from 'app/openapi/api/iris-chat-session-api';
import { IrisMessageApi } from 'app/openapi/api/iris-message-api';
import { IrisTutorSuggestionSessionApi } from 'app/openapi/api/iris-tutor-suggestion-session-api';
import { IrisChatSessionCount } from 'app/openapi/model/iris-chat-session-count';
import { IrisGlobalSearchHandoff } from 'app/openapi/model/iris-global-search-handoff';
import { IrisMessageRequest } from 'app/openapi/model/iris-message-request';
import { IrisMessageResponse } from 'app/openapi/model/iris-message-response';

/**
 * Provides a set of methods to perform CRUD operations on messages
 */
@Service()
export class IrisChatHttpService {
    private readonly sessions = inject(IrisChatSessionApi);
    private readonly messages = inject(IrisMessageApi);
    private readonly tutorSessions = inject(IrisTutorSuggestionSessionApi);

    /**
     * creates a new message in a session
     * @param sessionId of the session
     * @param request   the message request DTO containing content, optional uncommitted files and optional pending context
     */
    createMessage(sessionId: number, request: IrisMessageRequest): Observable<IrisMessageResponse> {
        return this.messages.createMessage(sessionId, request);
    }

    /**
     * Creates a new tutor suggestion message in a session
     * @param sessionId of the session
     */
    createTutorSuggestion(sessionId: number): Observable<void> {
        return this.messages.sendTutorSuggestionMessage(sessionId);
    }

    /**
     * resends a message in a session
     * @param {number} sessionId
     * @param {IrisUserMessage} message
     * @return an Observable of the resent message
     */
    resendMessage(sessionId: number, message: IrisUserMessage, clientId: string): Observable<IrisMessageResponse> {
        message.messageDifferentiator = message.messageDifferentiator ?? randomInt();
        return this.messages.resendMessage(sessionId, message.id!, clientId).pipe(
            tap((response) => {
                if (response.id) {
                    message.id = response.id;
                }
            }),
        );
    }

    /**
     * Sets a helpfulness rating for a message
     * @param {number} sessionId of the session of the message that should be rated
     * @param {number} messageId of the message that should be rated
     * @param {boolean} helpful rating of the message
     * @return an Observable of the rated message
     */
    rateMessage(sessionId: number, messageId: number, helpful: boolean): Observable<IrisMessageResponse> {
        return this.messages.rateMessage(sessionId, messageId, helpful);
    }

    /**
     * Saves the user's MCQ answer selection for persistence across page reloads
     * @param sessionId of the session
     * @param messageId of the message containing the MCQ
     * @param response the user's answer selection
     */
    saveMcqResponse(sessionId: number, messageId: number, response: McqResponseData): Observable<void> {
        return this.messages.saveMcqResponse(sessionId, messageId, response);
    }

    getCurrentSessionOrCreateIfNotExists(mode: IrisSessionMode, entityId: number): Observable<IrisSession> {
        if (mode === ChatServiceMode.TUTOR_SUGGESTION) {
            return this.tutorSessions.getCurrentSessionOrCreateIfNotExists(entityId);
        }
        return this.sessions.getCurrentSessionOrCreateIfNotExists(mode, entityId);
    }

    /**
     * Creates a new (empty) course chat session ("New Chat"). Every new session is a course session;
     * exercise/lecture context is layered on later via a context switch.
     */
    createCourseSession(courseId: number): Observable<IrisSession> {
        return this.sessions.createCourseSession(courseId);
    }

    /**
     * Continues a global search answer in a new course chat that already holds the question and the answer.
     * @param handoff the course, the optional lecture or exercise, and the question and answer to carry over
     * @return the new session, already on the requested lecture or exercise
     */
    createSessionFromGlobalSearch(handoff: IrisGlobalSearchHandoff): Observable<IrisSession> {
        return this.sessions.createSessionFromGlobalSearch(handoff);
    }

    getChatSessions(courseId: number): Observable<IrisSessionDTO[]> {
        return this.sessions.getAllSessionsForCourse(courseId);
    }

    getChatSessionById(courseId: number, sessionId: number): Observable<IrisSession> {
        return this.sessions.getSessionById(courseId, sessionId);
    }

    /**
     * Gets the session and message count for the current user.
     * @return Observable of the count response
     */
    getSessionAndMessageCount(): Observable<IrisChatSessionCount> {
        return this.sessions.getSessionAndMessageCount();
    }

    /**
     * Deletes all Iris chat sessions for the current user.
     * @return an Observable that emits once the server has deleted the data
     */
    deleteAllSessions(): Observable<void> {
        return this.sessions.deleteAllSessionsForCurrentUser();
    }

    /**
     * Deletes a single Iris chat session by its ID.
     * @param sessionId the ID of the session to delete
     * @return an Observable that emits once the server has deleted the data
     */
    deleteSession(sessionId: number): Observable<void> {
        return this.sessions.deleteSession(sessionId);
    }
}
