import { IrisSolutionChoice } from 'app/iris/shared/entities/iris-solution-choice.model';
import { Service, inject } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { IrisMessage, IrisUserMessage } from 'app/iris/shared/entities/iris-message.model';
import { IrisMessageResponseDTO } from 'app/iris/shared/entities/iris-message-response-dto.model';
import { map, tap } from 'rxjs/operators';
import { McqResponseData } from 'app/iris/shared/entities/iris-content-type.model';
import dayjs from 'dayjs/esm';
import { IrisSession } from 'app/iris/shared/entities/iris-session.model';
import { IrisSessionDTO } from 'app/iris/shared/entities/iris-session-dto.model';
import { IrisGlobalSearchHandoffDTO } from 'app/iris/shared/entities/iris-global-search-handoff-dto.model';
import { IrisMessageRequestDTO } from 'app/iris/shared/entities/iris-message-request-dto.model';
import { randomInt } from 'app/foundation/util/utils';
import { ChatServiceMode } from 'app/iris/overview/services/iris-chat.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

export type Response<T> = Observable<HttpResponse<T>>;

/**
 * Provides a set of methods to perform CRUD operations on messages
 */
@Service()
export class IrisChatHttpService {
    protected httpClient = inject(HttpClient);

    protected apiPrefix: string = 'api/iris';

    /**
     * gets all messages for a session by its id
     * @param {number} sessionId
     * @return {Observable<EntityArrayResponseType>}
     */
    getMessages(sessionId: number): Response<IrisMessage[]> {
        return this.httpClient.get<IrisMessageResponseDTO[]>(`${this.apiPrefix}/sessions/${sessionId}/messages`, { observe: 'response' }).pipe(
            map((response) => {
                const dtos = response.body;
                // No body to convert: re-type the empty response via clone's generic overload (clone with no
                // body key copies the existing body verbatim), preserving the real HttpResponse instance.
                if (!dtos) return response.clone<IrisMessage[]>({});

                const messages: IrisMessage[] = dtos.map((dto) => {
                    return cloneWith(dto, {
                        sentAt: dto.sentAt ? dayjs(dto.sentAt) : undefined,
                    }) as IrisMessage;
                });

                messages.sort((a, b) => {
                    if (a.sentAt && b.sentAt) {
                        if (a.sentAt === b.sentAt) return 0;
                        return a.sentAt.isBefore(b.sentAt) ? -1 : 1;
                    }
                    return 0;
                });

                return response.clone<IrisMessage[]>({ body: messages });
            }),
        );
    }

    closeSolutionOffer(sessionId: number, messageId: number): Observable<void> {
        return this.httpClient.post<void>(`${this.apiPrefix}/sessions/${sessionId}/messages/${messageId}/close-solution-offer`, {});
    }

    chooseSolution(sessionId: number, messageId: number, choice: IrisSolutionChoice, clientId: string): Observable<IrisMessageResponseDTO> {
        return this.httpClient.post<IrisMessageResponseDTO>(`${this.apiPrefix}/sessions/${sessionId}/messages/${messageId}/solution-choice`, { choice, clientId });
    }

    /**
     * creates a new message in a session
     * @param sessionId of the session
     * @param request   the message request DTO containing content, optional uncommitted files and optional pending context
     */
    createMessage(sessionId: number, request: IrisMessageRequestDTO): Response<IrisMessageResponseDTO> {
        return this.httpClient.post<IrisMessageResponseDTO>(`${this.apiPrefix}/sessions/${sessionId}/messages`, request, { observe: 'response' });
    }

    /**
     * Creates a new tutor suggestion message in a session
     * @param sessionId of the session
     */
    createTutorSuggestion(sessionId: number): Response<void> {
        return this.httpClient.post<void>(`${this.apiPrefix}/sessions/${sessionId}/tutor-suggestion`, {}, { observe: 'response' });
    }

    /**
     * resends a message in a session
     * @param {number} sessionId
     * @param {IrisUserMessage} message
     * @return {Response<IrisMessage>}
     */
    resendMessage(sessionId: number, message: IrisUserMessage, clientId: string): Response<IrisMessageResponseDTO> {
        message.messageDifferentiator = message.messageDifferentiator ?? randomInt();
        return this.httpClient
            .post<IrisMessageResponseDTO>(`${this.apiPrefix}/sessions/${sessionId}/messages/${message.id}/resend`, null, {
                observe: 'response',
                params: { clientId },
            })
            .pipe(
                tap((response) => {
                    if (response.body && response.body.id) {
                        message.id = response.body.id;
                    }
                }),
            );
    }

