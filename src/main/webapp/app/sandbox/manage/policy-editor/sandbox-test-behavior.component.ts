import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import dayjs from 'dayjs/esm';
import { merge } from 'rxjs';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { SandboxTestBehavior } from 'app/openapi/model/sandbox-test-behavior';
import { SandboxTestFeedback } from 'app/openapi/model/sandbox-test-feedback';
import { SandboxTestOutput } from 'app/openapi/model/sandbox-test-output';
import { SandboxTestTimeout } from 'app/openapi/model/sandbox-test-timeout';
import { SandboxTestVisibility } from 'app/openapi/model/sandbox-test-visibility';
import { SecurityViolationFeedbackLevel, SecurityViolationFeedbackLevelValues } from 'app/openapi/model/security-violation-feedback-level';
import { TestInputOutputManager, TestInputOutputManagerValues } from 'app/openapi/model/test-input-output-manager';
import { SandboxHelpComponent } from 'app/sandbox/manage/policy-editor/sandbox-help.component';
import {
    BehaviorCategory,
    TIME_UNITS,
    TimeUnit,
    joinDuration,
    splitDuration,
    toInputDate,
    toPolicyDate,
    withBehavior,
} from 'app/sandbox/manage/policy-editor/sandbox-test-behavior.util';

const PREFIX = 'artemisApp.sandbox.editor.behavior.';

const DEFAULT_TIMEOUT: SandboxTestTimeout = { limit: '5 SECONDS', gracePeriod: '1 SECONDS' };

/** The number of days after which the hidden test cases run if the instructor switches hiding on. */
const DEFAULT_HIDDEN_DAYS = 7;

/** A field that holds a duration, which the template shows as an amount and a unit. */
type DurationField = 'limit' | 'gracePeriod' | 'extension';

/**
 * The test behavior settings of a policy: the time limit of its test cases, their console output, what students see when one fails, and which of them are
 * hidden until a deadline. Ares reads them only from the release on that the server names, so they are locked for an older pinned version; settings such a
 * policy already has can still be changed and removed.
 */
@Component({
    selector: 'jhi-sandbox-test-behavior',
    templateUrl: './sandbox-test-behavior.component.html',
    host: { class: 'block' },
    imports: [
        FormsModule,
        NgTemplateOutlet,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiSelectComponent,
        TumAetUiToggleSwitchComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxHelpComponent,
    ],
})
export class SandboxTestBehaviorComponent {
    private readonly translateService = inject(TranslateService);
    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly faCircleInfo = faCircleInfo;

    protected readonly TEST_LISTS = ['hiddenTests', 'publicTests'] as const;

    /** The settings with the unsaved changes; undefined if the policy configures none. */
    readonly behavior = input<SandboxTestBehavior | undefined>(undefined);
    /** Whether the pinned Ares version reads the settings. */
    readonly available = input(false);
    readonly frameworkVersion = input<string | undefined>(undefined);
    readonly disabled = input(false);

    readonly behaviorChange = output<SandboxTestBehavior | undefined>();

    protected readonly timeout = computed(() => this.behavior()?.timeout);
    protected readonly output = computed(() => this.behavior()?.output);
    protected readonly feedback = computed(() => this.behavior()?.feedback);
    protected readonly visibility = computed(() => this.behavior()?.visibility);

    protected readonly timeoutLocked = computed(() => this.isLocked(!!this.timeout()));
    protected readonly outputLocked = computed(() => this.isLocked(!!this.output()));
    protected readonly feedbackLocked = computed(() => this.isLocked(!!this.feedback()));
    protected readonly visibilityLocked = computed(() => this.isLocked(!!this.visibility()));

    /** Without a manager, Ares neither mirrors nor limits the output. */
    protected readonly unmanaged = computed(() => this.output()?.managedBy === TestInputOutputManager.None);
    protected readonly custom = computed(() => this.output()?.managedBy === TestInputOutputManager.Custom);

    /** The units chosen last, which a duration without an amount shows until the instructor enters one. */
    private readonly chosenUnits = signal<Partial<Record<DurationField, TimeUnit>>>({});

    protected readonly durations = computed<Record<DurationField, { amount: string; unit: TimeUnit }>>(() => ({
        limit: splitDuration(this.timeout()?.limit) ?? { amount: '', unit: this.chosenUnits().limit ?? 'SECONDS' },
        gracePeriod: splitDuration(this.timeout()?.gracePeriod) ?? { amount: '', unit: this.chosenUnits().gracePeriod ?? 'SECONDS' },
        extension: splitDuration(this.visibility()?.extension) ?? { amount: '', unit: this.chosenUnits().extension ?? 'HOURS' },
    }));

    protected readonly deadline = computed(() => toInputDate(this.visibility()?.deadline));
    protected readonly runBefore = computed(() => toInputDate(this.visibility()?.runBefore));
    protected readonly deadlineZone = computed(() => this.deadline().zone || browserZone());
    /** A policy file can name another time zone than for the deadline, which stays when the date is edited. */
    protected readonly runBeforeZone = computed(() => this.runBefore().zone || this.deadlineZone());

    protected readonly unitOptions = computed(() => this.optionsOf(TIME_UNITS, 'unit'));
    protected readonly managerOptions = computed(() => this.optionsOf(TestInputOutputManagerValues, 'manager'));
    protected readonly levelOptions = computed(() => this.optionsOf(SecurityViolationFeedbackLevelValues, 'level'));

    protected readonly defaultManager = TestInputOutputManager.IoTester;
    protected readonly defaultLevel = SecurityViolationFeedbackLevel.High;

