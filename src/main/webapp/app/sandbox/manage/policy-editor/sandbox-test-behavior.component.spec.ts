import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxTestBehavior } from 'app/openapi/model/sandbox-test-behavior';
import { SandboxTestBehaviorComponent } from 'app/sandbox/manage/policy-editor/sandbox-test-behavior.component';

type Handlers = {
    setUnit(field: string, unit: unknown): void;
    setManager(manager: unknown): void;
    setLevel(level: unknown): void;
};

describe('SandboxTestBehaviorComponent', () => {
    let fixture: ComponentFixture<SandboxTestBehaviorComponent>;
    let handlers: Handlers;
    let latest: SandboxTestBehavior | undefined;

    /** Shows the settings and applies every change, like the policy editor around it does. */
    function create(behavior: SandboxTestBehavior | undefined, available = true): void {
        fixture = TestBed.createComponent(SandboxTestBehaviorComponent);
        handlers = fixture.componentInstance as unknown as Handlers;
        latest = behavior;
        fixture.componentInstance.behaviorChange.subscribe((changed) => {
            latest = changed;
            fixture.componentRef.setInput('behavior', changed);
        });
        fixture.componentRef.setInput('behavior', behavior);
        fixture.componentRef.setInput('available', available);
        fixture.componentRef.setInput('frameworkVersion', '2.2.2');
        fixture.detectChanges();
    }

    function element<T extends HTMLElement>(testId: string): T | null {
        return (fixture.nativeElement as HTMLElement).querySelector<T>(`[data-testid="${testId}"]`);
    }

    async function toggle(testId: string): Promise<void> {
        // The switch receives its value from ngModel asynchronously.
        await fixture.whenStable();
        element(testId)!.querySelector<HTMLElement>('[role="switch"]')!.click();
        fixture.detectChanges();
    }

    function type(testId: string, value: string): HTMLInputElement {
        const field = element<HTMLInputElement>(testId)!;
        field.value = value;
        field.dispatchEvent(new Event('change'));
        fixture.detectChanges();
        return field;
    }

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    it('locks the settings that the pinned version does not read, but lets those the policy has be removed', async () => {
        create({ timeout: { limit: '2 SECONDS' } }, false);

        expect(element('sandbox-behavior-unavailable')).not.toBeNull();
        expect(element<HTMLInputElement>('sandbox-behavior-characters')!.disabled).toBe(true);
        expect(element<HTMLInputElement>('sandbox-behavior-limit')!.disabled).toBe(false);

        await toggle('sandbox-behavior-timeout');

        expect(latest).toBeUndefined();
    });

    it('limits the run time and refuses an amount that is no whole number', async () => {
        create(undefined);
        expect(element('sandbox-behavior-unavailable')).toBeNull();

        await toggle('sandbox-behavior-timeout');
        expect(latest).toEqual({ timeout: { limit: '5 SECONDS', gracePeriod: '1 SECONDS' } });

        type('sandbox-behavior-limit', '2');
        handlers.setUnit('limit', 'MINUTES');
        type('sandbox-behavior-gracePeriod', '');
        expect(latest?.timeout).toEqual({ limit: '2 MINUTES', gracePeriod: undefined });

        for (const refused of ['', '0', '1.5', 'soon']) {
            expect(type('sandbox-behavior-limit', refused).value).toBe('2');
        }
        expect(latest?.timeout?.limit).toBe('2 MINUTES');
    });

    it('removes the settings of the output that the chosen manager does not allow', async () => {
        create(undefined);
        await toggle('sandbox-behavior-mirror');
        type('sandbox-behavior-characters', '1000');
        expect(type('sandbox-behavior-characters', '-1').value).toBe('1000');
        handlers.setManager('CUSTOM');
        fixture.detectChanges();
        type('sandbox-behavior-custom-manager', ' de.example.ConsoleManager ');
        expect(latest).toEqual({ output: { mirrored: true, maximumCharacters: 1000, managedBy: 'CUSTOM', customManager: 'de.example.ConsoleManager' } });

        handlers.setManager('NONE');
        fixture.detectChanges();
        expect(latest?.output).toEqual({ managedBy: 'NONE', mirrored: undefined, maximumCharacters: undefined, customManager: undefined });
        expect(element<HTMLInputElement>('sandbox-behavior-characters')!.disabled).toBe(true);

        handlers.setManager('IO_TESTER');
        expect(latest).toBeUndefined();
    });

    it('replaces exceptions with a message and sets the detail of violations', async () => {
        create(undefined);
        expect(element('sandbox-behavior-message')).toBeNull();
        await toggle('sandbox-behavior-privileged');
        type('sandbox-behavior-message', 'Look at the hints.');
        handlers.setLevel('LOW');
        fixture.detectChanges();
        expect(latest).toEqual({ feedback: { privilegedOnly: true, message: 'Look at the hints.', violationLevel: 'LOW' } });

        await toggle('sandbox-behavior-privileged');
        handlers.setLevel('HIGH');
        expect(latest).toBeUndefined();
    });

    it('keeps the unit chosen before the amount of an optional duration', () => {
        create({ visibility: { deadline: '2026-12-24 23:59 Europe/Berlin', hideOtherTests: true } });

        handlers.setUnit('extension', 'DAYS');
        fixture.detectChanges();
        expect(latest?.visibility?.extension).toBeUndefined();

        type('sandbox-behavior-extension', '2');
        expect(latest?.visibility?.extension).toBe('2 DAYS');
    });

    it('shows and keeps the time zone of each date', () => {
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key, params) => `${key} ${params?.['zone'] ?? ''}`);
        create({ visibility: { deadline: '2026-12-24 23:59 Europe/Berlin', runBefore: '2026-12-01 08:00 UTC', hideOtherTests: true } });

        expect(element('sandbox-behavior-deadline-zone')?.textContent).toContain('Europe/Berlin');
        expect(element('sandbox-behavior-run-before-zone')?.textContent).toContain('UTC');

        type('sandbox-behavior-run-before', '2026-12-02T09:00');
        expect(latest?.visibility?.runBefore).toBe('2026-12-02 09:00 UTC');

        // A new date starts in the time zone of the deadline.
        type('sandbox-behavior-run-before', '');
        expect(element('sandbox-behavior-run-before-zone')?.textContent).toContain('Europe/Berlin');
        type('sandbox-behavior-run-before', '2026-12-02T09:00');
        expect(latest?.visibility?.runBefore).toBe('2026-12-02 09:00 Europe/Berlin');
        instant.mockRestore();
    });

    it('hides tests until a deadline in the time zone of the policy', async () => {
        create({ visibility: { deadline: '2026-12-24 23:59 America/New_York', hideOtherTests: false } });

        expect(element<HTMLInputElement>('sandbox-behavior-deadline')!.value).toBe('2026-12-24T23:59');
        type('sandbox-behavior-deadline', '2026-12-25T10:00');
        expect(type('sandbox-behavior-deadline', '').value).toBe('2026-12-25T10:00');
        type('sandbox-behavior-run-before', '2026-12-01T08:00');
        type('sandbox-behavior-extension', '36');
        type('sandbox-behavior-hiddenTests', ' de.example.A#first \n\nde.example.B\nde.example.B');
        await toggle('sandbox-behavior-hide-others');

        expect(latest?.visibility).toEqual({
            deadline: '2026-12-25 10:00 America/New_York',
            runBefore: '2026-12-01 08:00 America/New_York',
            extension: '36 HOURS',
            hideOtherTests: true,
            hiddenTests: ['de.example.A#first', 'de.example.B'],
        });

        await toggle('sandbox-behavior-hide');
        expect(latest).toBeUndefined();

        await toggle('sandbox-behavior-hide');
        expect(latest?.visibility).toEqual({ deadline: expect.stringMatching(/^\d{4}-\d{2}-\d{2} 23:59 \S+$/), hideOtherTests: true });
    });
});
