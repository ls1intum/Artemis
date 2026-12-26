import { vi } from 'vitest';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseCompetenciesDetailsComponent } from 'app/atlas/overview/course-competencies/course-competencies-details.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { LectureUnitService } from 'app/lecture/manage/lecture-units/services/lecture-unit.service';
import { AttachmentVideoUnitComponent } from 'app/lecture/overview/course-lectures/attachment-video-unit/attachment-video-unit.component';
import { ExerciseUnitComponent } from 'app/lecture/overview/course-lectures/exercise-unit/exercise-unit.component';
import { TextUnitComponent } from 'app/lecture/overview/course-lectures/text-unit/text-unit.component';
import { OnlineUnitComponent } from 'app/lecture/overview/course-lectures/online-unit/online-unit.component';
import { CompetencyRingsComponent } from 'app/atlas/shared/competency-rings/competency-rings.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Competency, CompetencyExerciseLink, CompetencyLectureUnitLink, CompetencyProgress, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { MockHasAnyAuthorityDirective } from 'test/helpers/mocks/directive/mock-has-any-authority.directive';
import { By } from '@angular/platform-browser';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import dayjs from 'dayjs/esm';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { LectureUnitCompletionEvent } from 'app/lecture/overview/course-lectures/details/course-lecture-details.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FireworksComponent } from 'app/atlas/overview/fireworks/fireworks.component';
import { ScienceService } from 'app/foundation/science/science.service';

