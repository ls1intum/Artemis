import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, DeferBlockBehavior, TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockProvider } from 'ng-mocks';
import { Subject, of } from 'rxjs';
import { MODULE_FEATURE_EXAM } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CREATE_EXERCISE_GROUP } from 'app/course/manage/exercises/create-exercise-group';
import { ExerciseAddModalComponent } from 'app/course/manage/exercises/create-modal/exercise-add-modal.component';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuickActionsComponent } from './quick-actions.component';

describe('QuickActionsComponent', () => {
    let fixture: ComponentFixture<QuickActionsComponent>;
    const isActive = vi.fn((_feature: string) => true);
    const findWithExercises = vi.fn();
    const instructor = { id: 1, isAtLeastTutor: true, isAtLeastEditor: true, isAtLeastInstructor: true, numberOfStudents: 462 } as Course;

    beforeEach(() => {
        isActive.mockReset().mockReturnValue(true);
        findWithExercises.mockReset().mockReturnValue(of(new HttpResponse({ body: { exercises: [{ id: 7 }] } })));
        TestBed.configureTestingModule({
            providers: [
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useValue: { isModuleFeatureActive: isActive } },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                MockProvider(CourseManagementService, { findWithExercises }),
            ],
            deferBlockBehavior: DeferBlockBehavior.Playthrough,
        }).overrideComponent(QuickActionsComponent, {
            remove: { imports: [ExerciseAddModalComponent] },
            add: { imports: [MockComponent(ExerciseAddModalComponent)] },
        });
    });

    async function render(course: Course) {
        fixture = TestBed.createComponent(QuickActionsComponent);
        fixture.componentRef.setInput('course', course);
        await fixture.whenStable();
    }

    const addExercise = (): HTMLButtonElement | null => fixture.nativeElement.querySelector('[data-testid="add-exercise"]');
    const createLinks = () => [...fixture.nativeElement.querySelectorAll('a[href$="/new"], a[href$="/create"]')].map((link: HTMLAnchorElement) => link.getAttribute('href'));
    const modal = (): ExerciseAddModalComponent | undefined => fixture.debugElement.query(By.directive(ExerciseAddModalComponent))?.componentInstance;

    async function openModal() {
        addExercise()!.click();
        await vi.waitFor(async () => {
            await fixture.whenStable();
            expect(modal()?.visible()).toBe(true);
        });
        return modal()!;
    }

    it('links to the pages that create the content of the course', async () => {
        await render(instructor);
        expect(createLinks()).toEqual([
            '/course-management/1/lectures/new',
            '/course-management/1/tutorial-groups/create',
            '/course-management/1/exams/new',
            '/course-management/1/competency-management/create',
            '/course-management/1/faqs/new',
        ]);
        const students = fixture.nativeElement.querySelector('#number-of-students') as HTMLAnchorElement;
        expect(students.textContent).toContain('462');
        expect(students.getAttribute('href')).toBe('/course-management/1/members/students');
    });

    it('offers only what the role and the active modules allow', async () => {
        isActive.mockImplementation((feature) => feature !== MODULE_FEATURE_EXAM);
        await render(instructor);
        expect(createLinks()).not.toContain('/course-management/1/exams/new');

        await render({ id: 1, isAtLeastTutor: true, isAtLeastEditor: true } as Course);
        expect(createLinks()).toEqual(['/course-management/1/lectures/new', '/course-management/1/faqs/new']);

        await render({ id: 1, isAtLeastTutor: true } as Course);
        expect(addExercise()).toBeNull();
        expect(createLinks()).toEqual(['/course-management/1/faqs/new']);
        expect(fixture.nativeElement.querySelector('#number-of-students')).toBeNull();
        expect(fixture.nativeElement.querySelector('#number-of-students-text')).toBeTruthy();
    });

    it('opens the dialog of the exercises page and offers the export once the exercises are loaded', async () => {
        const exercises = new Subject<HttpResponse<Course>>();
        findWithExercises.mockReturnValue(exercises);
        await render(instructor);
        expect(modal()).toBeUndefined();
        expect(findWithExercises).not.toHaveBeenCalled();

        const opened = await openModal();
        expect(opened.courseId()).toBe(1);
        expect(opened.canExport()).toBe(false);

        exercises.next(new HttpResponse({ body: { exercises: [{ id: 7 } as Exercise] } as Course }));
        await fixture.whenStable();
        expect(opened.canExport()).toBe(true);
        expect(opened.exercises()).toEqual([{ id: 7 }]);
    });

    it('offers a generated exercise for the export and no longer offers it when it was deleted', async () => {
        const answer = (...ids: number[]) => of(new HttpResponse({ body: { exercises: ids.map((id) => ({ id }) as Exercise) } as Course }));
        findWithExercises.mockReturnValue(answer(7));
        await render(instructor);
        const opened = await openModal();

        findWithExercises.mockReturnValue(answer(7, 8));
        opened.exerciseCreated.emit({ id: 8 } as ProgrammingExercise);
        await fixture.whenStable();
        expect(opened.exercises()).toEqual([{ id: 7 }, { id: 8 }]);

        findWithExercises.mockReturnValue(answer(7));
        opened.exerciseDeleted.emit(8);
        await fixture.whenStable();
        expect(opened.exercises()).toEqual([{ id: 7 }]);
    });

    it('offers exercises for the export that were added since the dialog was open', async () => {
        const answer = (...ids: number[]) => of(new HttpResponse({ body: { exercises: ids.map((id) => ({ id }) as Exercise) } as Course }));
        findWithExercises.mockReturnValue(answer());
        await render(instructor);
        const opened = await openModal();
        opened.visibleChange.emit(false);

        findWithExercises.mockReturnValue(answer(9));
        await openModal();
        expect(opened.exercises()).toEqual([{ id: 9 }]);

        fixture.componentRef.setInput('course', { ...instructor, organizations: [] });
        await fixture.whenStable();
        expect(opened.exercises()).toEqual([{ id: 9 }]);

        fixture.componentRef.setInput('course', { ...instructor, id: 2 });
        await fixture.whenStable();
        expect(opened.canExport()).toBe(false);
    });

    it('does not load exercises for a user who may not export them', async () => {
        await render({ id: 1, isAtLeastEditor: true } as Course);
        expect((await openModal()).canExport()).toBe(false);

        (TestBed.inject(FeatureToggleService) as unknown as MockFeatureToggleService).setFeatureToggleState(FeatureToggle.Exports, false);
        await render(instructor);
        expect((await openModal()).canExport()).toBe(false);
        expect(findWithExercises).not.toHaveBeenCalled();
    });

    it('creates an exercise group on the exercises page', async () => {
        await render(instructor);
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        (await openModal()).groupCreate.emit();
        expect(navigate).toHaveBeenCalledExactlyOnceWith(['/course-management', 1, 'exercises'], { info: CREATE_EXERCISE_GROUP });
    });
});
