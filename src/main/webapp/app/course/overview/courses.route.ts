import { CanMatchFn, Route, Routes, UrlMatchResult, UrlSegment } from '@angular/router';

import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { IS_AT_LEAST_STUDENT } from 'app/foundation/constants/authority.constants';

import { PendingChangesGuard } from 'app/foundation/guard/pending-changes.guard';

import { CourseOverviewGuard } from 'app/course/overview/course-overview/course-overview-guard';
import { LectureGuard } from 'app/lecture/shared/lecture-guard.service';
import { CourseOverviewRoutePath } from 'app/course/overview/course-overview-route-path';
import { featureToggleGuard } from 'app/foundation/feature-toggle/feature-toggle.guard';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';

/**
 * The bare exercise link and the quiz it opens share a route so Angular keeps the details and
 * discussion panel mounted during the redirect. Other exercise types have their own editor routes.
 */
export function matchExerciseDetails(segments: UrlSegment[]): UrlMatchResult | null {
    if (segments.length === 1) {
        return { consumed: segments, posParams: { exerciseId: segments[0] } };
    }
    if (segments.length >= 2 && segments[0].path === 'quiz-exercises') {
        return { consumed: segments.slice(0, 2), posParams: { exerciseId: segments[1] } };
    }
    return null;
}

/**
 * The child route paths of /courses/:courseId that carry the {@link CourseOverviewGuard} in their
 * canActivate below — keep in sync with the route definitions. Note that the guard's decideAccess
 * contains rules for additional paths (e.g. communication) that are intentionally NOT guarded here.
 * Child routes outside this set (e.g. statistics, settings, calendar) have no access rule and must
 * never be subjected to the guard's access check.
 */
export const COURSE_OVERVIEW_GUARDED_ROUTE_PATHS: ReadonlySet<string> = new Set([
    CourseOverviewRoutePath.IRIS,
    CourseOverviewRoutePath.EXAMS,
    CourseOverviewRoutePath.COMPETENCIES,
    CourseOverviewRoutePath.TUTORIAL_GROUPS,
    CourseOverviewRoutePath.FAQ,
    CourseOverviewRoutePath.LEARNING_PATH,
    CourseOverviewRoutePath.LECTURES,
    CourseOverviewRoutePath.TRAINING,
    CourseOverviewRoutePath.TRAINING_QUIZ,
    CourseOverviewRoutePath.PRESENTATIONS,
]);

/**
 * Matches the URLs of the text unit full screen page, `lectures/:lectureId/text-units/:unitId`. It receives all
 * segments from the `lectures` one on, so these are exactly four.
 */
export const isTextUnitFullscreenUrl: CanMatchFn = (_route: Route, segments: UrlSegment[]) => segments.length === 4 && segments[2].path === 'text-units';

