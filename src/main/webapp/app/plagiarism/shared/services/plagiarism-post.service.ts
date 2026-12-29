import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { toCreatedPlagiarismPost } from 'app/communication/service/posting-dto-mapper';
import { Post } from 'app/communication/shared/entities/post.model';
import { PlagiarismPostApi } from 'app/openapi/api/plagiarism-post-api';
import { PlagiarismPostCreation } from 'app/openapi/model/plagiarism-post-creation';

@Service()
export class PlagiarismPostService {
    private readonly plagiarismPostApi = inject(PlagiarismPostApi);

    createPlagiarismPost(courseId: number, post: PlagiarismPostCreation): Observable<Post> {
        return this.plagiarismPostApi.createPost(courseId, post).pipe(map(toCreatedPlagiarismPost));
    }
}
