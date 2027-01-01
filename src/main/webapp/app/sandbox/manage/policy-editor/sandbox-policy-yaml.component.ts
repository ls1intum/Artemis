import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faUpload } from '@fortawesome/free-solid-svg-icons/faUpload';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Subscription, from, switchMap } from 'rxjs';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxPolicy } from 'app/openapi/model/sandbox-policy';
import { PolicyDocument, toPolicyDocument } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { EditorPolicy } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** Which version of the file is shown. */
type YamlView = 'committed' | 'unsaved';

/** What became of the last import. */
interface ImportNotice {
    key: string;
    params: { file: string; line?: number };
    failed: boolean;
}

const PREFIX = 'artemisApp.sandbox.editor.yaml';

/** The largest policy file Artemis reads. */
const MAX_POLICY_SIZE = 256 * 1024;

/**
 * Shows the YAML file of a security policy read-only, as committed or with the unsaved changes. The keys are the field names Ares reads, so an instructor
 * can relate the editor to the documentation of Ares. Export downloads the shown version. Import takes over the settings of a policy file as unsaved changes.
 */
@Component({
    selector: 'jhi-sandbox-policy-yaml',
    templateUrl: './sandbox-policy-yaml.component.html',
    host: { class: 'block' },
    imports: [
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiProgressSpinnerComponent,
        TumAetUiMessageComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class SandboxPolicyYamlComponent {
    private readonly policyApi = inject(SandboxPolicyApi);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faDownload = faDownload;
    protected readonly faUpload = faUpload;
    /** The tab index of the horizontally scrolling YAML source: it takes keyboard focus, so keyboard users can scroll it too. */
    protected readonly scrollableRegionTabIndex = 0;

    readonly exerciseId = input<number | undefined>(undefined);
    readonly policy = input.required<EditorPolicy>();
    /** The file name an export gets. */
    readonly fileName = input('');
    readonly disabled = input(false);
    /** The content with the unsaved changes, rendered by the server; undefined while it renders. */
    readonly unsavedContent = input<string | undefined>(undefined);
    /** Whether the server could not render the unsaved changes, e.g. because they are incomplete. */
    readonly unsavedFailed = input(false);
    readonly commitHash = input<string | undefined>(undefined);

    /** Asks the editor to render the policy with its unsaved changes. */
    readonly unsavedRequested = output<void>();
    /** Emits the document of an imported file. */
    readonly imported = output<PolicyDocument>();

    readonly view = signal<YamlView>('unsaved');
    readonly importing = signal(false);
    readonly importNotice = signal<ImportNotice | undefined>(undefined);
    private importRequest?: Subscription;
    private shownPolicyId?: string;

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
            const policy = this.policy();
            untracked(() => {
                // A file that is still being read was chosen for the policy as it was before.
                this.importRequest?.unsubscribe();
                this.importing.set(false);
                if (policy.id !== this.shownPolicyId) {
                    this.shownPolicyId = policy.id;
                    this.importNotice.set(undefined);
                }
                this.view.set('unsaved');
                this.unsavedRequested.emit();
            });
        });
    }

    /** Downloads the version that is shown. */
    protected exportShown(): void {
        const content = this.shownContent();
        if (content === undefined) {
            return;
        }
        const url = URL.createObjectURL(new Blob([content], { type: 'application/yaml' }));
        const link = document.createElement('a');
        link.href = url;
        link.download = this.fileName() || 'SecurityPolicy.yaml';
        link.click();
        URL.revokeObjectURL(url);
    }

    protected onFileSelected(event: Event): void {
        const fileInput = event.target as HTMLInputElement;
        const file = fileInput.files?.[0];
        // Choosing the same file again, e.g. after correcting it, is a change as well.
        fileInput.value = '';
        const exerciseId = this.exerciseId();
        if (!file || exerciseId === undefined || this.disabled()) {
            return;
        }
        this.importNotice.set(undefined);
        if (file.size > MAX_POLICY_SIZE) {
            this.showNotice('importProblem.TOO_LARGE', file, true);
            return;
        }
        this.importing.set(true);
        this.importRequest = from(file.text())
            .pipe(
                switchMap((content) => this.policyApi.readPolicyFile(exerciseId, { content })),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (policy) => this.applyImport(file, policy),
                error: () => {
                    this.importing.set(false);
                    this.showNotice('importFailed', file, true);
                },
            });
    }

    private applyImport(file: File, policy: SandboxPolicy): void {
        this.importing.set(false);
        if (!policy.document) {
            // Without a line, e.g. for a file with several YAML documents, there is no error to point to.
            const reason = policy.readOnlyReason === 'YAML_ERROR' && !policy.errorLine ? undefined : policy.readOnlyReason;
            this.showNotice(`importProblem.${reason ?? 'UNSUPPORTED_CONTENT'}`, file, true, policy.errorLine);
        } else if (!this.disabled()) {
            // While the editor is locked, e.g. for a reload that replaces the policies, nothing is changed.
            this.showNotice('imported', file, false);
            this.imported.emit(toPolicyDocument(policy.document));
        }
    }

    private showNotice(key: string, file: File, failed: boolean, line?: number): void {
        this.importNotice.set({ key, params: { file: file.name, line }, failed });
    }
}
