import { Service } from '@angular/core';
import { BaseApiHttpService } from 'app/foundation/service/base-api-http.service';

/** An active login of the current user. */
export interface UserSessionDTO {
    id: string;
    createdAt: string;
    /** The browser or app of the login. Missing if the server did not recognise it. */
    clientName?: string;
    /** Whether this is the session of this browser. */
    current: boolean;
}

@Service()
export class UserSessionApiService extends BaseApiHttpService {
    private readonly basePath = 'account/sessions';

    async getSessions(): Promise<UserSessionDTO[]> {
        return await this.get<UserSessionDTO[]>(this.basePath);
    }

    async endSession(sessionId: string): Promise<void> {
        return await this.delete(`${this.basePath}/${sessionId}`);
    }

    async endAllSessions(): Promise<void> {
        return await this.delete(this.basePath);
    }
}