    private isLocked(configured: boolean): boolean {
        return this.disabled() || (!this.available() && !configured);
    }

    private optionsOf<T extends string>(values: readonly T[], key: string): { value: T; label: string }[] {
        this.translationChanges();
        return values.map((value) => ({ value, label: this.translateService.instant(`${PREFIX}${key}.${value}`) }));
    }

    private update<C extends BehaviorCategory>(category: C, value: SandboxTestBehavior[C]): void {
        this.behaviorChange.emit(withBehavior(this.behavior(), category, value));
    }

    protected durationOf(field: DurationField): { amount: string; unit: TimeUnit } {
        return this.durations()[field];
    }

    protected setTimeoutEnabled(enabled: boolean): void {
        this.update('timeout', enabled ? deepClone(DEFAULT_TIMEOUT) : undefined);
    }

    /** Applies the amount of a duration; the field shows the stored one again if the amount is no whole number, or none where one is required. */
    protected setAmount(field: DurationField, event: Event): void {
        const element = event.target as HTMLInputElement;
        const amount = element.value.trim();
        const required = field === 'limit';
        const minimum = field === 'gracePeriod' ? 0 : 1;
        if (amount === '' && !required) {
            this.setDuration(field, undefined);
        } else if (Number.isSafeInteger(Number(amount)) && amount !== '' && Number(amount) >= minimum) {
            this.setDuration(field, joinDuration(Number(amount), this.durations()[field].unit));
        } else {
            element.value = this.durations()[field].amount;
        }
    }

    protected setUnit(field: DurationField, unit: unknown): void {
        this.chosenUnits.set(cloneWith(this.chosenUnits(), { [field]: unit as TimeUnit }));
        // A duration without an amount is not configured, so the policy has no unit to change yet.
        const amount = this.durations()[field].amount;
        if (amount !== '') {
            this.setDuration(field, joinDuration(Number(amount), unit as TimeUnit));
        }
    }

    private setDuration(field: DurationField, duration: string | undefined): void {
        if (field === 'extension') {
            this.patchVisibility({ extension: duration });
        } else {
            this.update('timeout', cloneWith(this.timeout() ?? {}, field === 'limit' ? { limit: duration } : { gracePeriod: duration }));
        }
    }

    protected patchOutput(changes: Partial<SandboxTestOutput>): void {
        this.update('output', cloneWith(this.output() ?? {}, changes));
    }

    protected setMaximumCharacters(event: Event): void {
        const element = event.target as HTMLInputElement;
        const characters = Number(element.value);
        if (element.value.trim() === '') {
            this.patchOutput({ maximumCharacters: undefined });
        } else if (Number.isSafeInteger(characters) && characters > 0) {
            this.patchOutput({ maximumCharacters: characters });
        } else {
            element.value = String(this.output()?.maximumCharacters ?? '');
        }
    }

    /** Only a custom manager has a class, and without a manager Ares refuses the settings of the output, so both are removed with the manager they need. */
    protected setManager(manager: unknown): void {
        const managedBy = manager === this.defaultManager ? undefined : (manager as TestInputOutputManager);
        this.patchOutput(
            managedBy === TestInputOutputManager.None
                ? { managedBy, customManager: undefined, mirrored: undefined, maximumCharacters: undefined }
                : { managedBy, customManager: undefined },
        );
    }

    protected patchFeedback(changes: Partial<SandboxTestFeedback>): void {
        this.update('feedback', cloneWith(this.feedback() ?? {}, changes));
    }

    protected setPrivilegedOnly(enabled: boolean): void {
        this.patchFeedback(enabled ? { privilegedOnly: true } : { privilegedOnly: undefined, message: undefined });
    }

    protected setLevel(level: unknown): void {
        this.patchFeedback({ violationLevel: level === this.defaultLevel ? undefined : (level as SecurityViolationFeedbackLevel) });
    }

    protected setHidden(enabled: boolean): void {
        const deadline = dayjs().add(DEFAULT_HIDDEN_DAYS, 'day').format('YYYY-MM-DD[T]23:59');
        this.update('visibility', enabled ? { deadline: toPolicyDate(deadline, browserZone()), hideOtherTests: true } : undefined);
    }

    protected patchVisibility(changes: Partial<SandboxTestVisibility>): void {
        this.update('visibility', cloneWith(this.visibility() ?? {}, changes));
    }

    /** Applies a date in the time zone shown below it; hiding needs a deadline, so a cleared one shows the stored one again. */
    protected setDate(field: 'deadline' | 'runBefore', event: Event): void {
        const element = event.target as HTMLInputElement;
        if (element.value) {
            this.patchVisibility({ [field]: toPolicyDate(element.value, field === 'deadline' ? this.deadlineZone() : this.runBeforeZone()) });
        } else if (field === 'runBefore') {
            this.patchVisibility({ runBefore: undefined });
        } else {
            element.value = this.deadline().local;
        }
    }

    protected setTests(field: 'hiddenTests' | 'publicTests', event: Event): void {
        const lines = (event.target as HTMLTextAreaElement).value.split('\n').map((line) => line.trim());
        this.patchVisibility({ [field]: [...new Set(lines.filter((line) => line.length > 0))] });
    }

    /** @returns the text of an input or a text area, or undefined if it is empty */
    protected textOf(event: Event): string | undefined {
        return (event.target as HTMLInputElement).value.trim() || undefined;
    }
}

function browserZone(): string {
    return Intl.DateTimeFormat().resolvedOptions().timeZone;
}
