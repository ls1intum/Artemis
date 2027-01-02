import { HttpContext } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { catchError, of, switchMap } from 'rxjs';

import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxStatus } from 'app/openapi/model/sandbox-status';

const STATUS_SEVERITIES = {
    [SandboxStatus.Configured]: 'success',
    [SandboxStatus.Inactive]: 'secondary',
    [SandboxStatus.Misconfigured]: 'danger',
    [SandboxStatus.Unsupported]: 'warn',
} as const;

/** One line of the exercise form: the state of the sandbox and a link to the page of the security policies, where it is changed. */
@Component({
    selector: 'jhi-sandbox-summary',
    templateUrl: './sandbox-summary.component.html',
    imports: [RouterLink, FaIconComponent, TumAetUiButtonDirective, TumAetUiTagComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxSummaryComponent {
    private readonly sandboxApi = inject(SandboxApi);

    protected readonly SandboxStatus = SandboxStatus;
    protected readonly STATUS_SEVERITIES = STATUS_SEVERITIES;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;

    readonly exerciseId = input.required<number>();

    /** Undefined while it loads or if that failed; the line then shows only the link, and the page behind it reports the error. */
    protected readonly configuration = toSignal(
        toObservable(this.exerciseId).pipe(
            switchMap((exerciseId) =>
                this.sandboxApi.getConfiguration(exerciseId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).pipe(catchError(() => of(undefined))),
            ),
        ),
    );
    protected readonly policyCount = computed(() => this.configuration()?.policyFiles?.length ?? 0);
    protected readonly policyCountKey = computed(() => 'artemisApp.sandbox.summary.' + (this.policyCount() === 1 ? 'policy' : 'policies'));
}
