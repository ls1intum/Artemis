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
import { SidePanelComponent } from 'app/shared-ui/side-panel/side-panel.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Competency, CompetencyExerciseLink, CompetencyLectureUnitLink, CompetencyProgress } from 'app/atlas/shared/entities/competency.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { provideHttpClient } from '@angular/common/http';
import { MockHasAnyAuthorityDirective } from 'test/helpers/mocks/directive/mock-has-any-authority.directive';
import { By } from '@angular/platform-browser';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import dayjs from 'dayjs/esm';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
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

    const parentParams = { courseId: 1 };
    const parentRoute = { parent: { params: of(parentParams) } } as any as ActivatedRoute;
    // example route looks like: /courses/1/competencies/10
    const route = { params: of({ competencyId: 10 }), snapshot: { paramMap: convertToParamMap({ competencyId: '10' }) }, parent: parentRoute } as any as ActivatedRoute;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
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
                MockComponent(SidePanelComponent),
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
            .compileComponents();

        fixture = TestBed.createComponent(CourseCompetenciesDetailsComponent);
        component = fixture.componentInstance;
        courseCompetencyService = TestBed.inject(CourseCompetencyService);
        const featureToggleService = TestBed.inject(FeatureToggleService);
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(of(true));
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
        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(competency));

        fixture.detectChanges();

        const textUnit = fixture.debugElement.query(By.directive(TextUnitComponent));
        const exerciseUnit = fixture.debugElement.query(By.directive(ExerciseUnitComponent));

        expect(findByIdSpy).toHaveBeenCalledExactlyOnceWith(10, 1);
        expect(component.competency()!.lectureUnitLinks).toHaveLength(2);
        expect(textUnit).not.toBeNull();
        expect(exerciseUnit).not.toBeNull();
    });

    it('should load competency to display progress and the exercise unit', () => {
        const competency = {
            id: 1,
            exerciseLinks: [new CompetencyExerciseLink(this, { id: 5 } as ModelingExercise, 1)],
        } as Competency;

        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(competency));

        fixture.detectChanges();

        const exerciseUnit = fixture.debugElement.query(By.directive(ExerciseUnitComponent));

        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(component.competency()!.lectureUnitLinks).toHaveLength(1);
        expect(exerciseUnit).not.toBeNull();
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
        const findByIdSpy = vi.spyOn(courseCompetencyService, 'findById').mockReturnValue(of(competency));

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

    it('refreshes the open ring after playback without changing the completion checkmark', () => {
        component.courseId.set(12);
        component.competencyId = 31;
        component.refreshVideoProgress();
        const refresh = TestBed.inject(HttpTestingController).expectOne('/api/atlas/courses/12/course-competencies/31/student-progress');
        expect(refresh.request.method).toBe('PUT');
        refresh.flush({ progress: 50, confidence: 1 });
        expect(component.progress).toBe(50);
        expect(component.mastery).toBe(50);
    });

    it('should update progress after lecture unit completion', () => {
        component.competencyId = 42;
        component.courseId.set(21);

        const completeLectureUnitSpy = vi.spyOn(TestBed.inject(LectureUnitService), 'completeLectureUnit').mockImplementation((_lecture, event, onSuccess) => {
            event.lectureUnit.completed = event.completed;
            onSuccess?.({ progress: 75, confidence: 1 });
        });
        const lectureUnitCompletionEvent = { lectureUnit: { id: 1, lecture: { id: 2 }, visibleToStudents: true, completed: false }, completed: true } as LectureUnitCompletionEvent;
        component.completeLectureUnit(lectureUnitCompletionEvent);

        expect(completeLectureUnitSpy).toHaveBeenCalledOnce();
        expect(completeLectureUnitSpy).toHaveBeenCalledWith(lectureUnitCompletionEvent.lectureUnit.lecture, lectureUnitCompletionEvent, expect.any(Function), 42);
        expect(component.competencyProgress()?.progress).toBe(75);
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
