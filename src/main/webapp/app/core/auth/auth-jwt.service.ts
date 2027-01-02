import { Service, inject } from '@angular/core';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Observable, of } from 'rxjs';
import { PublicUserJwtApi } from 'app/openapi/api/public-user-jwt-api';

export interface IAuthServerProvider {
    loginSAML2: (rememberMe: boolean) => Observable<void>;
    logout: () => Observable<void>;
    clearCaches: () => Observable<undefined>;
}

@Service()
export class AuthServerProvider implements IAuthServerProvider {
    private readonly publicUserJwtApi = inject(PublicUserJwtApi);
    private localStorageService = inject(LocalStorageService);
    private sessionStorageService = inject(SessionStorageService);

    loginSAML2(rememberMe: boolean): Observable<void> {
        return this.publicUserJwtApi.authorizeSAML(rememberMe.toString());
    }

    logout(): Observable<void> {
        return this.publicUserJwtApi.logout();
    }

    /**
     * Clears all the caches, should be invoked during logout
     */
    clearCaches(): Observable<undefined> {
        this.localStorageService.clear();
        this.sessionStorageService.clear();
        // The local or session storage might have to be cleared asynchronously in future due to updated browser apis. This is why this method is already acting asynchronous.
        return of(undefined);
    }
}
