/**
 * Vitest tests for HealthModalComponent.
 */
import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HealthModalComponent } from 'app/admin/health/health-modal.component';
import { ServiceHealth } from 'app/openapi/model/service-health';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const DISK_SPACE: ServiceHealth = { key: 'diskSpace', group: 'infrastructure', status: 'UP', responseTimeMs: 1, history: [] };

describe('HealthModalComponent', () => {
    let fixture: ComponentFixture<HealthModalComponent>;
    let comp: HealthModalComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [HealthModalComponent],
        })
            .overrideTemplate(HealthModalComponent, '<button data-testid="dismiss-button" (click)="dismiss()"></button>')
            .compileComponents();

        fixture = TestBed.createComponent(HealthModalComponent);
        comp = fixture.componentInstance;
    });

    it('should convert basic types to string', () => {
        expect(comp.readableValue(42)).toBe('42');
    });

    it('should stringify objects to parsable JSON', () => {
        const object = {
            foo: 'bar',
            bar: 42,
        };
        const result = comp.readableValue(object);
        expect(JSON.parse(result)).toEqual(object);
    });

    it('should parse GB-value to String for diskSpace', () => {
        fixture.componentRef.setInput('health', DISK_SPACE);
        fixture.detectChanges();
        const gbValueInByte = 4156612385;
        const expectedString = '3.87 GB';
        expect(comp.readableValue(gbValueInByte)).toBe(expectedString);
    });

    it('should parse MB-value to String for diskSpace', () => {
        fixture.componentRef.setInput('health', DISK_SPACE);
        fixture.detectChanges();
        const mbValueInByte = 41566;
        const expectedString = '0.04 MB';
        expect(comp.readableValue(mbValueInByte)).toBe(expectedString);
    });

    it('should recognize build agents arrays by key even when empty', () => {
        expect(comp.isBuildAgentsArray([], 'buildAgents')).toBe(true);
        expect(comp.isBuildAgentsArray([], 'notBuildAgents')).toBe(false);
        expect(comp.isBuildAgentsArray('notAnArray', 'buildAgents')).toBe(false);
    });

    it('should format simplified build agent data', () => {
        const buildAgents = [
            {
                name: 'agent-1',
                displayName: 'Agent One',
                memberAddress: '10.0.0.1',
                status: 'ACTIVE',
                currentJobs: 1,
                maxJobs: 4,
                runningJobs: ['job-1', 2],
            },
        ];

        const result = comp.formatBuildAgents(buildAgents, 'buildAgents');

        expect(result).toEqual([
            {
                displayName: 'Agent One',
                name: 'agent-1',
                memberAddress: '10.0.0.1',
                status: 'ACTIVE',
                currentJobs: 1,
                maxJobs: 4,
                runningJobNames: ['job-1', '2'],
            },
        ]);
    });

    it('should format legacy build agent data', () => {
        const buildAgents = [
            {
                buildAgent: {
                    name: 'legacy-agent',
                    displayName: 'Legacy Agent',
                    memberAddress: '192.168.0.1',
                },
                status: 'IDLE',
                numberOfCurrentBuildJobs: 0,
                maxNumberOfConcurrentBuildJobs: 2,
                runningBuildJobs: [{ name: 'job-a', id: 'job-a-id' }, { id: 'job-b-id' }],
                buildAgentDetails: {
                    gitRevision: 'abc123',
                    startDate: '2025-01-01T12:00:00Z',
                },
            },
        ];

        const result = comp.formatBuildAgents(buildAgents, 'buildAgents');

        expect(result).toEqual([
            {
                displayName: 'Legacy Agent',
                name: 'legacy-agent',
                memberAddress: '192.168.0.1',
                status: 'IDLE',
                currentJobs: 0,
                maxJobs: 2,
                runningJobNames: ['job-a', 'job-b-id'],
                gitRevision: 'abc123',
                startDate: '2025-01-01T12:00:00Z',
            },
        ]);
    });

    it('should map build agent status to the correct badge severity', () => {
        expect(comp.getStatusBadgeSeverity('ACTIVE')).toBe('success');
        expect(comp.getStatusBadgeSeverity('IDLE')).toBe('secondary');
        expect(comp.getStatusBadgeSeverity('PAUSED')).toBe('warn');
        expect(comp.getStatusBadgeSeverity('SELF_PAUSED')).toBe('warn');
        expect(comp.getStatusBadgeSeverity('UNKNOWN_STATUS')).toBe('secondary');
    });

    it('should set visible to false when dismiss is called', () => {
        comp.visible.set(true);

        comp.dismiss();

        expect(comp.visible()).toBe(false);
    });

    it('should format the other primitive values of a detail', () => {
        expect(comp.readableValue(true)).toBe('true');
        expect(comp.readableValue(10n)).toBe('10');
        expect(comp.readableValue('text')).toBe('text');
        expect(comp.readableValue(undefined)).toBe('undefined');
    });

    it('should detect build agents without the key of the detail', () => {
        expect(comp.isBuildAgentsArray([{ name: 'a', maxJobs: 1 }])).toBe(true);
        expect(comp.isBuildAgentsArray([{ buildAgent: {}, maxNumberOfConcurrentBuildJobs: 1 }])).toBe(true);
        expect(comp.isBuildAgentsArray([{ other: 1 }])).toBe(false);
        expect(comp.isBuildAgentsArray(['text'])).toBe(false);
        expect(comp.isBuildAgentsArray([])).toBe(false);
        expect(comp.isBuildAgentsArray([1], 'buildAgents')).toBe(false);
    });

    it('should format nothing that is not a list of build agents', () => {
        expect(comp.formatBuildAgents('text', 'buildAgents')).toEqual([]);
        expect(comp.formatBuildAgents([{ unrelated: true }])).toEqual([]);
    });

    it('should fall back to safe values for incomplete build agents', () => {
        const [simplified] = comp.formatBuildAgents([{ maxJobs: Number.NaN, runningJobs: 'none' }], 'buildAgents');
        expect(simplified).toEqual({ displayName: 'Unknown', name: 'Unknown', memberAddress: '', status: 'UNKNOWN', currentJobs: 0, maxJobs: 0, runningJobNames: [] });

        const [legacy] = comp.formatBuildAgents(
            [{ buildAgent: { name: 7 }, runningBuildJobs: [{ id: 5 }], buildAgentDetails: { gitRevision: 12, startDate: false } }],
            'buildAgents',
        );
        expect(legacy).toMatchObject({ name: '7', currentJobs: 1, runningJobNames: ['5'], gitRevision: '12', startDate: 'false' });
    });
});

describe('HealthModalComponent with its template', () => {
    it('should summarize what runs behind the service above the raw properties', async () => {
        await TestBed.configureTestingModule({
            imports: [HealthModalComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();
        const fixture = TestBed.createComponent(HealthModalComponent);
        fixture.componentRef.setInput('health', {
            key: 'db',
            group: 'infrastructure',
            status: 'UP',
            product: 'PostgreSQL',
            version: '18.7',
            url: 'jdbc:postgresql://db:5432/artemis',
            responseTimeMs: 12,
            details: { validationQuery: 'isValid()' },
        } satisfies ServiceHealth);
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();
        await fixture.whenStable();

        const dialog = document.body.querySelector('[data-testid="health-modal-summary"]');
        expect(dialog?.querySelector('[data-testid="health-modal-product"]')?.textContent).toContain('PostgreSQL');
        expect(dialog?.querySelector('[data-testid="health-modal-version"]')?.textContent).toContain('18.7');
        expect(dialog?.textContent).toContain('jdbc:postgresql://db:5432/artemis');
        expect(dialog?.textContent).toContain('12 ms');
    });
});
