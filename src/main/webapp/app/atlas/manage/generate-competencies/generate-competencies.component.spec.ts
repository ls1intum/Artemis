import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockDirective, MockProvider } from 'ng-mocks';
import { CompetencyFormControlsWithViewed, GenerateCompetenciesComponent } from 'app/atlas/manage/generate-competencies/generate-competencies.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { FormControl, FormGroup } from '@angular/forms';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ActivatedRoute, Router } from '@angular/router';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { Subject, of, throwError } from 'rxjs';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { Competency, CompetencyTaxonomy } from 'app/atlas/shared/entities/competency.model';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { CompetencyRecommendationDetailComponent } from 'app/atlas/manage/generate-competencies/competency-recommendation-detail.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { CourseDescriptionFormComponent } from 'app/atlas/manage/generate-competencies/course-description-form.component';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { IrisRunState } from 'app/iris/shared/entities/iris-activity.model';
import { Course } from 'app/course/shared/entities/course.model';
import { CompetencyRecommendation } from 'app/atlas/manage/generate-competencies/generate-competencies.component';

describe('GenerateCompetenciesComponent', () => {
    let fixture: ComponentFixture<GenerateCompetenciesComponent>;
    let comp: GenerateCompetenciesComponent;
    type GenerationUpdate = { runState: IrisRunState; result?: CompetencyRecommendation[] };
    let mockWebSocketSubject: Subject<GenerationUpdate>;

    beforeEach(async () => {
        mockWebSocketSubject = new Subject<GenerationUpdate>();

        await TestBed.configureTestingModule({
            imports: [
                GenerateCompetenciesComponent,
                CompetencyRecommendationDetailComponent,
                DocumentationButtonComponent,
                CourseDescriptionFormComponent,
                ButtonComponent,
                ArtemisTranslatePipe,
                MockDirective(FeatureToggleDirective),
                TranslateDirective,
            ],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ courseId: 1 }) },
                { provide: Router, useClass: MockRouter },
                {
                    provide: WebsocketService,
                    useValue: {
                        subscribe: vi.fn(() => mockWebSocketSubject.asObservable()),
                    },
                },
                MockProvider(CourseManagementService),
                MockProvider(CourseCompetencyService),
                MockProvider(CompetencyService),
                AlertService,
                ArtemisTranslatePipe,
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(GenerateCompetenciesComponent);
        comp = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize the form with the course description', async () => {
        const courseDescription = 'Course Description';
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForInstructor').mockReturnValue(of(new HttpResponse({ body: { description: courseDescription } })));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(comp.courseDescriptionForm().courseDescriptionControl.value).toBe(courseDescription);
    });

    it('should add competency recommendations', () => {
        fixture.detectChanges();
        const courseDescription = 'Course Description';
        const getSpy = vi.spyOn(TestBed.inject(CourseCompetencyApi), 'generateCompetenciesFromCourseDescription').mockReturnValue(of(undefined));

        //expect no recommendations to exist at the start
        expect(fixture.debugElement.queryAll(By.directive(CompetencyRecommendationDetailComponent))).toHaveLength(0);
        expect(comp.competencies.value).toHaveLength(0);

        comp.getCompetencyRecommendations(courseDescription);
        const websocketMessage = {
            runState: IrisRunState.FINISHED,
            result: [{ title: 'Title', description: 'Description', taxonomy: CompetencyTaxonomy.ANALYZE }],
        };
        mockWebSocketSubject.next(websocketMessage);
        fixture.changeDetectorRef.detectChanges();

        expect(fixture.debugElement.queryAll(By.directive(CompetencyRecommendationDetailComponent))).toHaveLength(1);
        expect(comp.competencies.value).toHaveLength(1);
        expect(getSpy).toHaveBeenCalledOnce();
    });

    it('should send the course description with the suggestions in the form and the competencies of the course', () => {
        const stored = new Competency();
        stored.id = 7;
        stored.title = 'Stored';
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getAllForCourse').mockReturnValue(of([stored]));
        fixture.detectChanges();
        comp.competencies.push(createCompetencyFormGroup('Suggested', 'Description', CompetencyTaxonomy.ANALYZE, true));

        comp.getCompetencyRecommendations('Course Description');

        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'POST', url: '/api/atlas/courses/1/course-competencies/generate-from-description' });
        expect(request.request.body).toEqual({
            courseDescription: 'Course Description',
            currentCompetencies: [
                { title: 'Suggested', description: 'Description', taxonomy: 'ANALYZE' },
                { title: 'Stored', description: undefined, taxonomy: undefined },
            ],
        });

        // The server answers without a body; the suggestions follow on the websocket.
        const subscribeSpy = TestBed.inject(WebsocketService).subscribe;
        expect(subscribeSpy).not.toHaveBeenCalled();
        request.flush(null, { status: 202, statusText: 'Accepted' });
        expect(subscribeSpy).toHaveBeenCalledExactlyOnceWith('/user/topic/iris/competencies/1');
    });

    it('should open modal to remove competency recommendations', () => {
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const openSpy = vi.spyOn(confirmationService, 'confirm');
        comp.competencies.push(createCompetencyFormGroup('Title', 'Description', CompetencyTaxonomy.ANALYZE, true));
        expect(openSpy).not.toHaveBeenCalled();

        comp.onDelete(0);

        expect(openSpy).toHaveBeenCalled();
    });

    it('should cancel', () => {
        fixture.detectChanges();
        const router = fixture.debugElement.injector.get<Router>(Router);
        const navigateSpy = vi.spyOn(router, 'navigate');
        const cancelButton = fixture.debugElement.nativeElement.querySelector('#cancelButton > .jhi-btn');

        cancelButton.click();

        expect(navigateSpy).toHaveBeenCalled();
    });

    it('should deactivate correctly', () => {
        fixture.detectChanges();

        expect(comp.canDeactivate()).toBeTruthy();

        comp.isLoading.set(true);
        expect(comp.canDeactivate()).toBeFalsy();

        comp.submitted = true;
        expect(comp.canDeactivate()).toBeTruthy();
    });

    it('should not submit for unviewed recommendations', async () => {
        fixture.detectChanges();
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const openSpy = vi.spyOn(confirmationService, 'confirm');
        const saveSpy = vi.spyOn(comp, 'save');

        //create competency recomendations that are UNVIEWED
        comp.competencies.push(createCompetencyFormGroup());
        const saveButton = fixture.debugElement.nativeElement.querySelector('#saveButton > .jhi-btn');
        saveButton.click();

        fixture.changeDetectorRef.detectChanges();

        await fixture.whenStable();
        expect(openSpy).toHaveBeenCalledOnce();
        expect(saveSpy).not.toHaveBeenCalled();

        // saving only happens once the confirmation is accepted
        saveSpy.mockImplementation(() => undefined);
        openSpy.mock.calls[0][0].accept?.();
        expect(saveSpy).toHaveBeenCalledOnce();
    });

    it('should submit', async () => {
        fixture.detectChanges();
        const router = TestBed.inject(Router);
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const competencyService = TestBed.inject(CompetencyService);

        const navigateSpy = vi.spyOn(router, 'navigate');
        const openSpy = vi.spyOn(confirmationService, 'confirm');
        const createBulkSpy = vi.spyOn(competencyService, 'createBulkFromCourseDescription').mockReturnValue(of([]));

        //create competency recomendations that are VIEWED
        comp.competencies.push(createCompetencyFormGroup('Title', 'Description', CompetencyTaxonomy.ANALYZE, true));
        const saveButton = fixture.debugElement.nativeElement.querySelector('#saveButton > .jhi-btn');
        saveButton.click();

        fixture.changeDetectorRef.detectChanges();

        await fixture.whenStable();
        expect(openSpy).not.toHaveBeenCalled();
        expect(createBulkSpy).toHaveBeenCalledOnce();
        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it('should display alerts after generating', () => {
        const alertService = TestBed.inject(AlertService);
        const generateCompetenciesMock = vi.spyOn(TestBed.inject(CourseCompetencyApi), 'generateCompetenciesFromCourseDescription').mockReturnValue(of(undefined));

        const successMock = vi.spyOn(alertService, 'success');
        comp.getCompetencyRecommendations('Cool course description');
        const websocketMessage = {
            runState: IrisRunState.FINISHED,
            result: [{ title: 'Title', description: 'Description', taxonomy: CompetencyTaxonomy.ANALYZE }],
        };
        mockWebSocketSubject.next(websocketMessage);
        expect(successMock).toHaveBeenCalledOnce();
        expect(generateCompetenciesMock).toHaveBeenCalledOnce();

        const warnMock = vi.spyOn(alertService, 'warning');
        comp.getCompetencyRecommendations('Cool course description');
        const errorMessage = {
            runState: IrisRunState.FAILED,
            result: [{ title: 'Title', description: 'Description', taxonomy: CompetencyTaxonomy.ANALYZE }],
        };
        mockWebSocketSubject.next(errorMessage);
        expect(warnMock).toHaveBeenCalled();
    });

    it('should not deactivate when loading', () => {
        comp.isLoading.set(true);
        const canDeactivate = comp.canDeactivate();
        expect(canDeactivate).toBeFalsy();
    });

    describe('Route and generation lifetime', () => {
        let route: MockActivatedRoute;
        let a: Subject<GenerationUpdate>;
        let b: Subject<GenerationUpdate>;

        beforeEach(() => {
            route = TestBed.inject(ActivatedRoute) as MockActivatedRoute;
            a = new Subject<GenerationUpdate>();
            b = new Subject<GenerationUpdate>();
            const streams: Record<string, Subject<GenerationUpdate>> = { '/user/topic/iris/competencies/1': a, '/user/topic/iris/competencies/2': b };
            vi.spyOn(TestBed.inject(WebsocketService), 'subscribe').mockImplementation((destination) => streams[destination]);
            vi.spyOn(TestBed.inject(CourseManagementService), 'findForInstructor').mockImplementation((id) => of(new HttpResponse({ body: { id, description: `Course ${id}` } })));
            vi.spyOn(TestBed.inject(CourseCompetencyService), 'getAllForCourse').mockReturnValue(of([]));
            vi.spyOn(TestBed.inject(CourseCompetencyApi), 'generateCompetenciesFromCourseDescription').mockReturnValue(of(undefined));
        });

        it('cancels the old competency fetch before another course can receive its description', () => {
            const pending = new Subject<Competency[]>();
            vi.mocked(TestBed.inject(CourseCompetencyService).getAllForCourse).mockReturnValue(pending);
            fixture.detectChanges();
            comp.getCompetencyRecommendations('Course A description');
            route.setParameters({ courseId: 2 });
            pending.next([]);
            expect(TestBed.inject(CourseCompetencyApi).generateCompetenciesFromCourseDescription).not.toHaveBeenCalled();
            expect(comp.courseId).toBe(2);
            expect(comp.isLoading()).toBe(false);
        });

        it('cancels a pending generation response without creating a subscription for the new course', () => {
            const pending = new Subject<void>();
            vi.mocked(TestBed.inject(CourseCompetencyApi).generateCompetenciesFromCourseDescription).mockReturnValue(pending);
            fixture.detectChanges();
            comp.getCompetencyRecommendations('Course A description');
            route.setParameters({ courseId: 2 });
            pending.next();
            expect(TestBed.inject(WebsocketService).subscribe).not.toHaveBeenCalled();
            expect(comp.competencies.length).toBe(0);
        });

        it('drops old results and recommendations while the new course can finish normally', () => {
            fixture.detectChanges();
            comp.getCompetencyRecommendations('A');
            a.next({ runState: IrisRunState.RUNNING, result: [{ title: 'A recommendation' }] });
            expect(comp.competencies.getRawValue()[0].competency.title).toBe('A recommendation');
            route.setParameters({ courseId: 2 });
            expect(comp.competencies.length).toBe(0);
            comp.getCompetencyRecommendations('B');
            a.next({ runState: IrisRunState.FINISHED, result: [{ title: 'Late A' }] });
            expect(comp.competencies.length).toBe(0);
            expect(comp.isLoading()).toBe(true);
            b.next({ runState: IrisRunState.FINISHED, result: [{ title: 'B recommendation' }] });
            expect(comp.competencies.getRawValue().map((value) => value.competency.title)).toEqual(['B recommendation']);
            expect(comp.isLoading()).toBe(false);
        });

        it('ignores a stale description response after navigation', async () => {
            const oldDescription = new Subject<HttpResponse<Course>>();
            const newDescription = new Subject<HttpResponse<Course>>();
            vi.mocked(TestBed.inject(CourseManagementService).findForInstructor).mockImplementation((id) => (id === 1 ? oldDescription : newDescription));
            fixture.detectChanges();
            route.setParameters({ courseId: 2 });
            newDescription.next(new HttpResponse({ body: { description: 'B' } }));
            await Promise.resolve();
            oldDescription.next(new HttpResponse({ body: { description: 'A' } }));
            await Promise.resolve();
            expect(comp.courseDescriptionForm().courseDescriptionControl.value).toBe('B');
        });

        it('keeps the previous course description out of the form until the new course description loads', async () => {
            const descriptionA = 'A'.repeat(150);
            const descriptionB = 'B'.repeat(150);
            const oldDescription = new Subject<HttpResponse<Course>>();
            const newDescription = new Subject<HttpResponse<Course>>();
            vi.mocked(TestBed.inject(CourseManagementService).findForInstructor).mockImplementation((id) => (id === 1 ? oldDescription : newDescription));
            const generateButton = () => fixture.debugElement.query(By.css('#generateButton button')).nativeElement as HTMLButtonElement;
            fixture.detectChanges();
            expect(generateButton().disabled).toBe(true);

            route.setParameters({ courseId: 2 });
            // A late response for the previous course must not repopulate the form for the new course.
            oldDescription.next(new HttpResponse({ body: { description: descriptionA } }));
            await Promise.resolve();
            fixture.detectChanges();
            expect(comp.courseDescriptionForm().courseDescriptionControl.value).toBe('');
            expect(comp.isDescriptionLoading()).toBe(true);
            expect(generateButton().disabled).toBe(true);

            newDescription.next(new HttpResponse({ body: { description: descriptionB } }));
            await Promise.resolve();
            fixture.detectChanges();
            expect(comp.courseDescriptionForm().courseDescriptionControl.value).toBe(descriptionB);
            expect(comp.isDescriptionLoading()).toBe(false);
            expect(generateButton().disabled).toBe(false);
        });

        it('clears a loaded description as soon as the component is reused for another course', async () => {
            const newDescription = new Subject<HttpResponse<Course>>();
            vi.mocked(TestBed.inject(CourseManagementService).findForInstructor).mockImplementation((id) =>
                id === 1 ? of(new HttpResponse({ body: { description: 'A'.repeat(150) } })) : newDescription,
            );
            const generateButton = () => fixture.debugElement.query(By.css('#generateButton button')).nativeElement as HTMLButtonElement;
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(generateButton().disabled).toBe(false);

            route.setParameters({ courseId: 2 });
            fixture.detectChanges();
            expect(comp.courseDescriptionForm().courseDescriptionControl.value).toBe('');
            expect(comp.courseDescriptionForm().isSubmitPossible).toBe(false);
            expect(generateButton().disabled).toBe(true);
        });

        it('ignores duplicate submissions and same-course route emissions during generation', () => {
            fixture.detectChanges();
            comp.getCompetencyRecommendations('A');
            route.setParameters({ courseId: 1 });
            comp.getCompetencyRecommendations('Duplicate');
            expect(TestBed.inject(CourseCompetencyApi).generateCompetenciesFromCourseDescription).toHaveBeenCalledExactlyOnceWith(1, {
                courseDescription: 'A',
                currentCompetencies: [],
            });
            a.next({ runState: IrisRunState.FINISHED, result: [{ title: 'A' }] });
            expect(comp.competencies.getRawValue().map((value) => value.competency.title)).toEqual(['A']);
        });

        it('silences pending generation and route callbacks on destruction', () => {
            const pending = new Subject<void>();
            vi.mocked(TestBed.inject(CourseCompetencyApi).generateCompetenciesFromCourseDescription).mockReturnValue(pending);
            fixture.detectChanges();
            comp.getCompetencyRecommendations('A');
            fixture.destroy();
            pending.next();
            route.setParameters({ courseId: 2 });
            expect(TestBed.inject(WebsocketService).subscribe).not.toHaveBeenCalled();
            expect(comp.courseId).toBe(1);
        });
    });

    function createCompetencyFormGroup(title?: string, description?: string, taxonomy?: CompetencyTaxonomy, viewed = false): FormGroup<CompetencyFormControlsWithViewed> {
        return new FormGroup({
            competency: new FormGroup({
                title: new FormControl(title, { nonNullable: true }),
                description: new FormControl(description, { nonNullable: true }),
                taxonomy: new FormControl(taxonomy, { nonNullable: true }),
            }),
            viewed: new FormControl(viewed, { nonNullable: true }),
        });
    }
    it('reports a current generation request failure and permits retry without stale recommendations', async () => {
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForInstructor').mockReturnValue(of(new HttpResponse({ body: { description: 'Current course' } })));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getAllForCourse').mockReturnValue(of([]));
        vi.spyOn(TestBed.inject(CourseCompetencyApi), 'generateCompetenciesFromCourseDescription').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
        const error = vi.spyOn(TestBed.inject(AlertService), 'error');
        fixture.detectChanges();
        await fixture.whenStable();
        comp.getCompetencyRecommendations('Current course');
        expect(error).toHaveBeenCalledWith('error.http.403');
        expect(comp.isLoading()).toBe(false);
        expect(comp.competencies.length).toBe(0);
    });

    it('removes a recommendation only after the delete dialog is confirmed', () => {
        comp.competencies.push(createCompetencyFormGroup('First', 'Description', CompetencyTaxonomy.ANALYZE, true));
        comp.competencies.push(createCompetencyFormGroup('Second', 'Description', CompetencyTaxonomy.ANALYZE, true));
        const confirmSpy = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
        comp.onDelete(0);
        const request = confirmSpy.mock.calls[0][0];
        request.reject?.();
        expect(comp.competencies.length).toBe(2);
        request.accept();
        expect(comp.competencies.getRawValue().map((entry) => entry.competency.title)).toEqual(['Second']);
    });
});
