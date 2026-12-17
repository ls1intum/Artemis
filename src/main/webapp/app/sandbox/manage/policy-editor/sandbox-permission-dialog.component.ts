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

/** One part of a fully qualified Java name, with the characters Java allows in identifiers, e.g. {@code ArbeiterÄ}; the server checks reserved words. */
const IDENTIFIER = /^[\p{L}\p{Nl}\p{Sc}\p{Pc}][\p{L}\p{Nl}\p{Sc}\p{Pc}\p{Nd}\p{Mn}\p{Mc}]*$/u;

/** The words no part of a name may be, like the server and Ares check them. */
const JAVA_RESERVED_WORDS = new Set([
    'abstract',
    'assert',
    'boolean',
    'break',
    'byte',
    'case',
    'catch',
    'char',
    'class',
    'const',
    'continue',
    'default',
    'do',
    'double',
    'else',
    'enum',
    'extends',
    'false',
    'final',
    'finally',
    'float',
    'for',
    'goto',
    'if',
    'implements',
    'import',
    'instanceof',
    'int',
    'interface',
    'long',
    'native',
    'new',
    'null',
    'package',
    'private',
    'protected',
    'public',
    'return',
    'short',
    'static',
    'strictfp',
    'super',
    'switch',
    'synchronized',
    'this',
    'throw',
    'throws',
    'transient',
    'true',
    'try',
    'void',
    'volatile',
    'while',
    '_',
]);

/** The words a type may not be named, although a package may, e.g. {@code org.record}. */
const JAVA_RESTRICTED_TYPE_NAMES = new Set(['var', 'yield', 'record', 'sealed', 'permits']);

/**
 * Whether the text is a fully qualified Java name: identifiers separated by dots, none of which is a reserved word.
 *
 * @param typeName whether the last part names a type, which must not be a restricted type name either
 */
function isQualifiedName(text: string, typeName = false): boolean {
    const parts = text.split('.');
    const last = parts.at(-1) ?? '';
    return parts.every((part) => IDENTIFIER.test(part) && !JAVA_RESERVED_WORDS.has(part)) && !(typeName && JAVA_RESTRICTED_TYPE_NAMES.has(last));
}

/** The longest path, thread class or package name Ares reads. */
const MAX_VALUE_LENGTH = 1024;

/** The placeholders Ares replaces in a path; another {@code ${...}} in a path is refused. */
const KNOWN_PLACEHOLDERS = ['${PROJECT_ROOT}', '${java.home}', '${user.home}', '${java.io.tmpdir}'];

/** Whether every {@code ${} of a path starts a placeholder Ares knows and the path has no {@code *}, which Ares only accepts as the whole path. */
function usesOnlyKnownPlaceholders(path: string): boolean {
    let index = 0;
    while (index < path.length) {
        if (path.startsWith('${', index)) {
            const placeholder = KNOWN_PLACEHOLDERS.find((candidate) => path.startsWith(candidate, index));
            if (!placeholder) {
                return false;
            }
            index += placeholder.length;
        } else if (path[index] === '*') {
            return false;
        } else {
            index++;
        }
    }
    return true;
}

/** A {@code ..} part of a path, which the server refuses: at its start or after a separator, and followed by a separator or the end. */
const PARENT_DIRECTORY = /(?:^|[\\/])\.\.(?:[\\/]|$)/;

