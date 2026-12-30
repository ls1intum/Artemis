import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';

/** The options of a request whose failure the dialog shows itself, so no error alert pops up for it as well. */
export function ownErrors(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
}

/** The key of the error the server named for a refused request, such as `error.sandboxSuggestionLoopRunning`; undefined if it named none. */
export function errorKeyOf(error: HttpErrorResponse): string | undefined {
    const message = (error.error as { message?: unknown } | null | undefined)?.message;
    return typeof message === 'string' ? message : undefined;
}

/** The message of a refused request: the server's translated explanation, or a generic one. */
export function errorMessage(translateService: TranslateService, error: HttpErrorResponse, fallbackKey: string): string {
    const body = error.error as { title?: string; detail?: string; message?: string; params?: Record<string, unknown> | null } | undefined;
    if (typeof body?.message === 'string' && body.message.startsWith('error.')) {
        const params = typeof body.params === 'object' && body.params !== null ? body.params : undefined;
        const translated: string = translateService.instant(body.message, params);
        if (!translated.startsWith(translationNotFoundMessage)) {
            return translated;
        }
    }
    return body?.title ?? body?.detail ?? translateService.instant(fallbackKey);
}

/**
 * Whether the server answered a request itself, so that it did not do what the request asked for. A gateway that reports a server it could not reach or
 * that answered too late (502, 504) did not hear from the server, which may have done it.
 */
export function answered(error: HttpErrorResponse): boolean {
    return error.status >= 400 && error.status < 600 && error.status !== 502 && error.status !== 504;
}