    /**
     * Sets a helpfulness rating for a message
     * @param {number} sessionId of the session of the message that should be rated
     * @param {number} messageId of the message that should be rated
     * @param {boolean} helpful rating of the message
     * @return {Observable<EntityResponseType>} an Observable of the HTTP responses
     */
    rateMessage(sessionId: number, messageId: number, helpful: boolean): Response<IrisMessageResponseDTO> {
        return this.httpClient.put<IrisMessageResponseDTO>(`${this.apiPrefix}/sessions/${sessionId}/messages/${messageId}/helpful`, helpful, { observe: 'response' });
    }

    /**
     * Saves the user's MCQ answer selection for persistence across page reloads
     * @param sessionId of the session
     * @param messageId of the message containing the MCQ
     * @param response the user's answer selection
     */
    saveMcqResponse(sessionId: number, messageId: number, response: McqResponseData): Response<void> {
        return this.httpClient.put<void>(`${this.apiPrefix}/sessions/${sessionId}/messages/${messageId}/mcq-response`, response, { observe: 'response' });
    }

    getCurrentSessionOrCreateIfNotExists(mode: ChatServiceMode, entityId: number): Response<IrisSession> {
        if (mode === ChatServiceMode.TUTOR_SUGGESTION) {
            return this.httpClient.post<IrisSession>(`${this.apiPrefix}/tutor-suggestion/posts/${entityId}/sessions/current`, null, { observe: 'response' });
        }
        return this.httpClient.post<IrisSession>(`${this.apiPrefix}/chat/sessions/current`, null, { observe: 'response', params: { mode, entityId } });
    }

    /**
     * Creates a new (empty) course chat session ("New Chat"). Every new session is a course session;
     * exercise/lecture context is layered on later via a context switch.
     */
    createCourseSession(courseId: number): Response<IrisSession> {
        return this.httpClient.post<IrisSession>(`${this.apiPrefix}/chat/sessions`, null, { observe: 'response', params: { courseId } });
    }

    /**
     * Continues a global search answer in a new course chat that already holds the question and the answer.
     * @param handoff the course, the optional lecture or exercise, and the question and answer to carry over
     * @return the new session, already on the requested lecture or exercise
     */
    createSessionFromGlobalSearch(handoff: IrisGlobalSearchHandoffDTO): Observable<IrisSession> {
        return this.httpClient.post<IrisSession>(`${this.apiPrefix}/chat/sessions/global-search-handoff`, handoff);
    }

    getChatSessions(courseId: number): Observable<IrisSessionDTO[]> {
        return this.httpClient.get<IrisSessionDTO[]>(`${this.apiPrefix}/chat/courses/${courseId}/sessions/overview`);
    }

    getChatSessionById(courseId: number, sessionId: number): Observable<IrisSession> {
        return this.httpClient.get<IrisSession>(`${this.apiPrefix}/chat/courses/${courseId}/sessions/${sessionId}`);
    }

    /**
     * Gets the session and message count for the current user.
     * @return Observable of the count response
     */
    getSessionAndMessageCount(): Observable<{ sessions: number; messages: number }> {
        return this.httpClient
            .get<{ sessions?: number; messages?: number }>(`${this.apiPrefix}/chat/sessions/count`)
            .pipe(map((counts) => ({ sessions: counts.sessions ?? 0, messages: counts.messages ?? 0 })));
    }

    /**
     * Deletes all Iris chat sessions for the current user.
     * @return Observable of the HTTP response
     */
    deleteAllSessions(): Observable<HttpResponse<void>> {
        return this.httpClient.delete<void>(`${this.apiPrefix}/chat/sessions`, { observe: 'response' });
    }

    /**
     * Deletes a single Iris chat session by its ID.
     * @param sessionId the ID of the session to delete
     * @return Observable of the HTTP response
     */
    deleteSession(sessionId: number): Observable<HttpResponse<void>> {
        return this.httpClient.delete<void>(`${this.apiPrefix}/chat/sessions/${sessionId}`, { observe: 'response' });
    }
}
