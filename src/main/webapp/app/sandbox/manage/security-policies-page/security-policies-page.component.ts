import { Component, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { TranslateService } from '@ngx-translate/core';
import { map } from 'rxjs';

import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { SandboxConfigurationCardComponent } from 'app/sandbox/manage/sandbox-configuration-card/sandbox-configuration-card.component';

/** The page of a Java exercise on which editors switch the sandbox on or off, choose its version and edit the security policies. */
@Component({
    selector: 'jhi-security-policies-page',
    templateUrl: './security-policies-page.component.html',
    imports: [RouterLink, FaIconComponent, TranslateDirective, SandboxConfigurationCardComponent],
    host: { '(window:beforeunload)': 'unloadNotification($event)' },
})
export class SecurityPoliciesPageComponent implements ComponentCanDeactivate {
    private readonly route = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);

    protected readonly faChevronLeft = faChevronLeft;

    protected readonly exercise = toSignal(this.route.data.pipe(map(({ exercise }) => exercise as ProgrammingExercise)));

    private readonly card = viewChild(SandboxConfigurationCardComponent);

    /** The policies are saved only after a review, so the page asks before it is left while they have unsaved changes. */
    canDeactivate(): boolean {
        return !this.card()?.hasUnsavedPolicyChanges();
    }

    get canDeactivateWarning(): string {
        return this.translateService.instant('artemisApp.sandbox.editor.leaveWarning');
    }

    /** Asks before the browser reloads or closes the page while the policies have unsaved changes. */
    protected unloadNotification(event: BeforeUnloadEvent): void {
        if (!this.canDeactivate()) {
            event.preventDefault();
        }
    }
}
