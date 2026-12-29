import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseStatisticsPerformanceComponent } from './course-statistics-performance.component';

describe('CourseStatisticsPerformanceComponent', () => {
    const url = '/api/exercise/courses/589/charts/peer-comparison';
    const deadline = '2026-10-10T12:00:00Z';
    let fixture: ComponentFixture<CourseStatisticsPerformanceComponent>;
    let component: CourseStatisticsPerformanceComponent;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CourseStatisticsPerformanceComponent],
            providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: TranslateService, useClass: MockTranslateService }],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(CourseStatisticsPerformanceComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 589);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.useRealTimers();
        http.verify();
    });

    function find(id: string): HTMLElement | null {
        return fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
    }

    it('shows grouped scores with clickable exercise titles and preserves zero, extra credit and missing scores', () => {
        http.expectOne(url).flush({
            hasMore: false,
            exercises: [
                { exerciseId: 1, exerciseTitle: 'Assessed zero', ownScore: 0, peerAverage: 30, deadline },
                { exerciseId: 2, exerciseTitle: 'Pending', peerAverage: 40, deadline },
                { exerciseId: 3, exerciseTitle: 'Extra', ownScore: 120, deadline },
            ],
        });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('tumaet-ui-checkbox')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('artemisApp.courseOverview.statistics.redesign.comparisonExplanation');
        expect(component.maximum()).toBe(120);
        const scores = (id: string) => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll(`[data-testid="${id}"]`)).map((el) => el.textContent);
        expect(scores('performance-own')).toEqual([expect.stringContaining('0%'), expect.stringContaining('—'), expect.stringContaining('120%')]);
        expect(scores('performance-peer')).toEqual([expect.stringContaining('30%'), expect.stringContaining('40%'), expect.stringContaining('—')]);
        expect(find('performance-exercise')?.getAttribute('href')).toBe('/courses/589/exercises/1');
    });

    it('renders a single personal zero without peer bars', () => {
        http.expectOne(url).flush({ hasMore: false, groupCount: 0, peerCount: 0, exercises: [{ exerciseId: 1, ownScore: 0, deadline }] });
        fixture.detectChanges();
        expect(find('performance-peer')).toBeNull();
        expect(find('performance-own')?.textContent).toContain('0%');
        expect(fixture.nativeElement.textContent).toContain('artemisApp.courseOverview.statistics.redesign.comparisonUnavailable');
    });

    it('navigates both ways across a short first week using the last deadline and ID, even from a page without scores', () => {
        const first = {
            exercises: [
                { exerciseId: 9, deadline, ownScore: 80 },
                { exerciseId: 8, deadline },
            ],
            hasMore: true,
        };
        http.expectOne(url).flush(first);
        fixture.detectChanges();
        find('performance-older')?.click();
        fixture.detectChanges();
        const older = http.expectOne(`${url}?before=2026-10-10T12%3A00%3A00Z&beforeId=8`);
        older.flush({ exercises: [{ exerciseId: 7, exerciseTitle: 'Unattempted', deadline }], hasMore: false });
        fixture.detectChanges();
        expect(find('performance-exercise')?.textContent).toContain('Unattempted');
        expect(find('performance-exercise')?.getAttribute('href')).toBe('/courses/589/exercises/7');
        expect(find('performance-own')?.textContent).toContain('—');
        expect(find('performance-peer')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('noPageScores');
        expect(find('performance-older')?.hasAttribute('disabled')).toBe(true);
        find('performance-newer')?.click();
        fixture.detectChanges();
        http.expectOne(url).flush(first);
        fixture.detectChanges();
        expect(component.history()).toEqual([]);
        expect(find('performance-newer')?.hasAttribute('disabled')).toBe(true);
    });

    it('resets the cursor on filter changes, debounces search and applies category exclusions before pagination', () => {
        vi.useFakeTimers();
        http.expectOne(url).flush({ exercises: [{ exerciseId: 8, deadline }], hasMore: true });
        fixture.detectChanges();
        component.older();
        fixture.detectChanges();
        const older = http.expectOne(`${url}?before=2026-10-10T12%3A00%3A00Z&beforeId=8`);
        fixture.componentRef.setInput('excludedExerciseIds', [8, 9]);
        component.type.set(ExerciseType.FILE_UPLOAD);
        component.search.set('L');
        fixture.detectChanges();
        expect(older.cancelled).toBe(true);
        vi.advanceTimersByTime(180);
        component.search.set(' Loop & quiz ');
        fixture.detectChanges();
        vi.advanceTimersByTime(249);
        http.expectNone((req) => req.url.startsWith(url));
        vi.advanceTimersByTime(1);
        const filtered = http.expectOne((req) => req.url.startsWith(url));
        // The server reads the excluded IDs from one value, and an unset filter or cursor is not sent.
        expect(Array.from(new URLSearchParams(filtered.request.url.split('?')[1]))).toEqual([
            ['search', 'Loop & quiz'],
            ['type', 'file-upload'],
            ['excludedIds', '8,9'],
        ]);
        filtered.flush({ hasMore: false, exercises: [] });
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain('noGradedResults');
    });

    it('keeps the filters on an older page and stays there when the parent passes the same exclusions in a new array', () => {
        vi.useFakeTimers();
        http.expectOne(url).flush({ exercises: [], hasMore: false });
        fixture.componentRef.setInput('excludedExerciseIds', [8, 9]);
        component.type.set(ExerciseType.FILE_UPLOAD);
        component.search.set('Loop & quiz');
        fixture.detectChanges();
        vi.advanceTimersByTime(250);
        http.expectOne((req) => req.url.startsWith(url)).flush({ exercises: [{ exerciseId: 7, deadline }], hasMore: true });
        fixture.detectChanges();
        find('performance-older')?.click();
        fixture.detectChanges();
        const older = http.expectOne((req) => req.url.startsWith(url));
        expect(Array.from(new URLSearchParams(older.request.url.split('?')[1]))).toEqual([
            ['search', 'Loop & quiz'],
            ['type', 'file-upload'],
            ['excludedIds', '8,9'],
            ['before', deadline],
            ['beforeId', '7'],
        ]);
        older.flush({ exercises: [{ exerciseId: 6, deadline }], hasMore: false });
        fixture.componentRef.setInput('excludedExerciseIds', [8, 9]);
        fixture.detectChanges();
        // A lost cursor would send the search again only after its delay.
        vi.advanceTimersByTime(250);
        http.expectNone((req) => req.url.startsWith(url));
        expect(find('performance-exercise')?.getAttribute('href')).toBe('/courses/589/exercises/6');
        expect(find('performance-newer')?.hasAttribute('disabled')).toBe(false);
    });

    it('cancels old course requests, clears active filters on course change and refreshes on reselection', () => {
        const old = http.expectOne(url);
        component.type.set(ExerciseType.QUIZ);
        fixture.detectChanges();
        expect(old.cancelled).toBe(true);
        const filtered = http.expectOne(`${url}?type=quiz`);
        fixture.componentRef.setInput('courseId', 590);
        fixture.detectChanges();
        expect(filtered.cancelled).toBe(true);
        const newUrl = '/api/exercise/courses/590/charts/peer-comparison';
        http.expectOne(newUrl).flush({ hasMore: false, exercises: [], groupCount: 0, peerCount: 0 });
        fixture.componentRef.setInput('refresh', 1);
        fixture.detectChanges();
        http.expectOne(newUrl).flush({ hasMore: false, exercises: [], groupCount: 0, peerCount: 0 });
    });

    it('shows a failed request independently and retries without inventing empty statistics', () => {
        http.expectOne(url).flush({}, { status: 503, statusText: 'Unavailable' });
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain('comparisonError');
        find('performance-retry')?.click();
        fixture.detectChanges();
        http.expectOne(url).flush({ hasMore: false, exercises: [] });
        fixture.detectChanges();
        expect(component.failed()).toBe(false);
        expect(fixture.nativeElement.textContent).toContain('noGradedResults');
    });
});
