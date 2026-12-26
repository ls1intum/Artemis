import { Component, computed, effect, input, model, output, signal, untracked } from '@angular/core';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { fileNameOf } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** Which content the dialog shows. */
type YamlView = 'committed' | 'unsaved';

const PREFIX = 'artemisApp.sandbox.editor.yaml';

/**
 * Shows the YAML file of a security policy read-only, as committed or with the unsaved changes. The keys are the field names
 * Ares reads, so an instructor can relate the editor to the documentation of Ares. The file can only be changed through the editor.
 */
@Component({
    selector: 'jhi-sandbox-yaml-dialog',
    templateUrl: './sandbox-yaml-dialog.component.html',
    host: { class: 'block' },
    imports: [TumAetUiDialogComponent, TumAetUiButtonDirective, TumAetUiProgressSpinnerComponent, TumAetUiMessageComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxYamlDialogComponent {
    protected readonly faCircleInfo = faCircleInfo;
    /** The tab index of the horizontally scrolling YAML source: it takes keyboard focus, so keyboard users can scroll it too. */
    protected readonly scrollableRegionTabIndex = 0;

    readonly visible = model(false);
    readonly policyPath = input('');
    readonly label = input('');
    /** The committed content; undefined for a new policy. */
    readonly committedContent = input<string | undefined>(undefined);
    /** The content with the unsaved changes, rendered by the server; undefined while it renders. */
    readonly unsavedContent = input<string | undefined>(undefined);
    /** Whether the server could not render the unsaved changes, e.g. because they are incomplete. */
    readonly unsavedFailed = input(false);
    readonly commitHash = input<string | undefined>(undefined);

    /** Asks the editor to render the unsaved changes, which it does once per change. */
    readonly unsavedRequested = output<void>();

    readonly view = signal<YamlView>('unsaved');

    readonly viewOptions = computed((): { value: YamlView; labelKey: string; disabled: boolean }[] => [
        { value: 'committed', labelKey: `${PREFIX}.committed`, disabled: this.committedContent() === undefined },
        { value: 'unsaved', labelKey: `${PREFIX}.unsaved`, disabled: false },
    ]);

    readonly shownContent = computed(() => (this.view() === 'unsaved' ? this.unsavedContent() : this.committedContent()));

    readonly fileName = computed(() => fileNameOf(this.policyPath()));

    constructor() {
        effect(() => {
            if (this.visible()) {
                untracked(() => this.setView('unsaved'));
            }
        });
    }

    protected setView(view: YamlView): void {
        this.view.set(view);
        if (view === 'unsaved' && this.unsavedContent() === undefined) {
            this.unsavedRequested.emit();
        }
    }
}
