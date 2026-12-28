import dayjs from 'dayjs/esm';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { IrisAssistantMessage, IrisSender, IrisUserMessage } from 'app/iris/shared/entities/iris-message.model';
import { IrisMessageContentType, IrisTextMessageContent } from 'app/iris/shared/entities/iris-content-type.model';
import { IrisMessageResponse } from 'app/openapi/model/iris-message-response';
import { IrisSession } from 'app/iris/shared/entities/iris-session.model';
import { IrisChatWebsocketDTO, IrisChatWebsocketPayloadType } from 'app/iris/shared/entities/iris-chat-websocket-dto.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ChatServiceMode } from 'app/iris/overview/services/iris-chat.service';
import { IrisActivityState, IrisRunState } from 'app/iris/shared/entities/iris-activity.model';
import { PyrisActivityKind } from 'app/openapi/model/pyris-activity-kind';

const map = new Map<string, any>();
map.set('model', 'gpt-4');

export const mockMessageContent = {
    type: IrisMessageContentType.TEXT,
    textContent: 'Hello, world!',
} as IrisTextMessageContent;

export const irisExercise = { id: 1, title: 'Iris Exercise', type: ExerciseType.PROGRAMMING } as ProgrammingExercise;

export const mockServerMessage = {
    sender: IrisSender.LLM,
    id: 1,
    content: [mockMessageContent],
    sentAt: dayjs(),
} as IrisAssistantMessage;

export const mockServerMessage2 = {
    sender: IrisSender.LLM,
    id: 4,
    content: [mockMessageContent],
    sentAt: dayjs(),
} as IrisAssistantMessage;

export const mockClientMessage = {
    id: 2,
    sender: IrisSender.USER,
    content: [mockMessageContent],
    sentAt: dayjs(),
} as IrisUserMessage;

// Wire-format message DTOs for WebSocket payloads (mirrors server IrisMessageResponseDTO)
const mockServerMessageDTO: IrisMessageResponse = {
    sender: IrisSender.LLM,
    id: 4,
    content: [{ type: 'text', textContent: 'Hello, world!' }],
    sentAt: dayjs().toISOString(),
};

const mockClientMessageDTO: IrisMessageResponse = {
    id: 2,
    sender: IrisSender.USER,
    content: [{ type: 'text', textContent: 'Hello, world!' }],
    sentAt: dayjs().toISOString(),
};

export const mockWebsocketServerMessage: IrisChatWebsocketDTO = {
    type: IrisChatWebsocketPayloadType.MESSAGE,
    message: mockServerMessageDTO,
    runId: 'run-1',
};

export const mockWebsocketClientMessage: IrisChatWebsocketDTO = {
    type: IrisChatWebsocketPayloadType.MESSAGE,
    message: mockClientMessageDTO,
};

export const mockWebsocketStatusMessage = {
    type: IrisChatWebsocketPayloadType.STATUS,
    runId: 'run-1',
    runState: IrisRunState.RUNNING,
    activities: [
        {
            id: 'act-1',
            kind: PyrisActivityKind.Tool,
            name: 'lecture_content_retrieval',
            state: IrisActivityState.RUNNING,
        },
    ],
    activitySeq: 1,
} as IrisChatWebsocketDTO;

export const mockConversation: IrisSession = {
    id: 1,
    messages: [
        { ...mockClientMessageDTO, sentAt: mockClientMessage.sentAt?.toISOString() },
        { ...mockServerMessageDTO, id: mockServerMessage.id, sentAt: mockServerMessage.sentAt.toISOString() },
    ],
    mode: ChatServiceMode.COURSE,
    entityId: 1,
    userId: 1,
    creationDate: new Date().toISOString(),
};

export const mockConversationWithNoMessages: IrisSession = {
    id: 1,
    messages: [],
    mode: ChatServiceMode.COURSE,
    entityId: 1,
    userId: 1,
    creationDate: new Date().toISOString(),
};

export const mockServerSessionHttpResponse: IrisSession = mockConversation;

export const mockServerSessionHttpResponseWithEmptyConversation: IrisSession = { ...mockConversationWithNoMessages, id: 123 };

/**
 * Mocks a user message with the given content.
 * @param content - the content of the message
 */
export function mockUserMessageWithContent(content: string): IrisUserMessage {
    return {
        sender: IrisSender.USER,
        id: 3,
        content: [{ textContent: content } as IrisTextMessageContent],
        sentAt: dayjs(),
    } as IrisUserMessage;
}

/**
 * Mocks a server response with a conversation and an id.
 * @param id - the id of the conversation
 * @param empty - if true, the conversation will have no messages, defaults to false
 */
export function mockServerSessionHttpResponseWithId(id: number, empty: boolean = false): IrisSession {
    return { ...(empty ? mockConversationWithNoMessages : mockConversation), id };
}
