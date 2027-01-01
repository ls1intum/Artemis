import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { HyperionRefinementPreviewComponent } from './hyperion-refinement-preview.component';

describe('HyperionRefinementPreviewComponent', () => {
    let fixture: ComponentFixture<HyperionRefinementPreviewComponent>;
    let http: HttpTestingController;
    const url = '/api/hyperion/programming-exercises/42/refinements/jobs/job';
    const find = (id: string) => fixture.nativeElement.querySelector('[data-testid="refinement-' + id + '"]') as HTMLElement | null;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [HyperionRefinementPreviewComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(HyperionRefinementPreviewComponent);
        fixture.componentRef.setInput('exerciseId', 42);
        fixture.componentRef.setInput('jobId', 'job');
        fixture.detectChanges();
        TestBed.tick();
    });

    afterEach(() => http.verify());

    async function render(jobId = 'job', expiresAt = '2099-01-01T10:00:00Z') {
        http.expectOne(url + '/preview').flush({
            jobId,
            digest: 'abc',
            expiresAt,
            scope: 'TESTS',
            reviewFindings: 1,
            testCount: 4,
            changes: [
                { path: 'problem-statement.md', before: 'The original words', after: 'The revised words' },
                { path: 'tests/new', after: '<script>unsafe()</script>' },
                { path: 'tests/old', before: 'Old test' },
            ],
        });
        await fixture.whenStable();
        fixture.detectChanges();
    }

    it('shows a real diff and approves only the captured digest once', async () => {
        await render();
        expect(find('diff')?.querySelector('del')?.textContent).toBeTruthy();
        expect(find('diff')?.querySelector('ins')?.textContent).toBeTruthy();
        expect(find('preview')?.textContent).toContain('review.refinement.findings');
        const choices = fixture.nativeElement.querySelectorAll('button[aria-pressed]');
        choices[1].click();
        fixture.detectChanges();
        expect(find('diff')?.querySelector('script')).toBeNull();
        expect(find('diff')?.querySelector('ins')?.textContent).toContain('<script>');
        choices[2].click();
        fixture.detectChanges();
        expect(find('diff')?.querySelector('del')?.textContent).toBe('Old test');
        const button = find('approve')!.querySelector('button')!;
        button.click();
        button.click();
        const approval = http.expectOne(url + '/approve/abc');
        expect(approval.request.method).toBe('POST');
        expect(approval.request.body).toBeNull();
        approval.flush(null, { status: 202, statusText: 'Accepted' });
        fixture.detectChanges();
        expect(find('preview')?.textContent).toContain('review.refinement.accepted');
        expect(find('approve')).toBeNull();
    });

    it('discards through the existing cancellation path without approving', async () => {
        const cancel = vi.fn();
        fixture.componentInstance.cancelled.subscribe(cancel);
        await render();
        find('discard')!.querySelector('button')!.click();
        expect(cancel).toHaveBeenCalledExactlyOnceWith({ exerciseId: 42, jobId: 'job' });
    });

    it.each([
        ['other', '2099-01-01T10:00:00Z'],
        ['job', '2001-01-01T10:00:00Z'],
    ])('hides stale or expired drafts (%s, %s)', async (job, expires) => {
        await render(job, expires);
        expect(find('diff')).toBeNull();
        expect(find('approve')).toBeNull();
        expect(find('preview')?.textContent).toContain('review.refinement.unavailable');
    });

    it('does not claim the revision was saved when approval is rejected', async () => {
        await render();
        find('approve')!.querySelector('button')!.click();
        http.expectOne(url + '/approve/abc').flush(null, { status: 409, statusText: 'Conflict' });
        fixture.detectChanges();
        expect(find('preview')?.textContent).toContain('review.refinement.failed');
        expect(find('approve')).toBeNull();
    });
});
