import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { GitTokenOverview, GitTokenType } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.model';

@Service()
export class GitTokenOverviewService {
    private readonly http = inject(HttpClient);
    private readonly resourceUrl = 'api/programming/git-tokens';

    /**
     * Loads all student and staff git tokens the current user owns for the token overview. The token secret is never returned.
     */
    getTokens(): Observable<GitTokenOverview[]> {
        return this.http.get<GitTokenOverview[]>(this.resourceUrl);
    }

    /**
     * Revokes (deletes) a single token the current user owns. The next clone-dialog visit transparently re-mints a fresh token.
     *
     * @param tokenType whether the token is a student or staff git token
     * @param gitTokenId the id of the token to revoke
     */
    revokeToken(tokenType: GitTokenType, gitTokenId: number): Observable<void> {
        return this.http.delete<void>(`${this.resourceUrl}/${gitTokenId}`, { params: { tokenType } });
    }
}
