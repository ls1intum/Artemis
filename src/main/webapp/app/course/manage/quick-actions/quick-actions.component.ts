import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChalkboardUser } from '@fortawesome/free-solid-svg-icons/faChalkboardUser';
import { faPersonChalkboard } from '@fortawesome/free-solid-svg-icons/faPersonChalkboard';
import { faUserGraduate } from '@fortawesome/free-solid-svg-icons/faUserGraduate';
import { faUserPen } from '@fortawesome/free-solid-svg-icons/faUserPen';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_EXAM, MODULE_FEATURE_LECTURE, MODULE_FEATURE_TUTORIALGROUP, ModuleFeature } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CREATE_EXERCISE_GROUP } from 'app/course/manage/exercises/create-exercise-group';
import { ExerciseAddModalComponent } from 'app/course/manage/exercises/create-modal/exercise-add-modal.component';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseSidebarItemService } from 'app/course/shared/services/sidebar-item.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** The actions to add content to a course and the number of its members. */
@Component({
    selector: 'jhi-quick-actions',
    templateUrl: './quick-actions.component.html',
    styleUrl: './quick-actions.component.css',
    imports: [NgTemplateOutlet, TranslateDirective, RouterLink, ExerciseAddModalComponent, FaIconComponent, TumAetUiButtonDirective],
})
export class QuickActionsComponent {
    private readonly router = inject(Router);
    private readonly profileService = inject(ProfileService);
    private readonly sidebarItemService = inject(CourseSidebarItemService);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly featureToggleService = inject(FeatureToggleService);

    readonly course = input.required<Course>();

    private readonly exportsEnabled = toSignal(this.featureToggleService.getFeatureToggleActive(FeatureToggle.Exports), { initialValue: true });

    protected readonly addExerciseVisible = signal(false);
    /** The exercises that can be exported, undefined until they are loaded. They belong to one course. */
    protected readonly exercises = linkedSignal<number | undefined, Exercise[] | undefined>({
        source: () => this.course().id,
        computation: (courseId, previous) => (previous?.source === courseId ? previous?.value : undefined),
    });
    private exercisesRequest?: Subscription;

    /** The actions have the icons and colors that the areas have in the sidebar. */
    protected readonly exercisesItem = this.sidebarItemService.getExercisesItem();

    protected readonly createLinks = computed(() => {
        const course = this.course();
        const items = this.sidebarItemService;
        const isActive = (feature: ModuleFeature) => this.profileService.isModuleFeatureActive(feature);
        return [
            { visible: course.isAtLeastEditor && isActive(MODULE_FEATURE_LECTURE), item: items.getLecturesItem(), label: 'entity.action.addLecture', path: ['lectures', 'new'] },
            {
                visible: course.isAtLeastInstructor && isActive(MODULE_FEATURE_TUTORIALGROUP),
                item: items.getTutorialGroupsItem(),
                label: 'entity.action.addTutorial',
                path: ['tutorial-groups', 'create'],
            },
            { visible: course.isAtLeastInstructor && isActive(MODULE_FEATURE_EXAM), item: items.getExamsItem(), label: 'entity.action.addExam', path: ['exams', 'new'] },
            {
                visible: course.isAtLeastInstructor && isActive(MODULE_FEATURE_ATLAS),
                item: items.getCompetenciesItem(),
                label: 'entity.action.addCompetency',
                path: ['competency-management', 'create'],
            },
            { visible: course.isAtLeastTutor, item: items.getFaqItem(), label: 'entity.action.addFaq', path: ['faqs', 'new'] },
        ]
            .filter(({ visible }) => visible)
            .map(({ item, label, path }) => ({ label, icon: item.icon!, iconColor: item.iconColor, routerLink: ['/course-management', course.id, ...path] }));
    });

    protected readonly memberGroups = computed(() => {
        const course = this.course();
        return [
            { name: 'students', icon: faUserGraduate, count: course.numberOfStudents ?? 0 },
            { name: 'tutors', icon: faPersonChalkboard, count: course.numberOfTeachingAssistants ?? 0 },
            { name: 'editors', icon: faUserPen, count: course.numberOfEditors ?? 0 },
            { name: 'instructors', icon: faChalkboardUser, count: course.numberOfInstructors ?? 0 },
        ];
    });

    protected openAddExercise(): void {
        this.addExerciseVisible.set(true);
        this.loadExercisesToExport();
    }

    /** The dialog offers the export once the exercises are there. The server allows it for instructors only. An import or the dialog itself can change them. */
    protected loadExercisesToExport(): void {
        const { id, isAtLeastInstructor } = this.course();
        if (id === undefined || !isAtLeastInstructor || !this.exportsEnabled()) {
            return;
        }
        this.exercisesRequest?.unsubscribe();
        this.exercisesRequest = this.courseManagementService.findWithExercises(id).subscribe(({ body }) => {
            if (this.course().id === id) {
                this.exercises.set(body?.exercises ?? []);
            }
        });
    }

    /** A group is made of exercises, so it is created on the page that lists them. */
    protected createExerciseGroup(): void {
        void this.router.navigate(['/course-management', this.course().id, 'exercises'], { info: CREATE_EXERCISE_GROUP });
    }
}
