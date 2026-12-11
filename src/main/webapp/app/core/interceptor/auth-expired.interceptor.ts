import { Injectable, inject } from '@angular/core';
import { HttpContextToken, HttpErrorResponse, HttpEvent, HttpHandler, HttpInterceptor, HttpRequest } from '@angular/common/http';
import { Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import { LoginService } from 'app/core/login/login.service';
import { Router } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

/**
 * Set on a request whose caller expects some 401 answers and handles them itself, for example a challenge to sign in another way. For an answer the predicate accepts,
 * the user is neither logged out nor sent to the sign-in page, and no error alert pops up.
 */
export const EXPECTED_AUTHENTICATION_CHALLENGE = new HttpContextToken<(error: HttpErrorResponse) => boolean>(() => () => false);

@Injectable()
export class AuthExpiredInterceptor implements HttpInterceptor {
    private loginService = inject(LoginService);
    private sessionStorageService = inject(SessionStorageService);
    private router = inject(Router);
    private accountService = inject(AccountService);

    /**
     * Identifies and handles a given HTTP request. If the request's error status is 401, the current user will be logged out.
     * @param request The outgoing request object to handle.
     * @param next The next interceptor in the chain, or the server
     * if no interceptors remain in the chain.
     * @returns An observable of the event stream.
     */
    intercept(request: HttpRequest<unknown>, next: HttpHandler): Observable<HttpEvent<unknown>> {
        return next.handle(request).pipe(
            tap({
                error: (err: unknown) => {
                    if (err instanceof HttpErrorResponse) {
                        if (err.status === 401 && request.context?.get(EXPECTED_AUTHENTICATION_CHALLENGE)(err)) {
                            return;
                        }
                        if (err.status === 401 && this.accountService.isAuthenticated()) {
                            // save the url before the logout navigates to another page in a constant
                            const currentUrl = this.router.routerState.snapshot.url;
                            if (err.error?.errorKey === 'sessionOutdated') {
                                // the token is still valid, so the cookie has to be cleared on the server, otherwise the sign-in page would authenticate the user again
                                // the login service stores the url once that logout finished, because the logout clears the session storage
                                this.loginService.logoutWithServerSession(currentUrl);
                                return;
                            }
                            this.loginService.logout(false);

                            // TODO: logging out the user automatically interferes with the canDeactivate functionality.
                            // In such a case the error message should be different or we should even send one additional message to the user
                            // store url so that the user could navigate directly to it after login
                            // store the url in the session storage after the logout, because the logout will redirect the user
                            this.sessionStorageService.store('previousUrl', currentUrl);
                        }
                    }
                },
            }),
        );
    }
}
