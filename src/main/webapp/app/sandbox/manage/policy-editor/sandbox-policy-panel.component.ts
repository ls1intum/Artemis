import { Component, computed, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCode } from '@fortawesome/free-solid-svg-icons/faCode';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { faTrashCan } from '@fortawesome/free-regular-svg-icons/faTrashCan';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { SandboxHelpComponent } from 'app/sandbox/manage/policy-editor/sandbox-help.component';
import { PolicyDocument } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { SandboxResourceAccessComponent } from 'app/sandbox/manage/policy-editor/sandbox-resource-access.component';
import { SandboxTestCasesComponent } from 'app/sandbox/manage/policy-editor/sandbox-test-cases.component';
import { EditorPolicy, PolicyChangeSummary, countKey, fileNameOf, withAssignment, withWholeClassKept } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** The boxes of a policy, which open and close on their own. */
type PolicyBox = 'resources' | 'tests';

/** Numbers the panels of the page, see {@link SandboxPolicyPanelComponent.idPrefix}. */
let panelCounter = 0;

const PREFIX = 'artemisApp.sandbox.editor.policy';

/**
 * One security policy of the policy editor: its file and unsaved changes in the header, its name, the supervised code it applies to, and the boxes Allow
 * Resource Access and Assign Test Cases. A policy the editor cannot keep completely is shown read-only, with the reason.
 */
@Component({
    selector: 'jhi-sandbox-policy-panel',
    templateUrl: './sandbox-policy-panel.component.html',
    styleUrl: './sandbox-policy-editor.scss',
    imports: [
        FormsModule,
        TumAetUiPanelComponent,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiTagComponent,
        TumAetUiMessageComponent,
        TumAetUiTooltipDirective,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxHelpComponent,
        SandboxResourceAccessComponent,
        SandboxTestCasesComponent,
    ],
})
export class SandboxPolicyPanelComponent {
    protected readonly faCode = faCode;
    protected readonly faLock = faLock;
    protected readonly faTrashCan = faTrashCan;

    readonly policy = input.required<EditorPolicy>();
    readonly summary = input.required<PolicyChangeSummary>();
    /** The translation keys of the tooltips of the change counts of the policy and of its boxes, in the singular for exactly one change. */
    protected readonly changesHelpKeys = computed(() => {
        const summary = this.summary();
        return {
            policy: countKey(`${PREFIX}.changesHelp`, summary.total),
            resources: countKey(`${PREFIX}.boxChangesHelp`, summary.restrictions),
            tests: countKey(`${PREFIX}.boxChangesHelp`, summary.testCases + summary.testClasses),
        };
    });
    /** The path the policy is saved to with the unsaved changes. */
    readonly policyPath = input('');
    readonly structure = input<SandboxTestStructure | undefined>(undefined);
    /** Whether loading the test structure failed. */
    readonly structureFailed = input(false);
    /** The label of the policy that captures each test of the other policies. */
    readonly otherTests = input<Map<string, string>>(new Map());
    readonly disabled = input(false);

    readonly policyChange = output<EditorPolicy>();
    /** Emits when the instructor opens the YAML file of the policy. */
    readonly viewYaml = output<void>();
    readonly deleteRequested = output<void>();
    readonly structureRequested = output<void>();

    readonly collapsed = signal(true);
    readonly boxCollapsed = signal<Record<PolicyBox, boolean>>({ resources: true, tests: true });

    readonly working = computed(() => this.policy().working);
    readonly fileName = computed(() => fileNameOf(this.policyPath()) || fileNameOf(this.policy().file?.policyPath ?? ''));
    readonly readOnly = computed(() => !this.policy().working);
    /** The id prefix of the fields of this policy, unique per panel, so the labels of two panels never point to each other's controls. */
    readonly idPrefix = signal(`sandboxPolicy${++panelCounter}`);

    protected setBoxCollapsed(box: PolicyBox, collapsed: boolean): void {
        this.boxCollapsed.update((boxes) => cloneWith(boxes, { [box]: collapsed }));
    }

    protected onNameChange(name: string): void {
        this.policyChange.emit(cloneWith(this.policy(), { name }));
    }

    protected onDocumentChange(document: PolicyDocument): void {
        this.policyChange.emit(cloneWith(this.policy(), { working: document }));
    }

    protected onAssignmentChange(change: { tests: string[]; extraClasses: string[] }): void {
        this.policyChange.emit(withAssignment(this.policy(), change.tests, change.extraClasses));
    }

    protected onWholeClassKept(testClass: string): void {
        this.policyChange.emit(withWholeClassKept(this.policy(), testClass));
    }
}
