import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { HyperionArtifactsComponent } from './hyperion-artifacts.component';

describe('HyperionArtifactsComponent', () => {
    let fixture: ComponentFixture<HyperionArtifactsComponent>;
    let http: HttpTestingController;
    const url = '/api/hyperion/programming-exercises/42/generate-exercise/artifacts';
    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [HyperionArtifactsComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(HyperionArtifactsComponent);
        fixture.componentRef.setInput('jobId', 'one');
        fixture.detectChanges();
        await fixture.whenStable();
    });
    afterEach(() => http.verify());
    const host = () => fixture.nativeElement as HTMLElement;
    const active = () => host().querySelector('tumaet-ui-tab-panel[data-state="active"]');

    it('opens Exercise design first, before the specification is available', async () => {
        expect(host().querySelector('tumaet-ui-tab')?.getAttribute('data-testid')).toBe('hyperion-artifacts-tab-spec');
        expect(active()?.querySelector('[data-testid="hyperion-artifacts-spec-empty"]')).not.toBeNull();
        expect(host().querySelector('[data-testid="hyperion-artifacts-tab-statement"]')).toBeNull();
    });
    it('renders the approved design as soon as status supplies it, without another request', async () => {
        fixture.componentRef.setInput('specDocument', '# Stack contract\n\nPreserve existing operations.');
        fixture.detectChanges();
        await fixture.whenStable();
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(active()?.textContent).toContain('Stack contract');
        }, 5000);
        expect(active()?.textContent).toContain('Preserve existing operations.');
        http.expectNone(url);
    });
    it('shows adaptation files without an empty design tab', async () => {
        fixture.componentRef.setInput('adapting', true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(host().querySelector('[data-testid="hyperion-artifacts-tab-spec"]')).toBeNull();
        expect(active()?.querySelector('jhi-hyperion-file-change-list')).not.toBeNull();
    });
    it('shows a variant design when supplied but not an empty design after a variant ends', async () => {
        fixture.componentRef.setInput('variant', true);
        fixture.componentRef.setInput('running', true);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(active()?.textContent).toContain('variantSpecPending');

        fixture.componentRef.setInput('running', false);
        fixture.componentRef.setInput('terminal', true);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(host().querySelector('[data-testid="hyperion-artifacts-tab-spec"]')).toBeNull();

        fixture.componentRef.setInput('specDocument', '# Variant contract');
        fixture.detectChanges();
        await fixture.whenStable();
        expect(host().querySelector('[data-testid="hyperion-artifacts-tab-spec"]')?.textContent).toContain('variantSpecTitle');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(active()?.textContent).toContain('Variant contract');
        }, 5000);
    });
    it('lists the problem statement with the other files, with no content controls or repository fetches', async () => {
        fixture.componentRef.setInput('files', [
            { type: 'FILE_CHANGE', repo: 'other', path: 'problem-statement.md', action: 'write', turn: 1, timestamp: '' },
            { type: 'FILE_CHANGE', repo: 'solution', path: 'solution/src/Stack.java', action: 'write', turn: 1, timestamp: '' },
        ]);
        fixture.componentRef.setInput('terminal', true);
        fixture.componentRef.setInput('savedToExercise', true);
        host().querySelector<HTMLElement>('[data-testid="hyperion-artifacts-tab-files"]')!.click();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(active()?.textContent).toContain('problem-statement.md');
        expect(active()?.textContent).toContain('Stack.java');
        expect(active()?.querySelector('button')).toBeNull();
        expect(host().querySelector('jhi-hyperion-file-content, jhi-hyperion-repository-preview')).toBeNull();
        http.expectNone(url);
    });
    function openDraft() {
        fixture.componentRef.setInput('previewExerciseId', 42);
        fixture.detectChanges();
        TestBed.tick();
        http.expectNone(url);
        host().querySelector<HTMLElement>('[data-testid="hyperion-artifacts-tab-draft"]')!.click();
        fixture.detectChanges();
        TestBed.tick();
        return http.expectOne(url);
    }

    it('loads the draft only on demand and shows incomplete content as read-only text', async () => {
        openDraft().flush({
            jobId: 'one',
            completeness: 'PARTIAL',
            problemStatement: '# Book a room',
            files: [{ repo: 'template', path: 'Room.java', content: '<input>class Room {}' }],
        });
        await fixture.whenStable();
        fixture.detectChanges();
        expect(active()?.textContent).toContain('Book a room');
        expect(active()?.querySelector('h3')?.textContent).toContain('statementTitle');
        expect(active()?.querySelector('output')?.textContent).toContain('draftPartial');
        expect(active()?.querySelector('summary')?.textContent).toContain('template/Room.java');
        expect(active()?.querySelector('code')?.textContent).toBe('<input>class Room {}');
        expect(active()?.querySelector('input, textarea, button')).toBeNull();

        fixture.componentRef.setInput('previewExerciseId', undefined);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(host().textContent).not.toContain('Book a room');
        expect(active()?.querySelector('[data-testid="hyperion-artifacts-spec-empty"]')).not.toBeNull();
    });

    it('discards the exercise snapshot if a different job has taken over', async () => {
        openDraft().flush({ jobId: 'two', completeness: 'COMPLETE', problemStatement: 'Other draft', files: [] });
        await fixture.whenStable();
        fixture.detectChanges();
        expect(host().textContent).not.toContain('Other draft');
        expect(active()?.textContent).toContain('loadFailed');
    });

    it('never labels a retained design alone as a verified exercise', async () => {
        openDraft().flush({ jobId: 'one', completeness: 'PARTIAL', specDocument: 'Working design', files: [] });
        await fixture.whenStable();
        fixture.detectChanges();
        expect(active()?.textContent).toContain('loadFailed');
        expect(active()?.textContent).not.toContain('draftHint');
    });

    it('cancels the request when the inspected run changes', () => {
        const pending = openDraft();
        fixture.componentRef.setInput('jobId', 'two');
        fixture.detectChanges();
        TestBed.tick();
        expect(pending.cancelled).toBe(true);
    });

    it('does not move a chosen tab when the spec arrives, but resets to design for a new run', async () => {
        host().querySelector<HTMLElement>('[data-testid="hyperion-artifacts-tab-files"]')!.click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.componentRef.setInput('specDocument', '# New design');
        fixture.detectChanges();
        await fixture.whenStable();
        expect(active()?.querySelector('jhi-hyperion-file-change-list')).not.toBeNull();
        fixture.componentRef.setInput('jobId', 'two');
        fixture.detectChanges();
        await fixture.whenStable();
        expect(active()?.querySelector('[data-testid="hyperion-artifacts-spec"]')).not.toBeNull();
    });
});
