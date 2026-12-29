import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faEllipsisVertical } from '@fortawesome/free-solid-svg-icons/faEllipsisVertical';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrashCan } from '@fortawesome/free-regular-svg-icons/faTrashCan';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabPanelComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxConfirmDetail, SandboxConfirmDialogComponent, SandboxTranslatable } from 'app/sandbox/manage/policy-editor/sandbox-confirm-dialog.component';
import {
    CommandPermission,
    FilePermission,
    NetworkPermission,
    PackagePermission,
    PolicyDocument,
    ThreadPermission,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { FILE_ACTIONS, NETWORK_ACTIONS, SandboxPermissionDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-permission-dialog.component';
import {
    RESOURCE_KINDS,
    ResourceKind,
    ResourceRow,
    RowSource,
    SourcedRow,
    countKey,
    countRowChanges,
    joinArguments,
    rowKey,
    rowsOf,
    sourcedRows,
    withRows,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

const PREFIX = 'artemisApp.sandbox.editor.resources';

/** A granted action of a row, as a tag with its explanation. */
interface GrantedTag {
    labelKey: string;
    tooltipKey: string;
    params?: Record<string, string | number>;
}

/**
 * The content of the Allow Resource Access box of a security policy: one tab per category with its number of rows, each row with its granted actions as tags
 * and its source. Rows change only through the dialog, which opens from the Add button of a tab or from Edit in the actions menu of a row; deleted rows stay
 * visible until the policies are saved and can be restored.
 */
@Component({
    selector: 'jhi-sandbox-resource-access',
    templateUrl: './sandbox-resource-access.component.html',
    host: { class: 'block' },
    imports: [
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TumAetUiTabPanelComponent,
        NgTemplateOutlet,
        TumAetUiTableDirective,
        TumAetUiTagComponent,
        TumAetUiButtonDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiTooltipDirective,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxPermissionDialogComponent,
        SandboxConfirmDialogComponent,
    ],
})
export class SandboxResourceAccessComponent {
    private readonly translateService = inject(TranslateService);

    protected readonly faPlus = faPlus;
    protected readonly faPen = faPen;
    protected readonly faTrashCan = faTrashCan;
    protected readonly faEllipsisVertical = faEllipsisVertical;
    protected readonly RESOURCE_KINDS = RESOURCE_KINDS;
    protected readonly RowSource = RowSource;

    /** The document with the unsaved changes. */
    readonly document = input.required<PolicyDocument>();
    /** The committed document; undefined for a new policy. */
    readonly base = input<PolicyDocument | undefined>(undefined);
    readonly disabled = input(false);

    readonly documentChange = output<PolicyDocument>();

    readonly activeTab = signal<ResourceKind>('files');
    readonly dialogOpen = signal(false);
    readonly editingRow = signal<ResourceRow | undefined>(undefined);
    readonly confirmOpen = signal(false);
    readonly deleting = signal<SourcedRow | undefined>(undefined);

    /** The rows of every category, with their source. */
    readonly rowsByKind = computed(
        () => Object.fromEntries(RESOURCE_KINDS.map((kind) => [kind, sourcedRows<ResourceKind>(kind, this.base(), this.document())])) as Record<ResourceKind, SourcedRow[]>,
    );

    /** The number of rows each tab shows, without the deleted ones, and whether the category has unsaved changes. */
    readonly tabCounts = computed(
        () =>
            Object.fromEntries(
                RESOURCE_KINDS.map((kind) => [
                    kind,
                    { rows: this.rowsByKind()[kind].filter((row) => row.source !== RowSource.REMOVED).length, changed: countRowChanges(kind, this.base(), this.document()) > 0 },
                ]),
            ) as Record<ResourceKind, { rows: number; changed: boolean }>,
    );

    readonly activeRows = computed(() => this.rowsByKind()[this.activeTab()]);

    /** The rows of the active category as the table shows them: the text of each column and the granted actions. */
    readonly activeRowViews = computed(() => {
        const kind = this.activeTab();
        return this.activeRows().map((row) => cloneWith(row, { cells: this.cellsOf(kind, row.row), tags: this.grantedTags(kind, row.row) }));
    });

    /** @returns the text of each column of a row before the granted actions; empty for a command without arguments */
    private cellsOf(kind: ResourceKind, row: ResourceRow): string[] {
        switch (kind) {
            case 'files':
                return [this.asFile(row).path];
            case 'network':
                return [this.asEndpoint(row).host, String(this.asEndpoint(row).port)];
            case 'commands':
                return [this.asCommand(row).command, joinArguments(this.asCommand(row).arguments ?? [])];
            case 'threads':
                return [String(this.asThread(row).maxThreads), this.asThread(row).threadClass];
            case 'packages':
                return [this.asPackage(row).packageName];
            default:
                return [];
        }
    }

    readonly existingKeys = computed(
        () =>
            new Set(
                this.activeRows()
                    .filter((row) => row.source !== RowSource.REMOVED)
                    .map((row) => row.key),
            ),
    );

    // The rows of a category as their own types, so the template can read their fields.
    private asFile(row: ResourceRow): FilePermission {
        return row as FilePermission;
    }

    private asEndpoint(row: ResourceRow): NetworkPermission {
        return row as NetworkPermission;
    }

    private asCommand(row: ResourceRow): CommandPermission {
        return row as CommandPermission;
    }

    private asThread(row: ResourceRow): ThreadPermission {
        return row as ThreadPermission;
    }

    private asPackage(row: ResourceRow): PackagePermission {
        return row as PackagePermission;
    }

    /** @returns the tags of the Granted column: the actions of a file or network row, and the one thing the other rows allow */
    private grantedTags(kind: ResourceKind, row: ResourceRow): GrantedTag[] {
        switch (kind) {
            case 'files': {
                const file = row as FilePermission;
                return FILE_ACTIONS.filter((action) => file[action]).map((action) => ({
                    labelKey: `${PREFIX}.granted.${action}`,
                    tooltipKey: `${PREFIX}.grantedHelp.files.${action}`,
                }));
            }
            case 'network': {
                const endpoint = row as NetworkPermission;
                return NETWORK_ACTIONS.filter((action) => endpoint[action]).map((action) => ({
                    labelKey: `${PREFIX}.granted.${action}`,
                    tooltipKey: `${PREFIX}.grantedHelp.network.${action}`,
                }));
            }
            case 'commands':
                return [{ labelKey: `${PREFIX}.granted.execute`, tooltipKey: `${PREFIX}.grantedHelp.commands` }];
            case 'threads':
                return [
                    {
                        labelKey: `${PREFIX}.granted.create`,
                        tooltipKey: countKey(`${PREFIX}.grantedHelp.threads`, (row as ThreadPermission).maxThreads),
                        params: { count: (row as ThreadPermission).maxThreads },
                    },
                ];
            case 'packages':
                return [{ labelKey: `${PREFIX}.granted.import`, tooltipKey: `${PREFIX}.grantedHelp.packages` }];
            default:
                return [];
        }
    }

    protected onTabChange(value: string | number | undefined): void {
        if (RESOURCE_KINDS.includes(value as ResourceKind)) {
            this.activeTab.set(value as ResourceKind);
        }
    }

    protected openAdd(): void {
        this.editingRow.set(undefined);
        this.dialogOpen.set(true);
    }

    protected openEdit(row: SourcedRow): void {
        this.editingRow.set(row.row);
        this.dialogOpen.set(true);
    }

    protected openDelete(row: SourcedRow): void {
        this.deleting.set(row);
        this.confirmOpen.set(true);
    }

    /** Adds the rows of the dialog, or replaces the edited row with the one it returns. */
    protected onSaved(rows: ResourceRow[]): void {
        // A dialog opened before the editor locked, e.g. for a reload, must not change the policy the reload replaces.
        if (this.disabled()) {
            return;
        }
        const kind = this.activeTab();
        const current = rowsOf(this.document(), kind) as ResourceRow[];
        const edited = this.editingRow();
        let updated: ResourceRow[];
        if (edited) {
            const editedKey = rowKey(kind, edited);
            updated = current.map((row) => (rowKey(kind, row) === editedKey ? rows[0] : row));
        } else {
            updated = [...current, ...rows];
        }
        this.documentChange.emit(withRows(this.document(), kind, updated));
    }

    protected onDeleteConfirmed(): void {
        const row = this.deleting();
        if (!row || this.disabled()) {
            return;
        }
        const kind = this.activeTab();
        const remaining = (rowsOf(this.document(), kind) as ResourceRow[]).filter((entry) => rowKey(kind, entry) !== row.key);
        this.documentChange.emit(withRows(this.document(), kind, remaining));
        this.deleting.set(undefined);
    }

    /** Restores a deleted committed row at its committed position. */
    protected undoDelete(row: SourcedRow): void {
        const kind = this.activeTab();
        const order = (rowsOf(this.base(), kind) as ResourceRow[]).map((entry) => rowKey(kind, entry));
        const restored = [...(rowsOf(this.document(), kind) as ResourceRow[]), row.row];
        const position = (entry: ResourceRow) => {
            const index = order.indexOf(rowKey(kind, entry));
            return index < 0 ? order.length : index;
        };
        restored.sort((first, second) => position(first) - position(second));
        this.documentChange.emit(withRows(this.document(), kind, restored));
    }

    readonly deleteHeader = computed<SandboxTranslatable>(() => ({ key: `${PREFIX}.delete.title`, params: { noun: this.noun('noun') } }));
    // Lower-casing the title noun would also lower-case German nouns, so each language names the noun for a sentence itself.
    readonly deleteQuestion = computed<SandboxTranslatable>(() => ({
        key: `${PREFIX}.delete.question`,
        params: { noun: this.noun('nounInSentence'), tab: this.translateService.instant(`${PREFIX}.tab.${this.activeTab()}`) },
    }));
    readonly deleteNote: SandboxTranslatable = { key: `${PREFIX}.delete.note` };

    private noun(form: 'noun' | 'nounInSentence'): string {
        return this.translateService.instant(`artemisApp.sandbox.editor.row.${this.activeTab()}.${form}`);
    }

    /** What the deletion dialog names: the fields of the row and its granted actions. */
    readonly deleteDetails = computed<SandboxConfirmDetail[]>(() => {
        const row = this.deleting();
        if (!row) {
            return [];
        }
        const kind = this.activeTab();
        const column = `${PREFIX}.column`;
        const granted = this.grantedTags(kind, row.row)
            .map((tag) => this.translateService.instant(tag.labelKey) as string)
            .join(', ');
        switch (kind) {
            case 'files':
                return [
                    { labelKey: `${column}.path`, value: this.asFile(row.row).path },
                    { labelKey: `${column}.granted`, value: granted },
                ];
            case 'network':
                return [
                    { labelKey: `${column}.host`, value: this.asEndpoint(row.row).host },
                    { labelKey: `${column}.port`, value: String(this.asEndpoint(row.row).port) },
                    { labelKey: `${column}.granted`, value: granted },
                ];
            case 'commands':
                return [
                    { labelKey: `${column}.command`, value: this.asCommand(row.row).command },
                    {
                        labelKey: `${column}.arguments`,
                        value: joinArguments(this.asCommand(row.row).arguments ?? []) || this.translateService.instant(`${PREFIX}.noArguments`),
                    },
                ];
            case 'threads':
                return [
                    { labelKey: `${column}.maxThreads`, value: String(this.asThread(row.row).maxThreads) },
                    { labelKey: `${column}.threadClass`, value: this.asThread(row.row).threadClass },
                ];
            case 'packages':
                return [{ labelKey: `${column}.package`, value: this.asPackage(row.row).packageName }];
            default:
                return [];
        }
    });

    /** What student code can no longer do once the row is deleted. */
    readonly deleteWarning = computed<SandboxTranslatable | undefined>(() => {
        const row = this.deleting();
        if (!row) {
            return undefined;
        }
        return { key: `${PREFIX}.delete.warning.${this.activeTab()}`, params: { target: row.key } };
    });
}
