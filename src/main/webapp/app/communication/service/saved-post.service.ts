import { Service, inject } from '@angular/core';
import { toSavedPosting } from 'app/communication/service/posting-dto-mapper';
import { Post } from 'app/communication/shared/entities/post.model';
import { Posting } from 'app/communication/shared/entities/posting.model';
import { SavedPostApi } from 'app/openapi/api/saved-post-api';
import { SavedPostStatus } from 'app/openapi/model/saved-post-status';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';

/** The requests name the status in lower case, the answers in upper case. */
const STATUS_PARAMETERS = {
    IN_PROGRESS: 'in_progress',
    COMPLETED: 'completed',
    ARCHIVED: 'archived',
} as const satisfies Record<SavedPostStatus, string>;

@Service()
export class SavedPostService {
    private readonly savedPostApi = inject(SavedPostApi);

    /**
     * saves a message or an answer
     * @param post an instance of {@link Post} or of AnswerPost
     */
    public savePost(post: Posting): Observable<void> {
        return this.savedPostApi.savePost(post.id!, this.getTypeParameter(post));
    }

    /**
     * un-saves a message or an answer
     * @param post an instance of {@link Post} or of AnswerPost
     */
    public removeSavedPost(post: Posting): Observable<void> {
        return this.savedPostApi.deleteSavedPost(post.id!, this.getTypeParameter(post));
    }

    /**
     * updates the status of a saved message or answer
     * @param post an instance of {@link Post} or of AnswerPost
     * @param status the new status
     */
    public changeSavedPostStatus(post: Posting, status: SavedPostStatus): Observable<void> {
        return this.savedPostApi.putSavedPost(post.id!, this.getTypeParameter(post), STATUS_PARAMETERS[status]);
    }

    /**
     * fetches the saved messages and answers with a given status
     * @param courseId the course they belong to
     * @param status the status to look for
     */
    public fetchSavedPosts(courseId: number, status: SavedPostStatus): Observable<Posting[]> {
        return this.savedPostApi.getSavedPosts(courseId, STATUS_PARAMETERS[status]).pipe(map((postings) => postings.map(toSavedPosting)));
    }

    private getTypeParameter(post: Posting): 'post' | 'answer' {
        return post instanceof Post ? 'post' : 'answer';
    }
}