export const courseRoutes: Routes = [
    {
        path: '',
        loadComponent: () => import('app/course/overview/courses/courses.component').then((m) => m.CoursesComponent),
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            pageTitle: 'overview.title',
            usesModuleBackground: true,
        },
        canActivate: [UserRouteAccessService],
    },
    {
        path: CourseOverviewRoutePath.ENROLL,
        loadComponent: () => import('app/course/overview/course-registration/course-registration.component').then((m) => m.CourseRegistrationComponent),
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            pageTitle: 'artemisApp.studentDashboard.enroll.title',
            usesModuleBackground: true,
        },
        canActivate: [UserRouteAccessService],
    },
    {
        path: CourseOverviewRoutePath.ARCHIVE,
        loadComponent: () => import('app/course/overview/course-archive/course-archive.component').then((m) => m.CourseArchiveComponent),
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            pageTitle: 'overview.archive',
            usesModuleBackground: true,
        },
        canActivate: [UserRouteAccessService],
    },
    // /courses/:courseId/register is special,
    // because we won't have access to the course object before the user is registered,
    // so we need to load it outside the normal course routing
    {
        path: ':courseId/register',
        loadComponent: () =>
            import('app/course/overview/course-registration/course-registration-detail/course-registration-detail.component').then((m) => m.CourseRegistrationDetailComponent),
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            pageTitle: 'artemisApp.studentDashboard.enroll.title',
            usesModuleBackground: true,
        },
        canActivate: [UserRouteAccessService],
    },
    {
        path: ':courseId',
        loadComponent: () => import('./course-overview/course-overview.component').then((m) => m.CourseOverviewComponent),
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            pageTitle: 'overview.course',
        },
        canActivate: [UserRouteAccessService],
        children: [
            {
                path: CourseOverviewRoutePath.HOME,
                loadComponent: () => import('app/course/overview/course-home/course-home.component').then((m) => m.CourseHomeComponent),
                data: { authorities: IS_AT_LEAST_STUDENT, pageTitle: 'artemisApp.courseHome.title', hasSidebar: false },
                canActivate: [UserRouteAccessService],
            },
            {
                path: 'exercises/:exerciseId/teams/:teamId',
                loadComponent: () => import('app/exercise/team/team.component').then((m) => m.TeamComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'artemisApp.team.detail.title',
                },
                canActivate: [UserRouteAccessService],
            },
            {
                path: CourseOverviewRoutePath.EXERCISES,
                loadComponent: () => import('app/course/overview/course-exercises/course-exercises.component').then((m) => m.CourseExercisesComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.exercises',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService],
                children: [
                    {
                        // Exercise-group detail page. Declared before :exerciseId so 'group' is not parsed as an id.
                        path: 'group/:groupId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () =>
                            import('app/course/overview/course-exercises/group-detail/course-exercise-group-detail.component').then((m) => m.CourseExerciseGroupDetailComponent),
                    },
                    {
                        path: 'text-exercises/:exerciseId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/course/overview/exercise-details/course-exercise-details.component').then((m) => m.CourseExerciseDetailsComponent),
                        loadChildren: () => import('app/text/overview/text-editor.route').then((m) => m.textEditorRoute),
                    },
                    {
                        path: 'programming-exercises/:exerciseId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/course/overview/exercise-details/course-exercise-details.component').then((m) => m.CourseExerciseDetailsComponent),
                        loadChildren: () => import('app/programming/overview/programming-exercise-participation.route').then((m) => m.programmingExerciseParticipationRoute),
                    },
                    {
                        path: 'modeling-exercises/:exerciseId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/course/overview/exercise-details/course-exercise-details.component').then((m) => m.CourseExerciseDetailsComponent),
                        loadChildren: () => import('app/modeling/overview/modeling-exercise-split-panel.route').then((m) => m.modelingExerciseSplitPanelRoute),
                    },
                    {
                        path: 'file-upload-exercises/:exerciseId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/course/overview/exercise-details/course-exercise-details.component').then((m) => m.CourseExerciseDetailsComponent),
                        loadChildren: () => import('app/fileupload/overview/file-upload-participation.route').then((m) => m.fileUploadParticipationRoute),
                    },
                    {
                        matcher: matchExerciseDetails,
                        data: {
                            // Keep the panel across the quiz redirect, but never carry the previous exercise into a new one.
                            dontReuseOnParamChange: true,
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exercises',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/course/overview/exercise-details/course-exercise-details.component').then((m) => m.CourseExerciseDetailsComponent),
                        loadChildren: () => import('app/quiz/overview/quiz-participation.route').then((m) => m.routes),
                    },
                ],
            },
            {
                path: 'exercises/:exerciseId/repository',
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                },
                loadChildren: () => import('app/programming/overview/programming-repository.route').then((m) => m.programmingRepositoryRoutes),
            },

            {
                // A text unit shown on its own page. It shares the `lectures` path, and therefore its guards, but not
                // the lecture list around the regular lecture routes. `isolatedView` makes the course shell drop its
                // sidebar and title bar.
                //
                // `canMatch` is what keeps every other lecture URL on the route below: a route without a component
                // whose children do not match is still taken when no URL segments are left over, which is the case
                // for the bare `lectures` URL that the sidebar links to.
                path: CourseOverviewRoutePath.LECTURES,
                canMatch: [isTextUnitFullscreenUrl],
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.lectures',
                    isolatedView: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard, LectureGuard],
                children: [
                    {
                        path: ':lectureId/text-units/:unitId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.lectures',
                            isolatedView: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () =>
                            import('app/lecture/overview/course-lectures/text-unit-fullscreen/text-unit-fullscreen.component').then((m) => m.TextUnitFullscreenComponent),
                    },
                ],
            },
            {
                path: CourseOverviewRoutePath.LECTURES,
                loadComponent: () => import('app/lecture/shared/course-lectures/course-lectures.component').then((m) => m.CourseLecturesComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.lectures',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard, LectureGuard],
                children: [
                    {
                        path: ':lectureId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.lectures',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/lecture/overview/course-lectures/details/course-lecture-details.component').then((m) => m.CourseLectureDetailsComponent),
                    },
                ],
            },
            {
                path: CourseOverviewRoutePath.STATISTICS,
                loadChildren: () => import('app/course/overview/course-statistics/course-statistics.route').then((m) => m.routes),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.statistics',
                },
            },

            {
                path: CourseOverviewRoutePath.COMPETENCIES,
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.competencies',
                },
                canActivate: [CourseOverviewGuard],
                children: [
                    {
                        path: '',
                        pathMatch: 'full',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.competencies',
                        },
                        loadComponent: () => import('app/atlas/overview/course-competencies/course-competencies.component').then((m) => m.CourseCompetenciesComponent),
                        canActivate: [UserRouteAccessService],
                    },
                    {
                        path: ':competencyId',
                        loadComponent: () =>
                            import('app/atlas/overview/course-competencies/course-competencies-details.component').then((m) => m.CourseCompetenciesDetailsComponent),
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.competencies',
                        },
                        canActivate: [UserRouteAccessService],
                    },
                ],
            },
            {
                path: CourseOverviewRoutePath.IRIS,
                pathMatch: 'full',
                loadComponent: () => import('app/iris/overview/course-iris/course-iris.component').then((m) => m.CourseIrisComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.iris',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard],
            },
            {
                path: CourseOverviewRoutePath.LEARNING_PATH,
                loadComponent: () => import('app/atlas/overview/learning-path-student-page/learning-path-student-page.component').then((c) => c.LearningPathStudentPageComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.learningPath',
                },
                canActivate: [CourseOverviewGuard],
            },
            {
                path: CourseOverviewRoutePath.SMART_QUIZZES,
                loadComponent: () => import('app/atlas/overview/practice-quiz/practice-quiz.component').then((m) => m.PracticeQuizComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.smartQuizzes',
                    hasSidebar: false,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard, featureToggleGuard(FeatureToggle.SmartQuizzes)],
            },
            {
                path: CourseOverviewRoutePath.COMMUNICATION,
                pathMatch: 'full',
                loadComponent: () => import('app/communication/shared/course-conversations/course-conversations.component').then((m) => m.CourseConversationsComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.communication',
                    hasSidebar: true,
                },
            },
            {
                path: CourseOverviewRoutePath.SETTINGS,
                pathMatch: 'full',
                loadComponent: () => import('app/course/overview/course-settings/course-settings.component').then((m) => m.CourseSettingsComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.settings',
                    hasSidebar: false,
                },
            },
            {
                path: CourseOverviewRoutePath.TUTORIAL_GROUPS,
                loadComponent: () => import('app/tutorialgroup/overview/course-tutorial-groups/course-tutorial-groups.component').then((m) => m.CourseTutorialGroupsComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.tutorialGroups',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard],
                children: [
                    {
                        path: 'tutorial-lectures/:lectureId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.lectures',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/lecture/overview/course-lectures/details/course-lecture-details.component').then((m) => m.CourseLectureDetailsComponent),
                    },
                    {
                        path: ':tutorialGroupId',
                        loadComponent: () =>
                            import('app/tutorialgroup/overview/course-tutorial-group-detail-container/course-tutorial-group-detail-container.component').then(
                                (m) => m.CourseTutorialGroupDetailContainerComponent,
                            ),
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.tutorialGroups',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                    },
                ],
            },
            {
                path: CourseOverviewRoutePath.EXAMS,
                loadComponent: () => import('app/exam/shared/course-exams/course-exams.component').then((m) => m.CourseExamsComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.exams',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard],
                children: [
                    {
                        path: ':examId',
                        loadComponent: () => import('app/exam/overview/exam-participation/exam-participation.component').then((m) => m.ExamParticipationComponent),
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.exams',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        canDeactivate: [PendingChangesGuard],
                        loadChildren: () => import('app/exam/overview/exam-participation.route').then((m) => m.examParticipationRoute),
                    },
                ],
            },
            {
                path: 'plagiarism-cases/:plagiarismCaseId',
                loadComponent: () =>
                    import('app/plagiarism/overview/detail-view/plagiarism-case-student-detail-view.component').then((m) => m.PlagiarismCaseStudentDetailViewComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.plagiarismCases',
                },
                canActivate: [UserRouteAccessService],
            },
            {
                path: CourseOverviewRoutePath.FAQ,
                loadComponent: () => import('app/communication/course-faq/course-faq.component').then((m) => m.CourseFaqComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.faq',
                    hasSidebar: false,
                },
                canActivate: [CourseOverviewGuard],
            },
            {
                path: CourseOverviewRoutePath.PRESENTATIONS,
                loadComponent: () => import('app/presentation/overview/course-presentations.component').then((m) => m.CoursePresentationsComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.presentations',
                    hasSidebar: true,
                },
                canActivate: [UserRouteAccessService, CourseOverviewGuard],
                children: [
                    {
                        path: ':instanceId',
                        data: {
                            authorities: IS_AT_LEAST_STUDENT,
                            pageTitle: 'overview.presentations',
                            hasSidebar: true,
                        },
                        canActivate: [UserRouteAccessService],
                        loadComponent: () => import('app/presentation/overview/course-presentation-details.component').then((m) => m.CoursePresentationDetailsComponent),
                    },
                ],
            },
            {
                path: CourseOverviewRoutePath.TRAINING,
                loadComponent: () => import('app/quiz/overview/course-training/course-training.component').then((m) => m.CourseTrainingComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.training',
                    hasSidebar: false,
                },
                canActivate: [CourseOverviewGuard],
            },
            {
                path: CourseOverviewRoutePath.TRAINING_QUIZ,
                loadComponent: () => import('app/quiz/overview/course-training/course-training-quiz/course-training-quiz.component').then((m) => m.CourseTrainingQuizComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.training',
                },
                canActivate: [CourseOverviewGuard],
            },
            {
                path: '',
                redirectTo: CourseOverviewRoutePath.HOME,
                pathMatch: 'full',
            },
            {
                path: CourseOverviewRoutePath.CALENDAR,
                loadComponent: () => import('app/calendar/calendar-container/calendar-container.component').then((m) => m.CalendarContainerComponent),
                data: {
                    authorities: IS_AT_LEAST_STUDENT,
                    pageTitle: 'overview.calendar',
                    hasSidebar: false,
                },
            },
        ],
    },
];