const IPV4_COMPONENT = String.raw`(?:25[0-5]|2[0-4]\d|1\d{2}|[1-9]?\d)`;
const IPV4_ADDRESS = String.raw`(?:${IPV4_COMPONENT}\.){3}${IPV4_COMPONENT}`;
const IPV6_COMPONENT = '[0-9A-Fa-f]{1,4}';
const IPV6_ADDRESS = [
    `(?:${IPV6_COMPONENT}:){7}${IPV6_COMPONENT}`,
    `(?:${IPV6_COMPONENT}:){1,7}:`,
    `(?:${IPV6_COMPONENT}:){1,6}:${IPV6_COMPONENT}`,
    `(?:${IPV6_COMPONENT}:){1,5}(?::${IPV6_COMPONENT}){1,2}`,
    `(?:${IPV6_COMPONENT}:){1,4}(?::${IPV6_COMPONENT}){1,3}`,
    `(?:${IPV6_COMPONENT}:){1,3}(?::${IPV6_COMPONENT}){1,4}`,
    `(?:${IPV6_COMPONENT}:){1,2}(?::${IPV6_COMPONENT}){1,5}`,
    `${IPV6_COMPONENT}:(?::${IPV6_COMPONENT}){1,6}`,
    `:(?:(?::${IPV6_COMPONENT}){1,7}|:)`,
    `(?:${IPV6_COMPONENT}:){6}${IPV4_ADDRESS}`,
    `::(?:ffff(?::0{1,4})?:)?${IPV4_ADDRESS}`,
    `(?:${IPV6_COMPONENT}:){1,4}:${IPV4_ADDRESS}`,
].join('|');
const DNS_LABEL = '[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?';
const DNS_NAME = String.raw`(?!\d+\.\d+\.\d+\.\d+\.?$)(?=.{1,253}\.?$)${DNS_LABEL}(?:\.${DNS_LABEL})*\.?`;
/** The hosts the server accepts, like its schema: any host, localhost, an IPv4 or IPv6 address or a DNS name. */
const HOST = new RegExp(String.raw`^(?:\*|localhost|${IPV4_ADDRESS}|${IPV6_ADDRESS}|${DNS_NAME})$`);

/** The characters other than the Unicode space separators that Java's {@code Character.isWhitespace} counts: tab, line and form feeds, carriage return and U+001C to U+001F. */
const JAVA_CONTROL_WHITESPACE = new Set([0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x1c, 0x1d, 0x1e, 0x1f]);

/** The Unicode space separators that are no whitespace for Java, because they do not break a line. */
const NON_BREAKING_SPACES = new Set([0x00a0, 0x2007, 0x202f]);

/** @returns whether Java's {@code String.isBlank} holds for a text, as the server checks it */
function isJavaBlank(text: string): boolean {
    return [...text].every((character) => {
        const codePoint = character.codePointAt(0)!;
        return JAVA_CONTROL_WHITESPACE.has(codePoint) || (/\p{Zs}|\u2028|\u2029/u.test(character) && !NON_BREAKING_SPACES.has(codePoint));
    });
}

/** The characters the server refuses in a path, a command or an argument. */
const UNSUPPORTED_CHARACTERS = /[\r\n\0]/;

/** The largest thread count the server stores, the largest Java {@code int}. */
const MAX_JAVA_INT = 2_147_483_647;

