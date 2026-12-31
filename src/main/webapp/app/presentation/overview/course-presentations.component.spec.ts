import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, ParamMap, convertToParamMap, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { MockComponent, MockProvider } from 'ng-mocks';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';

import { CourseOverviewService } from 'app/course/overview/services/course-overview.service';
import { CourseTabRefreshService } from 'app/course/overview/services/course-tab-refresh.service';
import { SidebarComponent } from 'app/course/sidebar/sidebar.component';
import { PresentationAssessmentApi } from 'app/openapi/api/presentation-assessment-api';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { CoursePresentationDetailsComponent } from 'app/presentation/overview/course-presentation-details.component';
import { CoursePresentationsComponent } from 'app/presentation/overview/course-presentations.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('CoursePresentationsComponent', () => {
    const presentation: StudentPresentationAssessment = {
        instanceId: 3,
        presentationDate: '2026-09-18T09:15:00+02:00',
        resultPoints: 72.5,
        presentationAssessment: { id: 1, title: 'Requirements Pitch', gradingMethod: 'SCORE', maxPoints: 100 },
    };
    let getPresentationsForStudent: ReturnType<typeof vi.fn<PresentationAssessmentApi['getPresentationsForStudent']>>;
    let courseParams: BehaviorSubject<ParamMap>;
    let tabReselections: Subject<void>;
    let setSidebarCollapseState: ReturnType<typeof vi.fn<CourseOverviewService['setSidebarCollapseState']>>;

    function createComponent(response: Observable<StudentPresentationAssessment[]>): ComponentFixture<CoursePresentationsComponent> {
        getPresentationsForStudent = vi.fn<PresentationAssessmentApi['getPresentationsForStudent']>().mockReturnValue(response);
        TestBed.configureTestingModule({
            imports: [CoursePresentationsComponent],
            providers: [
                MockProvider(PresentationAssessmentApi, { getPresentationsForStudent }),
                MockProvider(CourseTabRefreshService, { reselections: () => tabReselections }),
                MockProvider(CourseOverviewService, { getSidebarCollapseStateFromStorage: () => false, setSidebarCollapseState }),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { parent: { paramMap: courseParams } } },
            ],
        }).overrideComponent(CoursePresentationsComponent, { remove: { imports: [SidebarComponent] }, add: { imports: [MockComponent(SidebarComponent)] } });
        const fixture = TestBed.createComponent(CoursePresentationsComponent);
        fixture.detectChanges();
        return fixture;
    }

    function placeholderText(fixture: ComponentFixture<CoursePresentationsComponent>): string {
        return fixture.nativeElement.querySelector('[data-testid="student-presentations-placeholder"]').textContent;
    }

    beforeEach(() => {
        courseParams = new BehaviorSubject(convertToParamMap({ courseId: '5' }));
        tabReselections = new Subject();
        setSidebarCollapseState = vi.fn<CourseOverviewService['setSidebarCollapseState']>();
    });

    it('should list the presentations of the course with their date and result', () => {
        const fixture = createComponent(of([presentation]));

        expect(getPresentationsForStudent).toHaveBeenCalledExactlyOnceWith(5);
        const [card] = fixture.componentInstance.sidebarData()!.ungroupedData!;
        expect(card).toMatchObject({ id: 3, title: 'Requirements Pitch', subtitleLeft: dayjs(presentation.presentationDate).format('MMM DD, YYYY'), size: 'M' });
        expect(card.subtitleRight).toContain('72.5 / 100');
        expect(placeholderText(fixture)).toContain('artemisApp.presentationAssessment.studentView.selectPresentation');
    });

    it('should tell the student when no presentation is assigned', () => {
        const fixture = createComponent(of([]));

        expect(fixture.componentInstance.sidebarData()!.ungroupedData).toEqual([]);
        expect(placeholderText(fixture)).toContain('artemisApp.presentationAssessment.studentView.noPresentations');
    });

    it('should tell the student when the presentations could not be loaded', () => {
        const fixture = createComponent(throwError(() => new Error('failed')));

        expect(fixture.componentInstance.sidebarData()).toBeUndefined();
        expect(placeholderText(fixture)).toContain('artemisApp.presentationAssessment.studentView.loadFailed');
    });

    it('should report a failed load when a presentation is opened directly', async () => {
        TestBed.configureTestingModule({
            providers: [
                provideRouter([
                    {
                        path: 'courses/:courseId',
                        children: [
                            {
                                path: 'presentations',
                                component: CoursePresentationsComponent,
                                children: [{ path: ':instanceId', component: CoursePresentationDetailsComponent }],
                            },
                        ],
                    },
                ]),
                MockProvider(PresentationAssessmentApi, {
                    getPresentationsForStudent: vi.fn<PresentationAssessmentApi['getPresentationsForStudent']>().mockReturnValue(throwError(() => new Error('failed'))),
                }),
                MockProvider(CourseOverviewService, { getSidebarCollapseStateFromStorage: () => false }),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });

        const harness = await RouterTestingHarness.create('/courses/5/presentations/3');

        const placeholder = harness.routeNativeElement!.querySelector('[data-testid="student-presentations-placeholder"]');
        expect(placeholder?.textContent).toContain('artemisApp.presentationAssessment.studentView.loadFailed');
    });

    it('should load the presentations again when the course changes', () => {
        const fixture = createComponent(of([presentation]));

        courseParams.next(convertToParamMap({ courseId: '6' }));
        fixture.detectChanges();

        expect(getPresentationsForStudent).toHaveBeenLastCalledWith(6);
    });

    it.each([
        { label: 'artemisApp.presentationAssessment.filter.all', ids: [3, 4] },
        { label: 'artemisApp.presentationAssessment.pending', ids: [4] },
        { label: 'artemisApp.presentationAssessment.assessed', ids: [3] },
    ])('should list the matching presentations after a click on $label', ({ label, ids }) => {
        const pendingPresentation: StudentPresentationAssessment = { instanceId: 4, presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'PASS_FAIL' } };
        const fixture = createComponent(of([presentation, pendingPresentation]));
        const buttons = Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('[data-testid="student-presentations-filter"] button'));

        buttons.find((button) => button.textContent?.trim() === label)!.click();

        expect(fixture.componentInstance.sidebarData()!.ungroupedData!.map((card) => card.id)).toEqual(ids);
    });

    it('should keep the list when selecting the tab again fails to reload it', () => {
        const fixture = createComponent(of([presentation]));
        getPresentationsForStudent.mockReturnValue(throwError(() => new Error('failed')));

        tabReselections.next();
        fixture.detectChanges();

        expect(getPresentationsForStudent).toHaveBeenCalledTimes(2);
        expect(fixture.componentInstance.sidebarData()!.ungroupedData).toHaveLength(1);
        expect(placeholderText(fixture)).toContain('artemisApp.presentationAssessment.studentView.selectPresentation');
    });

    it('should collapse the list, remember it and offer to open it again', () => {
        const fixture = createComponent(of([presentation]));

        fixture.debugElement.query(By.css('jhi-sidebar')).triggerEventHandler('toggleSidebar');
        fixture.detectChanges();

        expect(setSidebarCollapseState).toHaveBeenCalledExactlyOnceWith('presentation', true);
        const toggle = fixture.nativeElement.querySelector('[data-testid="student-presentations-placeholder"] [data-testid="course-sidebar-toggle"]');
        toggle.click();
        expect(fixture.componentInstance.isCollapsed()).toBe(false);
    });
});
