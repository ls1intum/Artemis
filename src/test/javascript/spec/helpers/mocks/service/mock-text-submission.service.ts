import { Observable, of } from 'rxjs';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';

export class MockTextSubmissionService {
    update = (textSubmission: TextSubmission, exerciseId: number): Observable<TextSubmission> => of(textSubmission);
}
