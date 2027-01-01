import { SecurityContext, Service, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { DomSanitizer } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { EventManager, EventWithContent } from 'app/foundation/service/event-manager.service';
import { AlertError } from 'app/core/alert/alert-error.model';
import { Subscription } from 'rxjs';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { faCheckCircle } from '@fortawesome/free-solid-svg-icons/faCheckCircle';
import { faExclamationCircle } from '@fortawesome/free-solid-svg-icons/faExclamationCircle';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import type { HttpErrorEvent } from 'app/core/interceptor/errorhandler.interceptor';
import dayjs from 'dayjs/esm';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/** PrimeNG `p-button` severities used by alert action buttons. */
export type AlertButtonSeverity = 'success' | 'danger' | 'warn' | 'info';

export class AlertType {
    public static readonly SUCCESS = new AlertType(faCheckCircle, 'success', 'success');
    public static readonly DANGER = new AlertType(faExclamationCircle, 'danger', 'danger');
    public static readonly WARNING = new AlertType(faExclamationTriangle, 'warning', 'warn');
    public static readonly INFO = new AlertType(faInfoCircle, 'info', 'info');

    private constructor(icon: IconDefinition, containerClassName: string, buttonSeverity: AlertButtonSeverity) {
        this.icon = icon;
        this.containerClassName = containerClassName;
        this.buttonSeverity = buttonSeverity;
    }

    public readonly icon: IconDefinition;
    public readonly containerClassName: string;
    public readonly buttonSeverity: AlertButtonSeverity;
}

interface AlertBase {
    type: AlertType;
    message?: string;
    timeout?: number;
    action?: { readonly label: string; readonly callback: (alert: Alert) => void };
    onClose?: (alert: Alert) => void;
    dismissible?: boolean;
}

export interface AlertCreationProperties extends AlertBase {
    translationKey?: string;
    translationParams?: { [key: string]: unknown };
    disableTranslation?: boolean;
}

interface AlertInternal extends AlertBase {
    close: () => void;
    isOpen: boolean;
    openedAt?: dayjs.Dayjs;
}

export type Alert = Readonly<AlertInternal>;

const DEFAULT_TIMEOUT = 15000;
const DEFAULT_DISMISSIBLE = true;

@Service()
export class AlertService {
    private sanitizer = inject(DomSanitizer);
    private translateService = inject(TranslateService);

    // Signal-backed so the alert overlay re-renders under zoneless change detection when alerts are
    // added or auto-dismissed (e.g. from the setTimeout below or async HTTP error handlers).
    readonly alerts = signal<AlertInternal[]>([]);

    errorListener: Subscription;
    httpErrorListener: Subscription;

    readonly conflictErrorKeysToSkip: string[] = ['cannotRegisterStaff'];
    readonly badRequestErrorKeysToSkip: string[] = ['courseShortNameExists', 'courseRequestShortNameExists'];

    constructor() {
        const eventManager = inject(EventManager);

        this.errorListener = eventManager.subscribe('artemisApp.error', (response: EventWithContent<unknown> | string) => {
            const errorResponse = (response as EventWithContent<AlertError>).content;
            this.addErrorAlert(errorResponse.message, errorResponse.translationKey, errorResponse.translationParams);
        });

        this.httpErrorListener = eventManager.subscribe('artemisApp.httpError', (response: EventWithContent<unknown> | string) => {
            const event = response as HttpErrorEvent;
            const httpErrorResponse = event.content;
            if (httpErrorResponse.error?.skipAlert) {
                return;
            }
            switch (httpErrorResponse.status) {
                // connection refused, server not reachable
                case 0:
                    // The translations come from the same server, so they may be missing as well. The key is in the part that the landing page loads, so only a client that
                    // could not load any translation falls back to English. That is no mistake of the key, so a missing translation is not reported.
                    this.addAlert({
                        type: AlertType.DANGER,
                        message: this.translateIfKnown('global.generic.serverNotReachable') ?? 'Server not reachable',
                        disableTranslation: true,
                    });
                    break;

                case 400:
                    const arr = httpErrorResponse.headers.keys();
                    let errorHeader = null;
                    let entityKey = null;
                    arr.forEach((entry: string) => {
                        if (entry.toLowerCase().endsWith('app-error')) {
                            errorHeader = httpErrorResponse.headers.get(entry);
                        } else if (entry.toLowerCase().endsWith('app-params')) {
                            entityKey = httpErrorResponse.headers.get(entry);
                        }
                    });
                    if (errorHeader && !this.translateService.instant(errorHeader).startsWith(translationNotFoundMessage)) {
                        const entityName = this.translateService.instant('global.menu.entities.' + entityKey);
                        this.addErrorAlert(errorHeader, errorHeader, cloneWith({ entityName }, httpErrorResponse.error?.params ?? {}));
                    } else if (httpErrorResponse.error && httpErrorResponse.error.fieldErrors) {
                        const fieldErrors = httpErrorResponse.error.fieldErrors;
                        for (const fieldError of fieldErrors) {
                            // This is most likely related to server side field validations and gentrifies the error message
                            // to only tell the user that the size is wrong instead of the specific field
                            if (['Min', 'Max', 'DecimalMin', 'DecimalMax'].includes(fieldError.message)) {
                                fieldError.message = 'size';
                            }
                            // convert 'something[14].other[4].id' to 'something[].other[].id' so translations can be written to it
                            const convertedField = fieldError.field.replace(/\[\d*\]/g, '[]');
                            const fieldName = this.translateService.instant('artemisApp.' + fieldError.objectName + '.' + convertedField);
                            this.addErrorAlert('Error on field "' + fieldName + '"', 'error.' + fieldError.message, { fieldName });
                        }
                    } else if (httpErrorResponse.error && httpErrorResponse.error.title) {
                        if (!this.badRequestErrorKeysToSkip.includes(httpErrorResponse.error.errorKey)) {
                            this.addErrorAlert(httpErrorResponse.error.title, httpErrorResponse.error.message, httpErrorResponse.error.params);
                        }
                    }
                    break;

                case 403: {
                    // Some callers explain a denied action locally; preserve their suppression.
                    if (this.conflictErrorKeysToSkip.includes(httpErrorResponse.error?.errorKey)) {
                        break;
                    }
                    const messageKey = httpErrorResponse.error?.message;
                    const translatedMessage = typeof messageKey === 'string' && messageKey ? this.translateService.instant(messageKey, httpErrorResponse.error?.params) : undefined;
                    const hasSpecificTranslation =
                        messageKey !== 'error.http.403' &&
                        typeof translatedMessage === 'string' &&
                        translatedMessage !== messageKey &&
                        !translatedMessage.startsWith(translationNotFoundMessage);
                    if (hasSpecificTranslation) {
                        this.addErrorAlert('Access denied', messageKey, httpErrorResponse.error.params);
                    } else {
                        // A refused background request does not mean the current page itself is forbidden.
                        const fallbackKey = !event.requestMethod
                            ? 'error.http.403'
                            : ['GET', 'HEAD', 'OPTIONS', 'QUERY'].includes(event.requestMethod)
                              ? 'error.http.403Read'
                              : 'error.http.403Action';
                        this.addErrorAlert('You do not have permission to access this content or perform this action.', fallbackKey);
                    }
                    break;
                }

                case 404:
                    // Disabled
                    break;

                case 429: {
                    const seconds = Math.ceil(Number(httpErrorResponse.headers?.get('Retry-After')));
                    if (Number.isFinite(seconds) && seconds > 0) {
                        this.addErrorAlert('Too many requests. Please try again in a few seconds.', 'error.http.429Wait', { seconds });
                    } else {
                        this.addErrorAlert('Too many requests. Please try again later.', 'error.http.429');
                    }
                    break;
                }

                default:
                    if (httpErrorResponse.error && httpErrorResponse.error.title) {
                        this.addAlert({
                            type: AlertType.DANGER,
                            message: httpErrorResponse.error.title,
                            translationKey: httpErrorResponse.error.message,
                            translationParams: httpErrorResponse.error.params,
                            // The instructor needs the listed names on another page, so this message stays until it is closed
                            timeout: httpErrorResponse.error.errorKey === 'reEvaluationIncomplete' ? 0 : undefined,
                        });
                    }
            }
        });
    }

    /**
     * Whether the handling of `artemisApp.httpError` shows an alert for the given rejected request. A caller that reports a rejection itself uses this
     * to avoid showing the same failure twice. It decides like the listener in the constructor, branch by branch, so change both together.
     */
    showsHttpErrorAlert(httpErrorResponse: HttpErrorResponse): boolean {
        if (httpErrorResponse.error?.skipAlert) {
            return false;
        }
        switch (httpErrorResponse.status) {
            case 0:
                return true;
            case 400: {
                let errorHeader: string | null = null;
                for (const entry of httpErrorResponse.headers?.keys() ?? []) {
                    if (entry.toLowerCase().endsWith('app-error')) {
                        errorHeader = httpErrorResponse.headers.get(entry);
                    }
                }
                if (errorHeader && !this.translateService.instant(errorHeader).startsWith(translationNotFoundMessage)) {
                    return true;
                }
                if (httpErrorResponse.error?.fieldErrors) {
                    // One alert per field error, so none for an empty list.
                    return Array.isArray(httpErrorResponse.error.fieldErrors) && httpErrorResponse.error.fieldErrors.length > 0;
                }
                if (httpErrorResponse.error?.title) {
                    return !this.badRequestErrorKeysToSkip.includes(httpErrorResponse.error.errorKey);
                }
                return false;
            }
            case 403:
                return !this.conflictErrorKeysToSkip.includes(httpErrorResponse.error?.errorKey);
            case 404:
                return false;
            case 429:
                return true;
            default:
                return !!httpErrorResponse.error?.title;
        }
    }

    closeAll(): void {
        [...this.alerts()].forEach((alert) => alert.close());
    }

    get(): Alert[] {
        return this.alerts();
    }

    /**
     * Adds alert to alerts array and returns added alert.
     * @param alert   Alert specification to add. If `timeout` or `dismissible` is missing then applying default value.
     *                Set timeout to zero to disable timeout
     * @returns       Added alert
     */
    addAlert(alert: AlertCreationProperties): Alert {
        // Defensive copy to prevent overwrites
        const alertInternal: AlertInternal = {
            type: alert.type,
            message: alert.message,
            timeout: alert.timeout,
            action: alert.action,
            onClose: alert.onClose,
            dismissible: alert.dismissible,
            isOpen: false,
            close: () => {
                alertInternal.isOpen = false;
                if (this.alerts().includes(alertInternal)) {
                    this.alerts.update((alerts) => alerts.filter((existingAlert) => existingAlert !== alertInternal));
                    if (alertInternal.onClose) {
                        alertInternal.onClose(alertInternal);
                    }
                }
            },
        };

        // Callers may forward a server or error field typed `any`, which is not necessarily a string. ngx-translate throws on a key that is not a string.
        // in case a translation key is defined, we use it to create the message
        // Note: in most cases, our code passes the translation key as message
        const translationKey: unknown = alert.translationKey || alert.message;
        if (!alert.disableTranslation && translationKey) {
            if (typeof translationKey !== 'string') {
                alertInternal.message = String(alert.message ?? '');
            } else {
                const translatedMessage = this.translateService.instant(translationKey, alert.translationParams);

                const translationFound = !translatedMessage.startsWith(translationNotFoundMessage);
                if (translationFound) {
                    alertInternal.message = translatedMessage;
                } else {
                    // Report the unknown translation key. A text with whitespace cannot be a key: some callers pass an English text or the message of a failed
                    // request as `message`, which is shown as it is and is no missing translation.
                    if (!/\s/.test(translationKey)) {
                        captureException(new Error('Unknown translation key: ' + translationKey));
                    }

                    // Fallback to displaying the translation key
                    // Keeping the original message if it exists in case the message field is supplied with a default english version, and
                    // the translationKey field is used for translations
                    if (!alert.message) {
                        alertInternal.message = translationKey;
                    }
                }
            }
        }

        alertInternal.message = this.sanitizer.sanitize(SecurityContext.HTML, alertInternal.message ?? '') ?? '';
        alertInternal.timeout = alertInternal.timeout ?? DEFAULT_TIMEOUT;
        alertInternal.dismissible = alertInternal.dismissible ?? DEFAULT_DISMISSIBLE;
        if (alertInternal.action) {
            alertInternal.action = {
                label: this.sanitizer.sanitize(SecurityContext.HTML, this.translateService.instant(alertInternal.action.label) ?? '') ?? '',
                callback: alertInternal.action.callback,
            };
        }

        if (alert.message) {
            alertInternal.isOpen = true;
            alertInternal.openedAt = dayjs();

            // Due to duplicate alerts spawned by the global http error interceptor and some components,
            // we prevent more than one alert with the same content to be spawned within 50 milliseconds.
            // If such an alert already exists, we return the old one instead.
            const olderAlertWithIdenticalContent: AlertInternal | undefined = this.alerts().find(
                (otherAlert) => alertInternal.message === otherAlert.message && Math.abs(alertInternal.openedAt!.diff(otherAlert.openedAt, 'ms')) <= 50,
            );
            if (olderAlertWithIdenticalContent) {
                return olderAlertWithIdenticalContent;
            }

            this.alerts.update((alerts) => [alertInternal, ...alerts]);

            if (alertInternal.timeout > 0) {
                setTimeout(() => {
                    alertInternal.close();
                }, alertInternal.timeout);
            }
        }

        return alertInternal;
    }

    success(message: string, translationParams?: { [key: string]: unknown }): Alert {
        return this.addAlert({
            type: AlertType.SUCCESS,
            message,
            translationParams,
        });
    }

    error(message: string, translationParams?: { [key: string]: unknown }): Alert {
        return this.addAlert({
            type: AlertType.DANGER,
            message,
            translationParams,
        });
    }

    warning(message: string, translationParams?: { [key: string]: unknown }): Alert {
        return this.addAlert({
            type: AlertType.WARNING,
            message,
            translationParams,
        });
    }

    info(message: string, translationParams?: { [key: string]: unknown }): Alert {
        return this.addAlert({
            type: AlertType.INFO,
            message,
            translationParams,
        });
    }

    /** The translation of the key, or undefined if the translations do not contain it, for example because they have not been loaded. */
    private translateIfKnown(translationKey: string): string | undefined {
        const translated = this.translateService.instant(translationKey);
        return translated.startsWith(translationNotFoundMessage) ? undefined : translated;
    }

    addErrorAlert(message?: string, translationKey?: string, translationParams?: { [key: string]: unknown }): void {
        // Some callers forward a server error field that is typed `any`, so it may not actually be a string at
        // runtime; coerce defensively before display.
        if (message && typeof message !== 'string') {
            message = String(message);
        }
        this.addAlert({ type: AlertType.DANGER, message, translationKey, translationParams });
    }
}
