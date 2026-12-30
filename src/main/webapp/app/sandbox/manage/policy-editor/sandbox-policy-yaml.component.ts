import { Component, computed, effect, input, output, signal, untracked } from '@angular/core';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { EditorPolicy } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** Which version of the file is shown. */
type YamlView = 'committed' | 'unsaved';

const PREFIX = 'artemisApp.sandbox.editor.yaml';

/**
 * Shows the YAML file of a security policy read-only, as committed or with the unsaved changes. The keys are the field names
 * Ares reads, so an instructor can relate the editor to the documentation of Ares. The file can only be changed through the editor.
 */
@Component({
    selector: 'jhi-sandbox-policy-yaml',
    templateUrl: './sandbox-policy-yaml.component.html',
    host: { class: 'block' },
    imports: [TumAetUiButtonDirective, TumAetUiProgressSpinnerComponent, TumAetUiMessageComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxPolicyYamlComponent {
    protected readonly faCircleInfo = faCircleInfo;
    /** The tab index of the horizontally scrolling YAML source: it takes keyboard focus, so keyboard users can scroll it too. */
    protected readonly scrollableRegionTabIndex = 0;

    readonly policy = input.required<EditorPolicy>();
    /** The content with the unsaved changes, rendered by the server; undefined while it renders. */
    readonly unsavedContent = input<string | undefined>(undefined);
    /** Whether the server could not render the unsaved changes, e.g. because they are incomplete. */
    readonly unsavedFailed = input(false);
    readonly commitHash = input<string | undefined>(undefined);

    /** Asks the editor to render the policy with its unsaved changes. */
    readonly unsavedRequested = output<void>();

    readonly view = signal<YamlView>('unsaved');

    /** The committed content; undefined for a new policy. */
    private readonly committedContent = computed(() => this.policy().file?.content);

    readonly viewOptions = computed((): { value: YamlView; labelKey: string; disabled: boolean }[] => [
        { value: 'committed', labelKey: `${PREFIX}.committed`, disabled: this.committedContent() === undefined },
        { value: 'unsaved', labelKey: `${PREFIX}.unsaved`, disabled: false },
    ]);

    readonly shownContent = computed(() => (this.view() === 'unsaved' ? this.unsavedContent() : this.committedContent()));

    constructor() {
        // Another policy, or the same one after a change, is rendered again.
        effect(() => {
            this.policy();
            untracked(() => {
                this.view.set('unsaved');
                this.unsavedRequested.emit();
            });
        });
    }
}
