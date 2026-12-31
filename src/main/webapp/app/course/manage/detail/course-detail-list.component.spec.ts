import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { DetailType } from 'app/shared-ui/detail-overview-list/detail-overview-list.component';
import { CourseDetailListComponent } from './course-detail-list.component';

describe('CourseDetailListComponent', () => {
    let fixture: ComponentFixture<CourseDetailListComponent>;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(CourseDetailListComponent);
    });

    it('shows a value beside its name, folds a text away and marks a missing text', async () => {
        fixture.componentRef.setInput('details', [
            { type: DetailType.Text, title: 'points', data: { text: 100 } },
            undefined,
            { type: DetailType.Markdown, title: 'conduct', data: { markdown: 'Be **kind**' } },
            { type: DetailType.Markdown, title: 'welcome', data: { markdown: undefined } },
        ]);
        await fixture.whenStable();

        const element: HTMLElement = fixture.nativeElement;
        expect([...element.querySelectorAll('dt')].map((name) => name.textContent?.trim())).toEqual(['points', 'welcome']);
        expect(element.querySelector('#detail-value-points')?.textContent).toContain('100');
        expect(element.querySelector('#detail-value-welcome jhi-no-data')).toBeTruthy();
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element.querySelector('jhi-form-fold #detail-value-conduct strong')?.textContent).toBe('kind');
        }, 5000);
    });
});
