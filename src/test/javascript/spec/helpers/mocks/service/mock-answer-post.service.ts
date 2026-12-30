import { Observable, of } from 'rxjs';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { communicationCoursePosts } from '../../sample/communication-sample-data';

export class MockAnswerPostService {
    create(courseId: number, answerPost: AnswerPost): Observable<AnswerPost> {
        return of(answerPost);
    }

    update(courseId: number, answerPost: AnswerPost): Observable<AnswerPost> {
        return of(answerPost);
    }

    delete(courseId: number, answerPost: AnswerPost): Observable<void> {
        return of(undefined);
    }

    getSourceAnswerPostsByIds(courseId: number, answerPostIds: number[]): Observable<AnswerPost[]> {
        const sourceAnswerPosts = communicationCoursePosts.flatMap((post) => post.answers || []).filter((answerPost) => answerPostIds.includes(answerPost.id!));

        return of(sourceAnswerPosts);
    }
}
