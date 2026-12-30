import { Observable, of } from 'rxjs';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';

export class MockConversationService {
    getConversationsOfUser(courseId: number): Observable<ConversationDTO[]> {
        return of([]);
    }
}
