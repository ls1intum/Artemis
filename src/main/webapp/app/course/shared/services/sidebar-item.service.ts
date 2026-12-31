import { Service } from '@angular/core';
import { SidebarItem } from 'app/course/shared/course-sidebar/course-sidebar.component';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { faBullseye } from '@fortawesome/free-solid-svg-icons/faBullseye';
import { faCalendarDays } from '@fortawesome/free-solid-svg-icons/faCalendarDays';
import { faChalkboardTeacher } from '@fortawesome/free-solid-svg-icons/faChalkboardTeacher';
import { faChartColumn } from '@fortawesome/free-solid-svg-icons/faChartColumn';
import { faCode } from '@fortawesome/free-solid-svg-icons/faCode';
import { faCog } from '@fortawesome/free-solid-svg-icons/faCog';
import { faComments } from '@fortawesome/free-solid-svg-icons/faComments';
import { faDumbbell } from '@fortawesome/free-solid-svg-icons/faDumbbell';
import { faFileAlt } from '@fortawesome/free-solid-svg-icons/faFileAlt';
import { faHouse } from '@fortawesome/free-solid-svg-icons/faHouse';
import { faList } from '@fortawesome/free-solid-svg-icons/faList';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faNetworkWired } from '@fortawesome/free-solid-svg-icons/faNetworkWired';
import { faPersonChalkboard } from '@fortawesome/free-solid-svg-icons/faPersonChalkboard';
import { faPuzzlePiece } from '@fortawesome/free-solid-svg-icons/faPuzzlePiece';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faRobot } from '@fortawesome/free-solid-svg-icons/faRobot';
import { faTable } from '@fortawesome/free-solid-svg-icons/faTable';
import { faTableCells } from '@fortawesome/free-solid-svg-icons/faTableCells';
import { faUserCheck } from '@fortawesome/free-solid-svg-icons/faUserCheck';
import { faUsers } from '@fortawesome/free-solid-svg-icons/faUsers';
import { faVideo } from '@fortawesome/free-solid-svg-icons/faVideo';

import { ATHENA_LOGO_PATH } from 'app/shared-ui/athena-logo/athena-logo.component';

/**
 * Service for creating common sidebar items used in both course overview and course management components
 */
@Service()
export class CourseSidebarItemService {
    getManagementDefaultItems(courseId: number): SidebarItem[] {
        return [
            {
                routerLink: courseId ? `${courseId}` : '',
                icon: faTableCells,
                title: 'Overview',
                translation: 'artemisApp.course.overview',
                hidden: false,
                isPrefix: true,
            },
            this.getExamsItem(courseId),
            this.getExercisesItem(courseId),
            this.getStatisticsItem(courseId),
        ];
    }

    getHomeItem(): SidebarItem {
        return { routerLink: 'home', icon: faHouse, title: 'Home', translation: 'artemisApp.courseOverview.menu.home', testId: 'home-tab', hidden: false };
    }

    getExercisesItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/exercises` : 'exercises',
            icon: faCode,
            iconColor: 'var(--category-indigo)',
            title: 'Exercises',
            translation: 'artemisApp.courseOverview.menu.exercises',
            hidden: false,
        };
    }

    getStatisticsItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/course-statistics` : 'course-statistics',
            icon: faChartColumn,
            title: 'Statistics',
            translation: 'artemisApp.courseOverview.menu.statistics',
            hidden: false,
        };
    }

    getStudentDefaultItems(questionsAvailable = false): SidebarItem[] {
        const training = [];

        const exercisesItem: SidebarItem = {
            routerLink: 'exercises',
            icon: faCode,
            iconColor: 'var(--category-indigo)',
            title: 'Exercises',
            translation: 'artemisApp.courseOverview.menu.exercises',
            hidden: false,
        };

        if (questionsAvailable) {
            training.push(this.getTrainingItem());
        }

        const statisticsItem: SidebarItem = {
            routerLink: 'statistics',
            icon: faChartColumn,
            title: 'Statistics',
            translation: 'artemisApp.courseOverview.menu.statistics',
            hidden: false,
        };

        const calendarItem: SidebarItem = {
            routerLink: 'calendar',
            icon: faCalendarDays,
            title: 'Calendar',
            translation: 'artemisApp.courseOverview.menu.calendar',
            hidden: false,
        };

        return [exercisesItem, ...training, statisticsItem, calendarItem];
    }

    getTrainingItem(): SidebarItem {
        return {
            routerLink: 'training',
            icon: faDumbbell,
            title: 'Training',
            translation: 'overview.training',
            hidden: false,
        };
    }

    getExamsItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/exams` : 'exams',
            icon: faFileAlt,
            iconColor: 'var(--category-amber)',
            title: 'Exams',
            testId: 'exam-tab',
            translation: 'artemisApp.courseOverview.menu.exams',
            hidden: false,
        };
    }

    getLecturesItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/lectures` : 'lectures',
            icon: faChalkboardTeacher,
            iconColor: 'var(--category-sky)',
            title: 'Lectures',
            translation: 'artemisApp.courseOverview.menu.lectures',
            testId: 'lectures',
            hidden: false,
        };
    }

    getCommunicationsItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/communication` : 'communication',
            icon: faComments,
            title: 'Communication',
            translation: 'artemisApp.courseOverview.menu.communication',
            hidden: false,
        };
    }

    getTutorialGroupsItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/tutorial-groups` : 'tutorial-groups',
            icon: faUsers,
            iconColor: 'var(--category-violet)',
            title: 'Tutorials',
            translation: 'artemisApp.courseOverview.menu.tutorialGroups',
            hidden: false,
        };
    }

    getCompetenciesManagementItem(courseId: number): SidebarItem {
        return {
            routerLink: courseId ? `${courseId}/competency-management` : 'competency-management',
            icon: faBullseye,
            iconColor: 'var(--category-green)',
            title: 'Competency Management',
            translation: 'artemisApp.courseOverview.menu.competencies',
            hidden: false,
        };
    }
    getCompetenciesItem(): SidebarItem {
        return {
            routerLink: 'competencies',
            icon: faBullseye,
            iconColor: 'var(--category-green)',
            title: 'Competencies',
            translation: 'artemisApp.courseOverview.menu.competencies',
            hidden: false,
        };
    }
    getSmartQuizzesItem(): SidebarItem {
        return {
            routerLink: 'smart-quizzes',
            icon: faListCheck,
            title: 'Smart Quizzes',
            translation: 'artemisApp.courseOverview.menu.smartQuizzes',
            hidden: false,
        };
    }
    getLearningPathItem(): SidebarItem {
        return {
            routerLink: 'learning-path',
            icon: faNetworkWired,
            title: 'Learning Path',
            translation: 'artemisApp.courseOverview.menu.learningPath',
            featureToggle: FeatureToggle.LearningPaths,
            hidden: false,
        };
    }

    getLearningPathManagementItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/learning-path-management`,
            icon: faNetworkWired,
            title: 'Learning Path',
            translation: 'artemisApp.courseOverview.menu.learningPath',
            featureToggle: FeatureToggle.LearningPaths,
            hidden: false,
        };
    }

    getIrisItem(): SidebarItem {
        return {
            routerLink: 'iris',
            icon: faRobot,
            title: 'Iris',
            translation: 'artemisApp.courseOverview.menu.iris',
            hidden: false,
        };
    }

    getFaqManagementItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/faqs`,
            icon: faQuestion,
            iconColor: 'var(--category-pink)',
            title: 'FAQs',
            translation: 'artemisApp.courseOverview.menu.faq',
            hidden: false,
        };
    }

    getPresentationsItem(): SidebarItem {
        return {
            routerLink: 'presentations',
            icon: faPersonChalkboard,
            title: 'Presentations',
            translation: 'artemisApp.presentationAssessment.home.title',
            testId: 'presentations',
            featureToggle: FeatureToggle.PresentationAssessments,
            hidden: false,
        };
    }

    getFaqItem(): SidebarItem {
        return {
            routerLink: 'faq',
            icon: faQuestion,
            iconColor: 'var(--category-pink)',
            title: 'FAQs',
            translation: 'artemisApp.courseOverview.menu.faq',
            hidden: false,
        };
    }

    getIrisSettingsItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/iris-settings`,
            icon: faRobot,
            title: 'IRIS Settings',
            translation: 'artemisApp.iris.settings.button.course.title',
            testId: 'iris-settings',
            hidden: false,
        };
    }

    getQuizQuestionPoolItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/smart-quizzes`,
            icon: faListCheck,
            title: 'Smart Quizzes',
            translation: 'artemisApp.hyperion.quizQuestionPool.sidebarTitle',
            testId: 'smart-quizzes',
            hidden: false,
        };
    }

    getAthenaSettingsItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/athena-settings`,
            iconImage: ATHENA_LOGO_PATH,
            title: 'Athena Settings',
            translation: 'artemisApp.course.athenaConfig.settingsPage.sidebarTitle',
            testId: 'athena-settings',
            hidden: false,
        };
    }

    getAssessmentDashboardItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/assessment-dashboard`,
            icon: faUserCheck,
            title: 'Assessment Dashboard',
            translation: 'entity.action.assessmentDashboard',
            hidden: false,
        };
    }

    getPresentationAssessmentsItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/presentations`,
            icon: faPersonChalkboard,
            iconColor: 'var(--primary)',
            title: 'Presentations',
            translation: 'artemisApp.presentationAssessment.home.title',
            testId: 'presentations',
            hidden: false,
        };
    }

    getScoresItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/scores`,
            icon: faTable,
            title: 'Scores',
            translation: 'entity.action.scores',
            hidden: false,
        };
    }

    getBuildQueueItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/build-overview`,
            icon: faList,
            title: 'Build Overview',
            translation: 'artemisApp.buildQueue.title',
            hidden: false,
        };
    }

    getLtiConfigurationItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/lti-configuration`,
            icon: faPuzzlePiece,
            title: 'LTI Configuration',
            translation: 'global.menu.admin.lti',
            testId: 'lti-settings',
            hidden: false,
        };
    }

    getGocastBindingItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/gocast-binding`,
            icon: faVideo,
            title: 'TUM.Live',
            translation: 'artemisApp.gocast.title',
            testId: 'gocast-binding',
            hidden: false,
        };
    }
    getNotificationSettingsItem(courseId?: number): SidebarItem {
        return {
            routerLink: courseId === undefined ? 'settings' : `/courses/${courseId}/settings`,
            icon: faCog,
            title: 'Notification Settings',
            translation: 'artemisApp.courseOverview.menu.settings',
            hidden: false,
            bottom: true,
        };
    }
    getCourseSettingsItem(courseId: number): SidebarItem {
        return {
            routerLink: `${courseId}/settings`,
            icon: faCog,
            title: 'Settings',
            translation: 'artemisApp.courseOverview.menu.settings',
            hidden: false,
            bottom: true,
            testId: 'course-settings',
        };
    }
}
