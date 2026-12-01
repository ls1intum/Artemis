import { Component, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';

/** Temporary presentation for users who still hold a deprecated personal VCS access token. */
@Component({
    selector: 'jhi-personal-vcs-access-token-nudge',
    imports: [TranslateDirective, TranslatePipe, TumAetUiButtonComponent, TumAetUiDialogComponent],
    templateUrl: './personal-vcs-access-token-nudge.component.html',
})
export class PersonalVcsAccessTokenNudgeComponent {
    private readonly userNudgeCoordinator = inject(UserNudgeCoordinatorService);

    readonly visible = signal(true);

    dismiss(): void {
        this.userNudgeCoordinator.dismissActiveNudge();
    }
}
