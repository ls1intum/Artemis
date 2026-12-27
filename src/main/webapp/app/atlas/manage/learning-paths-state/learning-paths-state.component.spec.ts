import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathsStateComponent } from 'app/atlas/manage/learning-paths-state/learning-paths-state.component';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { provideHttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HealthStatus } from 'app/openapi/model/health-status';
import { LearningPathHealth } from 'app/openapi/model/learning-path-health';
import { MockRouter } from 'test/helpers/mocks/mock-router';

describe('LearningPathsStateComponent', () => {
    let component: LearningPathsStateComponent;
    let fixture: ComponentFixture<LearningPathsStateComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;
    let router: Router;
    let getLearningPathHealthStatusSpy: ReturnType<typeof vi.spyOn>;

    const courseId = 1;

    const learningPathHealth = <LearningPathHealth>{
        missingLearningPaths: 1,
        status: [HealthStatus.Missing, HealthStatus.NoCompetencies, HealthStatus.NoRelations],
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathsStateComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                { provide: AlertService, useClass: MockAlertService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            parent: {
                                params: of({
                                    courseId: courseId,
                                }),
                            },
                        },
                    },
                },
                {
                    provide: Router,
                    useClass: MockRouter,
                },
            ],
        }).compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);
        router = TestBed.inject(Router);

        getLearningPathHealthStatusSpy = vi.spyOn(learningPathApi, 'getHealthStatusForCourse').mockReturnValue(of(learningPathHealth));

        fixture = TestBed.createComponent(LearningPathsStateComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', courseId);
    });

    it('should load learning path health status', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const learningPathsStateContainer = fixture.nativeElement.querySelectorAll('.learning-paths-state-container');

        expect(learningPathsStateContainer).toHaveLength(learningPathHealth.status!.length);
        expect(getLearningPathHealthStatusSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(component.learningPathHealthState()).toEqual(learningPathHealth.status);
    });

    it('should show no state for a healthy course, whose empty status the server omits', async () => {
        getLearningPathHealthStatusSpy.mockReturnValue(of({}));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.learning-paths-state-container')).toBeNull();
        expect(fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.learningPathManagement.learningPathsState.emptyState"]')).not.toBeNull();
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should show error when loading fails', async () => {
        vi.spyOn(learningPathApi, 'getHealthStatusForCourse').mockReturnValue(throwError(() => new Error('Error loading learning path health status')));
        const onErrorSpy = vi.spyOn(alertService, 'addAlert');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(onErrorSpy).toHaveBeenCalledOnce();
    });

    it.each([HealthStatus.NoCompetencies, HealthStatus.NoRelations])('should navigate to competencies page on %s status', async (status) => {
        const navigateSpy = vi.spyOn(router, 'navigate');
        getLearningPathHealthStatusSpy.mockReturnValue(of({ ...learningPathHealth, status: [status] }));

        await clickHealthStateButton(`#health-state-button-${status}`);

        expect(navigateSpy).toHaveBeenCalledExactlyOnceWith(['../competency-management'], { relativeTo: TestBed.inject(ActivatedRoute) });
    });

    it('should generate missing learning paths', async () => {
        const generateMissingLearningPathsSpy = vi.spyOn(learningPathApi, 'generateMissingLearningPathsForCourse').mockReturnValue(of(undefined));
        const successSpy = vi.spyOn(alertService, 'success');
        getLearningPathHealthStatusSpy.mockReturnValue(of({ ...learningPathHealth, status: [HealthStatus.Missing] }));

        await clickHealthStateButton(`#health-state-button-${HealthStatus.Missing}`);

        expect(generateMissingLearningPathsSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(successSpy).toHaveBeenCalledOnce();
        expect(getLearningPathHealthStatusSpy).toHaveBeenNthCalledWith(2, courseId);
    });

    it('should show error when generating missing learning paths fails', async () => {
        vi.spyOn(learningPathApi, 'generateMissingLearningPathsForCourse').mockReturnValue(throwError(() => new Error('Error generating missing learning paths')));
        const onErrorSpy = vi.spyOn(alertService, 'addAlert');
        getLearningPathHealthStatusSpy.mockReturnValue(of({ ...learningPathHealth, status: [HealthStatus.Missing] }));

        await clickHealthStateButton(`#health-state-button-${HealthStatus.Missing}`);

        expect(onErrorSpy).toHaveBeenCalledOnce();
    });

    async function clickHealthStateButton(selector: string) {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const healthStateButton = fixture.nativeElement.querySelector(selector);
        healthStateButton.click();

        fixture.detectChanges();
        await fixture.whenStable();
    }
});
