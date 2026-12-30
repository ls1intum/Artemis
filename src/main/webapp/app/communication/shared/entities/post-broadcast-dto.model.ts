import { Post } from 'app/communication/shared/entities/post.model';
import { CommunicationCrudAction } from 'app/communication/communication.util';
import { PostResponse } from 'app/openapi/model/post-response';

/** The websocket message about a new, changed or deleted message, as the server sends it. */
export interface PostBroadcastDTO {
    post: PostResponse;
    action: CommunicationCrudAction;
}

/** A new, changed or deleted message to apply to the cached messages. */
export interface PostUpdate {
    post: Post;
    action: CommunicationCrudAction;
}
