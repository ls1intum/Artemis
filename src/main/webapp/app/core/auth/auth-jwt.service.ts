import { Service, inject } from '@angular/core';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { Location } from '@angular/common';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Observable, of } from 'rxjs';
import { PublicUserJwtApi } from 'app/openapi/api/public-user-jwt-api';
import { Login } from 'app/openapi/model/login';

export interface IAuthServerProvider {
    login: (credentials: Login) => Observable<object>;
    loginSAML2: (rememberMe: boolean) => Observable<void>;
    loginOIDC: (rememberMe: boolean) => Observable<object>;
    logout: () => Observable<void>;
    clearCaches: () => Observable<undefined>;
}

@Service()
export class AuthServerProvider implements IAuthServerProvider {
    private readonly publicUserJwtApi = inject(PublicUserJwtApi);
    private localStorageService = inject(LocalStorageService);
    private sessionStorageService = inject(SessionStorageService);
    private location = inject(Location);

    login(credentials: Login): Observable<object> {
        return this.publicUserJwtApi.authenticate(credentials);
    }

    loginSAML2(rememberMe: boolean): Observable<void> {
        return this.publicUserJwtApi.authorizeSAML(rememberMe.toString());
    }

    loginOIDC(rememberMe: boolean): Observable<object> {
        const isRememberMeEnabled = rememberMe === true ? 'true' : 'false';
        window.location.href = window.location.origin + this.location.prepareExternalUrl(`/oauth2/authorization/oidc?rememberMe=${isRememberMeEnabled}`);
        return of({});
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
