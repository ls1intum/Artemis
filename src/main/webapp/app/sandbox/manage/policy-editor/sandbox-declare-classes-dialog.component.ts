import { Component, computed, effect, input, model, output, signal, untracked } from '@angular/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { listChanges } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** A class of the tests repository that the dialog offers. */
interface ClassOption {
    qualifiedName: string;
    simpleName: string;
    /** Whether test cases of it are assigned, which declares it; it cannot be removed here. */
    assigned: boolean;
    /** Whether it has no test cases, e.g. a helper. */
    helper: boolean;
}

/**
 * Declares the classes of the tests repository that Ares treats as test code for a policy, e.g. helpers without test cases. The classes of assigned test
 * cases are always declared, so they are locked here.
 */
@Component({
    selector: 'jhi-sandbox-declare-classes-dialog',
    templateUrl: './sandbox-declare-classes-dialog.component.html',
    imports: [
        TumAetUiDialogComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiSearchFieldComponent,
        TumAetUiProgressSpinnerComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class SandboxDeclareClassesDialogComponent {
    readonly visible = model(false);
    /** The classes of the tests repository; undefined while they load. */
    readonly structure = input<SandboxTestStructure | undefined>(undefined);
    /** Whether loading them failed; the dialog then offers to load them again. */
    readonly structureFailed = input(false);
    /** The file of the policy, which the description names. */
    readonly policyFile = input('');
    /** The classes declared because test cases of them are assigned. */
    readonly assignedClasses = input<string[]>([]);
    /** The classes declared on their own. */
    readonly extraClasses = input<string[]>([]);
    /** Whether the editor is locked, so nothing can be applied. */
    readonly locked = input(false);

    /** Emits the classes declared on their own afterwards. */
    readonly applied = output<string[]>();
    readonly structureRequested = output<void>();

    readonly search = signal('');
    readonly selection = signal<ReadonlySet<string>>(new Set());

    /** The classes that match the search, by package. A declared class that the repository no longer has is listed too, so it can be removed. */
    readonly packages = computed(() => {
        const testClasses = this.structure()?.testClasses ?? [];
        const helpers = new Set(testClasses.filter((testClass) => !testClass.testClass).map((testClass) => testClass.qualifiedName));
        const names = new Set([...testClasses.map((testClass) => testClass.qualifiedName ?? ''), ...this.extraClasses()]);
        const query = this.search().trim().toLowerCase();
        const byPackage = new Map<string, ClassOption[]>();
        for (const qualifiedName of [...names].filter((name) => name.toLowerCase().includes(query)).sort((first, second) => first.localeCompare(second))) {
            const dot = qualifiedName.lastIndexOf('.');
            const packageName = qualifiedName.substring(0, Math.max(0, dot));
            const option = {
                qualifiedName,
                simpleName: qualifiedName.substring(dot + 1),
                assigned: this.assignedClasses().includes(qualifiedName),
                helper: helpers.has(qualifiedName),
            };
            byPackage.set(packageName, [...(byPackage.get(packageName) ?? []), option]);
        }
        return [...byPackage].sort(([first], [second]) => first.localeCompare(second)).map(([packageName, classes]) => ({ packageName, classes }));
    });

    /** The classes the dialog declares and removes. */
    readonly changes = computed(() => {
        const { added, removed } = listChanges(this.extraClasses(), [...this.selection()]);
        return { added: added.length, removed: removed.length };
    });

    constructor() {
        // The dialog always opens with the classes as they are declared now.
        effect(() => {
            if (this.visible()) {
                const extraClasses = this.extraClasses();
                untracked(() => {
                    this.selection.set(new Set(extraClasses));
                    this.search.set('');
                });
            }
        });
    }

    protected toggle(qualifiedName: string): void {
        const selection = new Set(this.selection());
        if (!selection.delete(qualifiedName)) {
            selection.add(qualifiedName);
        }
        this.selection.set(selection);
    }

    protected apply(): void {
        this.applied.emit([...this.selection()]);
        this.visible.set(false);
    }
}
