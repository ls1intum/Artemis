import { CommunicationCrudAction } from 'app/communication/communication.util';
import { Conversation } from 'app/openapi/model/conversation';

/** Instantiated and/or deserialized from server data; fields are populated after construction, hence the definite-assignment (!) markers. */
export class ConversationWebsocketDTO {
    public conversation!: Conversation;
    public action!: CommunicationCrudAction;
}