/** The special thread tokens Ares accepts besides class names. */
const THREAD_TOKENS = /^(\*|Lambda-Expression|<implicit-thread-op:(parallelStream|parallel|Thread\.sleep|SubmissionPublisher\.(submit|offer))>)$/;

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
    styleUrl: './sandbox-policy-editor.css',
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
                const paths = this.isEditing() ? [this.path()] : (splitList(this.path()) ?? []);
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
                const commands = this.isEditing() ? [this.command()] : (splitList(this.command()) ?? []);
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

    /** @returns the first problem of the fields of the category; undefined if they are valid */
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
                if (this.packageName().trim().length > MAX_VALUE_LENGTH) {
                    return 'tooLong';
                }
                // Like the server, * permits importing every package.
                return this.packageName().trim() === '*' || isQualifiedName(this.packageName().trim()) ? undefined : 'packageName';
            default:
                return undefined;
        }
    }

    private filesProblem(): string | undefined {
        if (!this.isEditing() && splitList(this.path()) === undefined) {
            return 'listQuote';
        }
        const paths = this.rows().map((row) => (row as FilePermission).path);
        if (!paths.length || paths.some((path) => !path.trim())) {
            return 'pathRequired';
        }
        if (paths.some((path) => UNSUPPORTED_CHARACTERS.test(path))) {
            return 'pathCharacters';
        }
        // Like the server, which checks each path as it is saved: it may not lead out of the directory with a .. part, ...
        if (paths.some((path) => PARENT_DIRECTORY.test(path))) {
            return 'pathParent';
        }
        // ... it may only be * as a whole and name the placeholders Ares knows, e.g. ${PROJECT_ROOT}, ...
        if (paths.some((path) => path !== '*' && !usesOnlyKnownPlaceholders(path))) {
            return 'pathPattern';
        }
        // ... and it is at most as long as Ares reads.
        return paths.some((path) => path.length > MAX_VALUE_LENGTH) ? 'tooLong' : undefined;
    }

    private networkProblem(): string | undefined {
        if (!this.host() || /\s/.test(this.host())) {
            return 'hostRequired';
        }
        if (!HOST.test(this.host())) {
            return 'hostFormat';
        }
        return isWholeNumberWithin(this.port(), 0, MAX_PORT) ? undefined : 'portRange';
    }

    private commandsProblem(): string | undefined {
        if (!this.isEditing() && splitList(this.command()) === undefined) {
            return 'listQuote';
        }
        const commands = this.rows().map((row) => row as CommandPermission);
        if (!commands.length || commands.some((command) => !command.command.trim())) {
            return 'commandRequired';
        }
        if (!splitArguments(this.argumentsText())) {
            return 'argumentsQuote';
        }
        // Like the server, which refuses a blank argument such as "" or " " by Java's isBlank; no arguments at all are fine.
        if (commands.some((command) => (command.arguments ?? []).some(isJavaBlank))) {
            return 'argumentBlank';
        }
        return commands.some((command) => [command.command, ...(command.arguments ?? [])].some((part) => UNSUPPORTED_CHARACTERS.test(part))) ? 'commandCharacters' : undefined;
    }

    private threadsProblem(): string | undefined {
        const threadClass = this.threadClass().trim();
        if (threadClass.length > MAX_VALUE_LENGTH) {
            return 'tooLong';
        }
        if (!isQualifiedName(threadClass, true) && !THREAD_TOKENS.test(threadClass)) {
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
        if (problem.endsWith('argumentsQuote') || problem.endsWith('argumentBlank') || (problem.endsWith('commandCharacters') && !UNSUPPORTED_CHARACTERS.test(this.command()))) {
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

/**
 * Splits a field that lists several paths or commands, separated by commas. An entry in double quotes keeps its commas and spaces, and two double quotes
 * inside it stand for one, so every file name can be listed.
 * @returns the entries without the spaces around them, or undefined if a double quote is not closed
 */
export function splitList(text: string): string[] | undefined {
    // An entry is the quoted text, kept as it is, between the unquoted text before and after it, whose surrounding spaces are dropped.
    const state: ListState = { entries: [], entry: '', pendingSpace: '', quoted: false };
    let index = 0;
    while (index < text.length) {
        index = state.quoted ? readQuoted(state, text, index) : readUnquoted(state, text, index);
    }
    if (state.quoted) {
        return undefined;
    }
    finishEntry(state);
    return state.entries;
}

/** What {@link splitList} has read so far. */
interface ListState {
    entries: string[];
    entry: string;
    /** The spaces after the entry, which belong to it only if more of it follows. */
    pendingSpace: string;
    quoted: boolean;
}

function finishEntry(state: ListState): void {
    if (state.entry.length > 0) {
        state.entries.push(state.entry);
    }
    state.entry = '';
    state.pendingSpace = '';
}

/**
 * Reads a character inside double quotes, where two double quotes stand for one.
 * @returns the index of the next character to read
 */
function readQuoted(state: ListState, text: string, index: number): number {
    const character = text[index];
    if (character !== '"') {
        state.entry += character;
        return index + 1;
    }
    if (text[index + 1] === '"') {
        state.entry += '"';
        return index + 2;
    }
    state.quoted = false;
    return index + 1;
}

/**
 * Reads a character outside double quotes.
 * @returns the index of the next character to read
 */
function readUnquoted(state: ListState, text: string, index: number): number {
    const character = text[index];
    if (character === ',') {
        finishEntry(state);
    } else if (/\s/.test(character)) {
        state.pendingSpace += character;
    } else {
        state.entry += (state.entry.length > 0 ? state.pendingSpace : '') + (character === '"' ? '' : character);
        state.pendingSpace = '';
        state.quoted = character === '"';
    }
    return index + 1;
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
