import { Component } from '@angular/core';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-code-editor-repository-is-locked',
    template: `
        <span
            id="repository-locked-warning"
            class="locked-container flex items-center rounded-[0.15rem] bg-state-warning px-[0.65em] py-[0.35em] text-sm leading-none font-bold whitespace-nowrap text-(--tumaet-ui-state-warning-contrast)"
        >
            <fa-icon [icon]="faInfoCircle" size="lg" />
            <span
                class="ms-2"
                jhiTranslate="artemisApp.programmingExercise.repositoryIsLocked.title"
                [tumAetUiTooltip]="'artemisApp.programmingExercise.repositoryIsLocked.tooltip' | artemisTranslate"
            >
                The due date has passed, your repository is locked. You can still read the code but not make any changes to it.
            </span>
        </span>
    `,
    imports: [FaIconComponent, TranslateDirective, TumAetUiTooltipDirective, ArtemisTranslatePipe],
})
export class CodeEditorRepositoryIsLockedComponent {
    // Icons
    faInfoCircle = faInfoCircle;
}
