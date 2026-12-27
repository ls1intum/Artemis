import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathInstructorPageComponent } from 'app/atlas/manage/learning-path-instructor-page/learning-path-instructor-page.component';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute } from '@angular/router';
import { of, throwError } from 'rxjs';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

describe('LearningPathInstructorPageComponent', () => {
    let component: LearningPathInstructorPageComponent;
    let fixture: ComponentFixture<LearningPathInstructorPageComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;
    let courseManagementService: CourseManagementService;
    let getCourseSpy: ReturnType<typeof vi.spyOn>;

    const courseId = 1;

    const course = <Course>{
        id: 1,
        learningPathsEnabled: false,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathInstructorPageComponent],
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
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                { provide: AlertService, useClass: MockAlertService },
                { provide: AccountService, useClass: MockAccountService },
            ],
        }).compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);
        courseManagementService = TestBed.inject(CourseManagementService);

        getCourseSpy = vi.spyOn(courseManagementService, 'findForInstructor').mockReturnValue(
            of(
                new HttpResponse({
                    body: course,
                }),
            ),
        );

        fixture = TestBed.createComponent(LearningPathInstructorPageComponent);
        component = fixture.componentInstance;
    });

    it('should load course', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        expect(getCourseSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(component.learningPathsEnabled()).toBe(course.learningPathsEnabled);
    });

    it('should show error on load course', async () => {
        const alertServiceErrorSpy = vi.spyOn(alertService, 'addAlert');
        getCourseSpy.mockReturnValue(throwError(() => new HttpErrorResponse({ error: 'Error' })));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(alertServiceErrorSpy).toHaveBeenCalledOnce();
    });

    it('should set isLoading correctly on course loading', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should show enable learning paths button if not enabled', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        const enableLearningPathsButton = fixture.nativeElement.querySelector('#enable-learning-paths-button');
        expect(enableLearningPathsButton).toBeDefined();
    });

    it('should enable learning paths', async () => {
        const httpTesting = TestBed.inject(HttpTestingController);
        fixture.detectChanges();
        await fixture.whenStable();

        const enabling = component.enableLearningPaths();
        httpTesting.expectOne({ method: 'PUT', url: '/api/atlas/courses/1/learning-paths/enable' }).flush(null);
        await enabling;

        expect(component.learningPathsEnabled()).toBeTruthy();
    });

    it('should show error on enable learning paths', async () => {
        const alertServiceErrorSpy = vi.spyOn(alertService, 'addAlert');
        vi.spyOn(learningPathApi, 'enableLearningPathsForCourse').mockReturnValue(throwError(() => new Error('Error')));
        fixture.detectChanges();
        await component.enableLearningPaths();

        expect(alertServiceErrorSpy).toHaveBeenCalledOnce();
    });

    it('should set isLoading correctly on enable learning paths', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');
        vi.spyOn(learningPathApi, 'enableLearningPathsForCourse').mockReturnValue(of(undefined));

        await component.enableLearningPaths();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });
});