describe('CourseCompetenciesDetails', () => {
    let fixture: ComponentFixture<CourseCompetenciesDetailsComponent>;
    let component: CourseCompetenciesDetailsComponent;

    let courseCompetencyService: CourseCompetencyService;

    let getProgressSpy: ReturnType<typeof vi.spyOn>;

    const parentParams = { courseId: 1 };
    const parentRoute = { parent: { params: of(parentParams) } } as any as ActivatedRoute;
    // example route looks like: /courses/1/competencies/10
    const route = { params: of({ competencyId: 10 }), snapshot: { paramMap: convertToParamMap({ competencyId: '10' }) }, parent: parentRoute } as any as ActivatedRoute;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                CourseCompetenciesDetailsComponent,
                MockPipe(ArtemisTranslatePipe),
                MockDirective(MockHasAnyAuthorityDirective),
                MockComponent(AttachmentVideoUnitComponent),
                MockComponent(ExerciseUnitComponent),
                MockComponent(TextUnitComponent),
                MockComponent(OnlineUnitComponent),
                MockComponent(CompetencyRingsComponent),
                MockComponent(HelpIconComponent),
                MockComponent(FireworksComponent),
                MockPipe(ArtemisTimeAgoPipe),
                MockDirective(MarkdownDirective),
            ],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(LectureUnitService),
                MockProvider(AlertService),
                MockProvider(FeatureToggleService),
                MockProvider(CourseStorageService),
                {
                    provide: ActivatedRoute,
                    useValue: route,
                },
                { provide: Router, useValue: MockRouter },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(ScienceService),
            ],
        })
            .overrideComponent(CourseCompetenciesDetailsComponent, {
                remove: { imports: [ArtemisTimeAgoPipe] },
                add: { imports: [MockPipe(ArtemisTimeAgoPipe)] },
            })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(CourseCompetenciesDetailsComponent);
                component = fixture.componentInstance;
                courseCompetencyService = TestBed.inject(CourseCompetencyService);
                const featureToggleService = TestBed.inject(FeatureToggleService);
                vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(of(true));
                getProgressSpy = vi.spyOn(courseCompetencyService, 'getProgress');
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(component).not.toBeNull();
    });

    it('should load competency to display progress and all lecture units', () => {
        const competency = {
            id: 1,
            lectureUnitLinks: [new CompetencyLectureUnitLink(this, new TextUnit(), 1)],
            exerciseLinks: [new CompetencyExerciseLink(this, { id: 5 } as TextExercise, 1)],
        } as Competency;
        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));

        fixture.detectChanges();

        const textUnit = fixture.debugElement.query(By.directive(TextUnitComponent));
        const exerciseUnit = fixture.debugElement.query(By.directive(ExerciseUnitComponent));

        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(component.competency()!.lectureUnitLinks).toHaveLength(2);
        expect(textUnit).not.toBeNull();
        expect(exerciseUnit).not.toBeNull();
    });

    it('should load competency to display progress and the exercise unit', () => {
        const competency = {
            id: 1,
            exerciseLinks: [new CompetencyExerciseLink(this, { id: 5 } as ModelingExercise, 1)],
        } as Competency;

        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));

        fixture.detectChanges();

        const exerciseUnit = fixture.debugElement.query(By.directive(ExerciseUnitComponent));

        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(component.competency()!.lectureUnitLinks).toHaveLength(1);
        expect(exerciseUnit).not.toBeNull();
    });

    it('should show lecture units first and then exercises, both in a fixed order', () => {
        const unit = (id: number, releaseDate?: dayjs.Dayjs) => Object.assign(new TextUnit(), { id, releaseDate });
        const exercise = (id: number, title: string, dueDate?: dayjs.Dayjs) => ({ id, title, dueDate }) as TextExercise;
        const now = dayjs();
        const tomorrow = now.add(1, 'day');
        const competency = {
            id: 1,
            lectureUnitLinks: [
                new CompetencyLectureUnitLink(this, unit(3), 1),
                new CompetencyLectureUnitLink(this, unit(2, tomorrow), 1),
                new CompetencyLectureUnitLink(this, unit(1, tomorrow), 1),
                new CompetencyLectureUnitLink(this, unit(4, now.subtract(1, 'day')), 1),
            ],
            exerciseLinks: [
                new CompetencyExerciseLink(this, exercise(10, 'Without due date B'), 1),
                new CompetencyExerciseLink(this, exercise(11, 'Due later', now.add(5, 'days')), 1),
                new CompetencyExerciseLink(this, exercise(12, 'Without due date A'), 1),
                new CompetencyExerciseLink(this, exercise(13, 'Due soon', tomorrow), 1),
                new CompetencyExerciseLink(this, exercise(14, 'Missed long ago', now.subtract(10, 'days')), 1),
                new CompetencyExerciseLink(this, exercise(15, 'Missed yesterday', now.subtract(1, 'day')), 1),
            ],
        } as Competency;
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));

        fixture.detectChanges();

        const shownIds = component.competency()!.lectureUnitLinks!.map((link) => link.lectureUnit?.id);
        // lecture units by release date (without one last), then by id;
        // exercises: upcoming soonest first, then missed most recent first, then without a due date by title
        expect(shownIds).toEqual([4, 1, 2, 3, 13, 11, 15, 14, 12, 10]);
    });

    it('should pass the real link weights to the units as relevance', () => {
        const competency = {
            id: 1,
            lectureUnitLinks: [new CompetencyLectureUnitLink(this, new TextUnit(), 0.25)],
            exerciseLinks: [new CompetencyExerciseLink(this, { id: 5 } as ModelingExercise, 1)],
        } as Competency;
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));

        fixture.detectChanges();

        const exerciseUnit = fixture.debugElement.query(By.directive(ExerciseUnitComponent)).componentInstance as ExerciseUnitComponent;
        const textUnit = fixture.debugElement.query(By.directive(TextUnitComponent)).componentInstance as TextUnitComponent;
        expect(exerciseUnit.relevanceWeight()).toBe(1);
        expect(textUnit.relevanceWeight()).toBe(0.25);
    });

    it('should show fireworks when competency was mastered', () => {
        const competency = {
            id: 1,
            userProgress: [
                {
                    progress: 100,
                    confidence: 100,
                } as CompetencyProgress,
            ],
        } as Competency;
        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));

        fixture.detectChanges();
        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(component.isMastered).toBeTruthy();

        vi.useFakeTimers();
        try {
            component.showFireworksIfMastered();

            vi.advanceTimersByTime(1000);
            expect(component.showFireworks()).toBeTruthy();

            vi.advanceTimersByTime(5000);
            expect(component.showFireworks()).toBeFalsy();
        } finally {
            vi.useRealTimers();
        }
    });

    it('should detect whether learning material is linked', () => {
        component.competency.set({ lectureUnitLinks: [] } as unknown as Competency);
        expect(component.hasLearningMaterial).toBeFalsy();

        component.competency.set({ lectureUnitLinks: [new CompetencyLectureUnitLink(new Competency(), new TextUnit(), 1)] } as Competency);
        expect(component.hasLearningMaterial).toBeTruthy();
    });

    it('should show a mastered competency as mastered even without learning material, like the overview', () => {
        const competency = { id: 1, lectureUnitLinks: [], userProgress: [{ progress: 100, confidence: 1 } as CompetencyProgress] } as unknown as Competency;
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));
        fixture.detectChanges();

        expect(component.hasLearningMaterial).toBe(false);
        expect(component.showsMastery).toBe(true);
        expect(fixture.debugElement.query(By.css('[data-testid="competency-mastered-badge"]'))).not.toBeNull();
        expect(fixture.debugElement.query(By.directive(CompetencyRingsComponent)).componentInstance.noData()).toBe(false);
    });

    it('should show no mastery for a competency without learning material that is not mastered', () => {
        const competency = { id: 1, lectureUnitLinks: [], userProgress: [{ progress: 0, confidence: 1 } as CompetencyProgress] } as unknown as Competency;
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));
        fixture.detectChanges();

        expect(component.showsMastery).toBe(false);
        expect(fixture.debugElement.query(By.css('[data-testid="competency-mastered-badge"]'))).toBeNull();
        expect(fixture.debugElement.query(By.directive(CompetencyRingsComponent)).componentInstance.noData()).toBe(true);
    });

    it('should give the edit button an accessible name for instructors', () => {
        const competency = { id: 1, course: { id: 1, isAtLeastInstructor: true } } as unknown as Competency;
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: competency })));
        fixture.detectChanges();

        // `*titleBarActions` hands the button to the course title bar, so it is rendered from the template the service received
        const actionsView = TestBed.inject(CourseTitleBarService).actionsTemplate()!.createEmbeddedView({});
        actionsView.detectChanges();
        const editButton = actionsView.rootNodes.flatMap((node: Element) => [node, ...node.querySelectorAll('a')]).find((element) => element.tagName === 'A');
        expect(editButton?.getAttribute('aria-label')).toBe('entity.action.edit');
        actionsView.destroy();
    });

    it('should show the prerequisite tag only for prerequisites', () => {
        vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(new HttpResponse({ body: { id: 1, type: CourseCompetencyType.PREREQUISITE } as Competency })));
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[data-testid="prerequisite-badge"]'))).not.toBeNull();

        component.competency.set({ id: 1, type: CourseCompetencyType.COMPETENCY } as Competency);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[data-testid="prerequisite-badge"]'))).toBeNull();
    });

    it('should detect if due date is passed', () => {
        component.competency.set({ softDueDate: dayjs().add(1, 'days') } as Competency);
        fixture.changeDetectorRef.detectChanges();
        expect(component.softDueDatePassed).toBeFalsy();

        component.competency.set({ softDueDate: dayjs().subtract(1, 'days') } as Competency);
        fixture.changeDetectorRef.detectChanges();
        expect(component.softDueDatePassed).toBeTruthy();
    });

    it.each([
        { competency: { softDueDate: dayjs().add(1, 'days') } as Competency, expectedBadge: 'success' },
        { competency: { softDueDate: dayjs().subtract(1, 'days') } as Competency, expectedBadge: 'danger' },
    ])('should resolve the date badge severity to $expectedBadge', ({ competency, expectedBadge }) => {
        component.competency.set(competency);
        fixture.changeDetectorRef.detectChanges();
        const badge = fixture.debugElement.query(By.css('#date-badge')).componentInstance as TumAetUiTagComponent;
        expect(badge.severity()).toBe(expectedBadge);
    });

    it('should update progress after lecture unit completion', () => {
        component.competencyId = 42;
        component.courseId.set(21);

        const completeLectureUnitSpy = vi.spyOn(TestBed.inject(LectureUnitService), 'completeLectureUnit').mockImplementation((_lecture, event, onSuccess) => {
            event.lectureUnit.completed = event.completed;
            onSuccess?.();
        });
        const lectureUnitCompletionEvent = { lectureUnit: { id: 1, lecture: { id: 2 }, visibleToStudents: true, completed: false }, completed: true } as LectureUnitCompletionEvent;
        component.completeLectureUnit(lectureUnitCompletionEvent);

        expect(completeLectureUnitSpy).toHaveBeenCalledOnce();
        expect(getProgressSpy).toHaveBeenCalledWith(42, 21, true);
    });

    it('should publish a fresh lecture-unit reference on completion so the card reacts', () => {
        component.competencyId = 42;
        component.courseId.set(21);

        vi.spyOn(TestBed.inject(LectureUnitService), 'completeLectureUnit').mockImplementation((_lecture, event, onSuccess) => {
            event.lectureUnit.completed = event.completed;
            onSuccess?.();
        });

        const lectureUnit = Object.assign(new TextUnit(), { id: 1, completed: false });
        const originalLink = new CompetencyLectureUnitLink(undefined, lectureUnit, 1);
        component.competency.set({ id: 42, lectureUnitLinks: [originalLink] } as Competency);

        const event = { lectureUnit: { id: 1, lecture: { id: 2 }, visibleToStudents: true, completed: false }, completed: true } as LectureUnitCompletionEvent;
        component.completeLectureUnit(event);

        const updatedUnit = component.competency()!.lectureUnitLinks![0].lectureUnit;
        expect(updatedUnit!.completed).toBe(true);
        // A fresh object reference (not the original) is what makes the unit card's signal input update in a zoneless app.
        expect(updatedUnit).not.toBe(lectureUnit);
    });
});
