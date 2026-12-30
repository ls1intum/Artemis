import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faTrashCan } from '@fortawesome/free-regular-svg-icons/faTrashCan';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabPanelComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxTestBehavior } from 'app/openapi/model/sandbox-test-behavior';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { SandboxHelpComponent } from 'app/sandbox/manage/policy-editor/sandbox-help.component';
import { PolicyDocument } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { SandboxPolicyYamlComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-yaml.component';
import { SandboxResourceAccessComponent } from 'app/sandbox/manage/policy-editor/sandbox-resource-access.component';
import { SandboxTestBehaviorComponent } from 'app/sandbox/manage/policy-editor/sandbox-test-behavior.component';
import { SandboxTestCasesComponent } from 'app/sandbox/manage/policy-editor/sandbox-test-cases.component';
import { EditorPolicy, PolicyChangeSummary, fileNameOf, withAssignment, withImported } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

const TABS = ['access', 'tests', 'behavior', 'yaml'] as const;
type PolicyTab = (typeof TABS)[number];

/**
 * The selected security policy of the policy editor: its name, file and supervised code, and the tabs for the resources it permits, the tests assigned to it,
 * how those tests behave, and its YAML file. A policy the editor cannot keep completely is shown read-only, with its file only.
 */
@Component({
    selector: 'jhi-sandbox-policy-panel',
    templateUrl: './sandbox-policy-panel.component.html',
    host: { class: 'block' },
    imports: [
        FormsModule,
        NgTemplateOutlet,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiTagComponent,
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TumAetUiTabPanelComponent,
        TumAetUiTooltipDirective,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxHelpComponent,
        SandboxPolicyYamlComponent,
        SandboxResourceAccessComponent,
        SandboxTestBehaviorComponent,
        SandboxTestCasesComponent,
    ],
})
export class SandboxPolicyPanelComponent {
    protected readonly faPen = faPen;
    protected readonly faTrashCan = faTrashCan;
    protected readonly nameId = 'sandboxPolicyName';

    readonly exerciseId = input<number | undefined>(undefined);
    readonly policy = input.required<EditorPolicy>();
    readonly summary = input.required<PolicyChangeSummary>();
    /** The path the policy is saved to with the unsaved changes. */
    readonly policyPath = input('');
    readonly structure = input<SandboxTestStructure | undefined>(undefined);
    /** Whether loading the test structure failed. */
    readonly structureFailed = input(false);
    /** The label of the policy that captures each test of the other policies. */
    readonly otherTests = input<Map<string, string>>(new Map());
    readonly disabled = input(false);
    /** Whether the pinned Ares version reads test behavior settings. */
    readonly behaviorAvailable = input(false);
    readonly frameworkVersion = input<string | undefined>(undefined);
    /** The short hash of the commit the policy was loaded from. */
    readonly commitHash = input<string | undefined>(undefined);
    /** The YAML with the unsaved changes; undefined while it renders. */
    readonly unsavedYaml = input<string | undefined>(undefined);
    readonly unsavedYamlFailed = input(false);

    readonly policyChange = output<EditorPolicy>();
    readonly unsavedYamlRequested = output<void>();
    readonly deleteRequested = output<void>();
    readonly structureRequested = output<void>();

    readonly activeTab = signal<PolicyTab>('access');
    readonly tabs = computed(() => {
        const { restrictions, testCases, testClasses, behavior } = this.summary();
        const changes: Record<PolicyTab, number> = { access: restrictions, tests: testCases + testClasses, behavior, yaml: 0 };
        return TABS.map((value) => ({ value, changes: changes[value] }));
    });
    /** Whether the name is being edited; choosing another policy ends it. */
    readonly renaming = linkedSignal({ source: () => this.policy().id, computation: () => false });
    protected readonly nameDraft = signal('');

    readonly working = computed(() => this.policy().working);
    readonly fileName = computed(() => fileNameOf(this.policyPath()) || fileNameOf(this.policy().file?.policyPath ?? ''));
    readonly readOnly = computed(() => !this.policy().working);

    protected onTabChange(value: string | number | undefined): void {
        const tab = TABS.find((candidate) => candidate === value);
        if (tab) {
            this.activeTab.set(tab);
        }
    }

    protected startRenaming(): void {
        this.nameDraft.set(this.policy().name);
        this.renaming.set(true);
    }

    protected applyName(): void {
        const name = this.nameDraft().trim();
        if (name && !this.disabled()) {
            this.policyChange.emit(cloneWith(this.policy(), { name }));
            this.renaming.set(false);
        }
    }

    protected onDocumentChange(document: PolicyDocument): void {
        this.policyChange.emit(cloneWith(this.policy(), { working: document }));
    }

    protected onBehaviorChange(document: PolicyDocument, testBehavior: SandboxTestBehavior | undefined): void {
        this.onDocumentChange(cloneWith(document, { testBehavior }));
    }

    protected onAssignmentChange(change: { tests: string[]; extraClasses: string[] }): void {
        this.policyChange.emit(withAssignment(this.policy(), change.tests, change.extraClasses));
    }

    protected onImported(document: PolicyDocument): void {
        this.policyChange.emit(withImported(this.policy(), document));
    }
}
