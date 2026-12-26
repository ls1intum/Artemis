import { Component, computed, effect, inject, input, model, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CommandPermission, FilePermission, NetworkPermission, PackagePermission, ThreadPermission } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { ResourceKind, ResourceRow, joinArguments, rowKey, splitArguments } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** The actions a file permission grants, in the order Ares lists them. */
export const FILE_ACTIONS = ['read', 'overwrite', 'create', 'execute', 'delete'] as const;
export type FileAction = (typeof FILE_ACTIONS)[number];

/** The actions a network permission grants. */
export const NETWORK_ACTIONS = ['open', 'send', 'receive'] as const;
export type NetworkAction = (typeof NETWORK_ACTIONS)[number];

/** The largest thread count the server stores, the largest Java {@code int}. */
const MAX_JAVA_INT = 2_147_483_647;

const MAX_PORT = 65535;

const ROW_PREFIX = 'artemisApp.sandbox.editor.row.';

/**
 * Adds or edits one row of a category of the Allow Resource Access box: a path, an endpoint, a command, a thread class or a package. It warns what student
 * code may do afterwards, and the row becomes an unsaved change; nothing reaches the repository before the policies are saved. Several paths or commands can
 * be entered at once, separated by commas; each becomes its own row with the same permissions.
 */
@Component({
    selector: 'jhi-sandbox-permission-dialog',
    templateUrl: './sandbox-permission-dialog.component.html',
    host: { class: 'block' },
    imports: [FormsModule, TumAetUiDialogComponent, TumAetUiButtonDirective, TumAetUiCheckboxComponent, TumAetUiInputDirective, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxPermissionDialogComponent {
    private readonly translateService = inject(TranslateService);

    protected readonly FILE_ACTIONS = FILE_ACTIONS;
    protected readonly NETWORK_ACTIONS = NETWORK_ACTIONS;

    readonly visible = model(false);
    readonly kind = input.required<ResourceKind>();
    /** The row being edited; undefined to add rows. */
    readonly editing = input<ResourceRow | undefined>(undefined);
    /** The keys of the rows the category already has, so a row cannot be added twice. */
    readonly existingKeys = input<ReadonlySet<string>>(new Set());

    /** Emits the rows to add, or the one row replacing the edited row. */
    readonly saved = output<ResourceRow[]>();
    /** Whether the editor is locked, e.g. while it reloads the policies; the dialog stays open with what was entered, but cannot save. */
    readonly locked = input(false);

    readonly path = signal('');
    readonly fileActions = signal<Record<FileAction, boolean>>({ read: false, overwrite: false, create: false, execute: false, delete: false });
    readonly host = signal('');
    /** The text of the port field as typed; {@link port} is its value. */
    readonly portText = signal('');
    readonly port = computed(() => parseWholeNumber(this.portText()));
    readonly networkActions = signal<Record<NetworkAction, boolean>>({ open: false, send: false, receive: false });
    readonly command = signal('');
    readonly argumentsText = signal('');
    readonly threadClass = signal('');
    /** The text of the thread count field as typed; {@link maxThreads} is its value. */
    readonly maxThreadsText = signal('');
    readonly maxThreads = computed(() => parseWholeNumber(this.maxThreadsText()));
    readonly packageName = signal('');
    /** Whether the instructor tried to save, so the problems of the fields show. */
    readonly submitted = signal(false);

    readonly isEditing = computed(() => this.editing() !== undefined);
    readonly titleKey = computed(() => `${ROW_PREFIX}${this.kind()}.${this.isEditing() ? 'editTitle' : 'addTitle'}`);
    readonly confirmKey = computed(() => (this.isEditing() ? `${ROW_PREFIX}saveChanges` : `${ROW_PREFIX}${this.kind()}.addTitle`));
    /** The rows the dialog would add, from the fields. */
    readonly rows = computed<ResourceRow[]>(() => {
        switch (this.kind()) {
            case 'files': {
                // An edited row keeps its exact path, even with surrounding spaces, so saving it does not grant another target.
                const paths = this.isEditing() ? [this.path()] : splitList(this.path());
                const actions = this.fileActions();
                return paths.map(
                    (path) =>
                        ({
                            path,
                            read: actions.read,
                            overwrite: actions.overwrite,
                            create: actions.create,
                            execute: actions.execute,
                            delete: actions.delete,
                        }) satisfies FilePermission,
                );
            }
            case 'network': {
                const actions = this.networkActions();
                return [{ host: this.host().trim(), port: this.port() ?? -1, open: actions.open, send: actions.send, receive: actions.receive } satisfies NetworkPermission];
            }
            case 'commands': {
                const argumentList = splitArguments(this.argumentsText()) ?? [];
                const commands = this.isEditing() ? [this.command()] : splitList(this.command());
                return commands.map((command) => ({ command, arguments: argumentList }) satisfies CommandPermission);
            }
            case 'threads':
                return [{ threadClass: this.threadClass().trim(), maxThreads: this.maxThreads() ?? 0 } satisfies ThreadPermission];
            case 'packages':
                return [{ packageName: this.packageName().trim() } satisfies PackagePermission];
            default:
                return [];
        }
    });

    readonly grantsNothing = computed(() => {
        switch (this.kind()) {
            case 'files':
                return !Object.values(this.fileActions()).some(Boolean);
            case 'network':
                return !Object.values(this.networkActions()).some(Boolean);
            default:
                return false;
        }
    });

    /** The translation key of the first problem of the fields, or undefined if the rows can be saved. */
    readonly problem = computed<string | undefined>(() => {
        const problem = this.fieldProblem() ?? this.duplicateProblem();
        return problem === undefined ? undefined : `${ROW_PREFIX}problem.${problem}`;
    });

    /** @returns the first missing value or number out of range; undefined if there is none. The server checks the format of the values. */
    private fieldProblem(): string | undefined {
        switch (this.kind()) {
            case 'files':
                return this.filesProblem();
            case 'network':
                return this.networkProblem();
            case 'commands':
                return this.commandsProblem();
            case 'threads':
                return this.threadsProblem();
            case 'packages':
                return this.packageName().trim() ? undefined : 'packageName';
            default:
                return undefined;
        }
    }

    private filesProblem(): string | undefined {
        const paths = this.rows().map((row) => (row as FilePermission).path);
        return !paths.length || paths.some((path) => !path.trim()) ? 'pathRequired' : undefined;
    }

    private networkProblem(): string | undefined {
        if (!this.host().trim()) {
            return 'hostRequired';
        }
        return isWholeNumberWithin(this.port(), 0, MAX_PORT) ? undefined : 'portRange';
    }

    private commandsProblem(): string | undefined {
        const commands = this.rows().map((row) => (row as CommandPermission).command);
        if (!commands.length || commands.some((command) => !command.trim())) {
            return 'commandRequired';
        }
        return splitArguments(this.argumentsText()) ? undefined : 'argumentsQuote';
    }

    private threadsProblem(): string | undefined {
        if (!this.threadClass().trim()) {
            return 'className';
        }
        // Like the server, a limit of zero is accepted.
        return isWholeNumberWithin(this.maxThreads(), 0, MAX_JAVA_INT) ? undefined : 'threadCount';
    }

    /** @returns a problem if two of the rows are the same, or one of them is a row of the policy other than the one that is edited */
    private duplicateProblem(): string | undefined {
        return this.duplicateKeys().length ? 'duplicate' : undefined;
    }

    /** The entries that are listed twice in the fields or already listed elsewhere, which the problem names instead of every entry. */
    readonly duplicateKeys = computed<string[]>(() => {
        const batchKeys = this.rows().map((row) => rowKey(this.kind(), row));
        const edited = this.editing();
        const editedKey = edited ? rowKey(this.kind(), edited) : undefined;
        const seen = new Set<string>();
        const duplicates = new Set<string>();
        for (const key of batchKeys) {
            if (seen.has(key) || (key !== editedKey && this.existingKeys().has(key))) {
                duplicates.add(key);
            }
            seen.add(key);
        }
        return [...duplicates];
    });

    /** The entries the problem names: the conflicting ones for a duplicate, otherwise every entry of the fields. */
    readonly problemEntry = computed(() => (this.fieldProblem() === undefined && this.duplicateKeys().length ? this.duplicateKeys().join(', ') : this.target()));

    readonly canSave = computed(() => !this.grantsNothing() && this.problem() === undefined);

    /** The field the problem belongs to, so it is marked invalid. */
    readonly problemField = computed(() => {
        const problem = this.problem();
        if (!problem || !this.submitted()) {
            return undefined;
        }
        if (problem.endsWith('portRange')) {
            return 'port';
        }
        if (problem.endsWith('threadCount')) {
            return 'maxThreads';
        }
        if (problem.endsWith('argumentsQuote')) {
            return 'arguments';
        }
        return 'first';
    });

    /** The rows the dialog names, e.g. {@code data/input.txt} or {@code localhost:8080}. */
    readonly target = computed(() =>
        this.rows()
            .map((row) => rowKey(this.kind(), row))
            .filter((key) => key.length > 0)
            .join(', '),
    );

    /** What student code may do with the first row, e.g. "read or create data/input.txt", summarised under the fields. */
    readonly summaryText = computed(() => {
        const row = this.rows()[0];
        const target = row ? rowKey(this.kind(), row) || '…' : '…';
        const kind = this.kind();
        if (kind === 'files' || kind === 'network') {
            const actions = kind === 'files' ? this.fileActions() : this.networkActions();
            const verbs = Object.entries(actions)
                .filter(([, granted]) => granted)
                .map(([action]) => this.translateService.instant(`${ROW_PREFIX}${kind}.verb.${action}`) as string);
            const phrase = verbs.length ? joinWithOr(verbs, this.translateService.instant(`${ROW_PREFIX}or`)) : this.translateService.instant(`${ROW_PREFIX}${kind}.verb.any`);
            return this.translateService.instant(`${ROW_PREFIX}warning`, { action: `${phrase} ${target}` }) as string;
        }
        const count = kind === 'threads' ? (this.maxThreads() ?? '…') : '';
        const action = this.translateService.instant(`${ROW_PREFIX}${kind}.verb`, { target, count }) as string;
        return this.translateService.instant(`${ROW_PREFIX}warning`, { action }) as string;
    });

    constructor() {
        // Each opening starts from the edited row, or from empty fields.
        effect(() => {
            if (!this.visible()) {
                return;
            }
            const row = this.editing();
            untracked(() => this.reset(row));
        });
    }

    private reset(row: ResourceRow | undefined): void {
        this.submitted.set(false);
        const file = row as FilePermission | undefined;
        const endpoint = row as NetworkPermission | undefined;
        const command = row as CommandPermission | undefined;
        const thread = row as ThreadPermission | undefined;
        const permission = row as PackagePermission | undefined;
        this.path.set(file?.path ?? '');
        this.fileActions.set({ read: !!file?.read, overwrite: !!file?.overwrite, create: !!file?.create, execute: !!file?.execute, delete: !!file?.delete });
        this.host.set(endpoint?.host ?? '');
        this.portText.set(endpoint?.port === undefined ? '' : String(endpoint.port));
        this.networkActions.set({ open: !!endpoint?.open, send: !!endpoint?.send, receive: !!endpoint?.receive });
        this.command.set(command?.command ?? '');
        this.argumentsText.set(joinArguments(command?.arguments ?? []));
        this.threadClass.set(thread?.threadClass ?? '');
        this.maxThreadsText.set(thread?.maxThreads === undefined ? '' : String(thread.maxThreads));
        this.packageName.set(permission?.packageName ?? '');
    }

    protected setFileAction(action: FileAction, granted: boolean): void {
        this.fileActions.update((actions) => this.withAction(actions, action, granted));
    }

    protected setNetworkAction(action: NetworkAction, granted: boolean): void {
        this.networkActions.update((actions) => this.withAction(actions, action, granted));
    }

    private withAction<A extends string>(actions: Record<A, boolean>, action: A, granted: boolean): Record<A, boolean> {
        return Object.fromEntries(Object.entries(actions).map(([key, value]) => [key, key === action ? granted : value])) as Record<A, boolean>;
    }

    protected save(): void {
        if (this.locked()) {
            return;
        }
        this.submitted.set(true);
        if (!this.canSave()) {
            return;
        }
        this.saved.emit(this.rows());
        this.visible.set(false);
    }
}

/** @returns the entries of a field that lists several paths or commands, separated by commas */
function splitList(text: string): string[] {
    return text
        .split(',')
        .map((entry) => entry.trim())
        .filter((entry) => entry.length > 0);
}

/** @returns the number of a field that holds digits only; undefined for any other text, which the field's problem then names */
function parseWholeNumber(text: string): number | undefined {
    const trimmed = text.trim();
    return /^\d+$/.test(trimmed) ? Number(trimmed) : undefined;
}

/** Whether the value is a whole number between the bounds, both included. */
function isWholeNumberWithin(value: number | undefined, min: number, max: number): boolean {
    return value !== undefined && Number.isInteger(value) && value >= min && value <= max;
}

/** Joins words like "read, create or delete". */
function joinWithOr(words: string[], or: string): string {
    return words.length <= 1 ? words.join('') : `${words.slice(0, -1).join(', ')} ${or} ${words.at(-1)}`;
}
