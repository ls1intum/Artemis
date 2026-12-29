import { BaseEntity } from 'app/foundation/model/base-entity';
import { User } from 'app/account/user/user.model';
import dayjs from 'dayjs/esm';
import { PostingType } from 'app/openapi/model/posting-type';
import { SavedPostStatus, SavedPostStatusValues } from 'app/openapi/model/saved-post-status';
import { Reaction } from 'app/communication/shared/entities/reaction.model';
import { UserRole } from 'app/openapi/model/user-role';
import { Conversation } from 'app/communication/shared/entities/conversation/conversation.model';

export function toSavedPostStatus(value: string): SavedPostStatus | undefined {
    const upper = value.toUpperCase();
    return SavedPostStatusValues.find((status) => status === upper);
}

export abstract class Posting implements BaseEntity {
    public id?: number;
    public referencePostId?: number;
    public author?: User;
    public authorRole?: UserRole;
    public creationDate?: dayjs.Dayjs;
    public updatedDate?: dayjs.Dayjs;
    public content?: string;
    public isSaved?: boolean;
    public savedPostStatus?: SavedPostStatus;
    public postingType?: PostingType;
    public reactions?: Reaction[];
    public hasForwardedMessages?: boolean = false;
    public isConsecutive?: boolean = false;
    public conversation?: Conversation;
}
