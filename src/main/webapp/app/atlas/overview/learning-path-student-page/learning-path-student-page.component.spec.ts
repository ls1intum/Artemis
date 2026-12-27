import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathStudentPageComponent } from 'app/atlas/overview/learning-path-student-page/learning-path-student-page.component';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { LearningPathNavComponent } from 'app/atlas/overview/learning-path-student-nav/learning-path-student-nav.component';
import { By } from '@angular/platform-browser';
import { LearningPathExerciseComponent } from 'app/atlas/overview/learning-path-exercise/learning-path-exercise.component';
import { LearningPathLectureUnitComponent } from 'app/atlas/overview/learning-path-lecture-unit/learning-path-lecture-unit.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { LearningPath } from 'app/openapi/model/learning-path';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ScienceService } from 'app/foundation/science/science.service';
import { MockProvider } from 'ng-mocks';

describe('LearningPathStudentPageComponent', () => {
    let component: LearningPathStudentPageComponent;
    let fixture: ComponentFixture<LearningPathStudentPageComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;

    const learningPath: LearningPath = {
        id: 1,
        progress: 0,
        startedByStudent: false,
    };
    const courseId = 2;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathStudentPageComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            params: of({
                                courseId: courseId,
                            }),
                        },
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useClass: MockAlertService },
                {
                    provide: LearningPathApi,
                    useValue: {
                        getLearningPathForCurrentUser: vi.fn().mockReturnValue(of(learningPath)),
                        generateLearningPathForCurrentUser: vi.fn().mockReturnValue(of(learningPath)),
                        startLearningPathForCurrentUser: vi.fn().mockReturnValue(of(undefined)),
                    },
                },
                MockProvider(ScienceService),
            ],
        })
            .overrideComponent(LearningPathStudentPageComponent, {
                remove: {
                    imports: [LearningPathExerciseComponent, LearningPathLectureUnitComponent],
                },
                add: {
                    imports: [LearningPathNavComponent],
                },
            })
            .compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);

        fixture = TestBed.createComponent(LearningPathStudentPageComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should get learning path', async () => {
        const getLearningPathIdSpy = vi.spyOn(learningPathApi, 'getLearningPathForCurrentUser').mockReturnValue(of(learningPath));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(getLearningPathIdSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(component.learningPath()).toEqual(learningPath);
    });

    it('should show navigation when learning path has been started', async () => {
        const learningPath: LearningPath = {
            id: 1,
            progress: 0,
            startedByStudent: true,
        };
        vi.spyOn(learningPathApi, 'getLearningPathForCurrentUser').mockReturnValueOnce(of(learningPath));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const navComponent = fixture.debugElement.query(By.directive(LearningPathNavComponent));
        expect(navComponent).toBeTruthy();
    });

    it('should show error when learning path could not be loaded', async () => {
        const getLearningPathIdSpy = vi.spyOn(learningPathApi, 'getLearningPathForCurrentUser').mockReturnValue(throwError(() => new Error()));
        const alertServiceErrorSpy = vi.spyOn(alertService, 'addAlert');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(getLearningPathIdSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(alertServiceErrorSpy).toHaveBeenCalledOnce();
    });

    it('should set isLoading correctly during learning path load', async () => {
        vi.spyOn(learningPathApi, 'getLearningPathForCurrentUser').mockReturnValue(of(learningPath));
        const loadingSpy = vi.spyOn(component.isLearningPathLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(loadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(loadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should generate learning path on start when not found', async () => {
        vi.spyOn(learningPathApi, 'getLearningPathForCurrentUser').mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
        const generateLearningPathSpy = vi.spyOn(learningPathApi, 'generateLearningPathForCurrentUser').mockReturnValue(of(learningPath));
        const startSpy = vi.spyOn(learningPathApi, 'startLearningPathForCurrentUser');
        const alertSpy = vi.spyOn(alertService, 'error');

        fixture.detectChanges();
        await fixture.whenStable();
        expect(alertSpy).not.toHaveBeenCalled();

        await component.startLearningPath();

        expect(component.learningPath()).toEqual({ ...learningPath, startedByStudent: true });
        expect(generateLearningPathSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(startSpy).toHaveBeenCalledExactlyOnceWith(learningPath.id);
    });

    it('should set learning path to started', async () => {
        const startedSpy = vi.spyOn(learningPathApi, 'startLearningPathForCurrentUser');
        fixture.detectChanges();
        await fixture.whenStable();

        await component.startLearningPath();

        expect(component.learningPath()).toEqual({ ...learningPath, startedByStudent: true });
        expect(startedSpy).toHaveBeenCalledExactlyOnceWith(learningPath.id);
    });

    it('should set isLoading correctly during learning path start', async () => {
        const loadingSpy = vi.spyOn(component.isLearningPathLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(loadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(loadingSpy).toHaveBeenNthCalledWith(2, false);
    });
});
