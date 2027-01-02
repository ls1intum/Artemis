import { Service, inject } from '@angular/core';
import { Observable, of } from 'rxjs';
import { catchError, timeout } from 'rxjs/operators';
import { TranslateService } from '@ngx-translate/core';
import { AtlasAgentApi } from 'app/openapi/api/atlas-agent-api';
import type { AtlasAgentChatResponse } from 'app/openapi/model/atlas-agent-chat-response';
import type { AtlasAgentHistoryMessage } from 'app/openapi/model/atlas-agent-history-message';

@Service()
export class AgentChatService {
    private readonly atlasAgentApi = inject(AtlasAgentApi);
    private readonly translateService = inject(TranslateService);

    sendMessage(message: string, courseId: number): Observable<AtlasAgentChatResponse> {
        return this.atlasAgentApi.sendChatMessage(courseId, { message }).pipe(
            timeout(30000),
            catchError(() => {
                return of({
                    message: this.translateService.instant('artemisApp.agent.chat.error.general'),
                    timestamp: new Date().toISOString(),
                    competenciesModified: false,
                });
            }),
        );
    }

    /**
     * Fetches conversation history for the current user in the specified course
     */
    getConversationHistory(courseId: number): Observable<AtlasAgentHistoryMessage[]> {
        return this.atlasAgentApi.getConversationHistory(courseId).pipe(
            catchError(() => {
                return of([]);
            }),
        );
    }
}
