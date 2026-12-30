import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faBell } from '@fortawesome/free-solid-svg-icons/faBell';
import { faBookOpen } from '@fortawesome/free-solid-svg-icons/faBookOpen';
import { faBroom } from '@fortawesome/free-solid-svg-icons/faBroom';
import { faBug } from '@fortawesome/free-solid-svg-icons/faBug';
import { faChartLine } from '@fortawesome/free-solid-svg-icons/faChartLine';
import { faClipboardList } from '@fortawesome/free-solid-svg-icons/faClipboardList';
import { faCubes } from '@fortawesome/free-solid-svg-icons/faCubes';
import { faDoorOpen } from '@fortawesome/free-solid-svg-icons/faDoorOpen';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFlag } from '@fortawesome/free-solid-svg-icons/faFlag';
import { faFlask } from '@fortawesome/free-solid-svg-icons/faFlask';
import { faGears } from '@fortawesome/free-solid-svg-icons/faGears';
import { faHeart } from '@fortawesome/free-solid-svg-icons/faHeart';
import { faKey } from '@fortawesome/free-solid-svg-icons/faKey';
import { faList } from '@fortawesome/free-solid-svg-icons/faList';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { faMagnifyingGlassChart } from '@fortawesome/free-solid-svg-icons/faMagnifyingGlassChart';
import { faPalette } from '@fortawesome/free-solid-svg-icons/faPalette';
import { faPlug } from '@fortawesome/free-solid-svg-icons/faPlug';
import { faPuzzlePiece } from '@fortawesome/free-solid-svg-icons/faPuzzlePiece';
import { faRobot } from '@fortawesome/free-solid-svg-icons/faRobot';
import { faStamp } from '@fortawesome/free-solid-svg-icons/faStamp';
import { faTachometerAlt } from '@fortawesome/free-solid-svg-icons/faTachometerAlt';
import { faTasks } from '@fortawesome/free-solid-svg-icons/faTasks';
import { faToggleOn } from '@fortawesome/free-solid-svg-icons/faToggleOn';
import { faUniversity } from '@fortawesome/free-solid-svg-icons/faUniversity';
import { faUser } from '@fortawesome/free-solid-svg-icons/faUser';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { LayoutService } from 'app/foundation/breakpoints/layout.service';
import { toSignal } from '@angular/core/rxjs-interop';
import { CustomBreakpointNames } from 'app/foundation/breakpoints/breakpoints.service';

export interface AdminSidebarItem {
    routerLink: string;
    icon: IconDefinition;
    title: string;
    translation: string;
    testId?: string;
}

export interface AdminSidebarGroup {
    translation: string;
    items: AdminSidebarItem[];
}

@Component({
    selector: 'jhi-admin-sidebar',
    templateUrl: './admin-sidebar.component.html',
    styleUrls: ['./admin-sidebar.component.css'],
    imports: [FaIconComponent, TranslateDirective, ArtemisTranslatePipe, TumAetUiTooltipDirective, RouterLink, RouterLinkActive],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'flex h-full flex-col bg-[var(--module-bg)]' },
})
export class AdminSidebarComponent {
    layoutService = inject(LayoutService);

    protected readonly faChevronRight = faChevronRight;

    isNavbarCollapsed = input<boolean>(false);
    localCIActive = input<boolean>(false);
    ltiEnabled = input<boolean>(false);
    standardizedCompetenciesEnabled = input<boolean>(false);
    scienceEnabled = input<boolean>(false);
    atlasEnabled = input<boolean>(false);
    examEnabled = input<boolean>(false);
    passkeyEnabled = input<boolean>(false);
    isSuperAdmin = input<boolean>(false);
    irisEnabled = input<boolean>(false);
    hyperionGenerationEnabled = input<boolean>(false);
    aiWorkerEnabled = input<boolean>(false);
    weaviateEnabled = input<boolean>(false);

    toggleCollapseState = output<void>();

    activeBreakpoints = toSignal(this.layoutService.subscribeToLayoutChanges(), { initialValue: [] as string[] });
    canExpand = computed(() => {
        this.activeBreakpoints();
        return this.layoutService.isBreakpointActive(CustomBreakpointNames.sidebarExpandable);
    });

    sidebarGroups = computed<AdminSidebarGroup[]>(() => {
        const groups: AdminSidebarGroup[] = [];

        // Group 1: User & Organization Management
        const accountGroupItems: AdminSidebarItem[] = [
            {
                routerLink: '/admin/data-exports',
                icon: faDownload,
                title: 'Data Exports',
                translation: 'global.menu.admin.sidebar.dataExports',
                testId: 'admin-data-exports',
            },
            {
                routerLink: '/admin/organization-management',
                icon: faUniversity,
                title: 'Organizations',
                translation: 'global.menu.admin.sidebar.organizations',
                testId: 'admin-organization-management',
            },
            {
                routerLink: '/admin/user-management',
                icon: faUser,
                title: 'Users',
                translation: 'global.menu.admin.sidebar.users',
                testId: 'admin-user-management',
            },
        ];
        // Show the passkey management table whenever passkeys are enabled, independent of whether passkeys are required for
        // admin features. A super admin can then review and approve admin passkeys before that requirement is turned on.
        if (this.passkeyEnabled() && this.isSuperAdmin()) {
            accountGroupItems.push({
                routerLink: '/admin/passkey-management',
                icon: faKey,
                title: 'Passkey Management',
                translation: 'global.menu.admin.sidebar.passkeyManagement',
                testId: 'admin-passkey-management',
            });
        }

        groups.push({
            translation: 'global.menu.admin.groups.usersAndOrganizations',
            items: accountGroupItems,
        });

        // Group 2: Content & Learning
        const contentItems: AdminSidebarItem[] = [];
        if (this.ltiEnabled()) {
            contentItems.push({
                routerLink: '/admin/lti-configuration',
                icon: faPuzzlePiece,
                title: 'LTI',
                translation: 'global.menu.admin.sidebar.lti',
                testId: 'admin-lti-configuration',
            });
        }
        if (this.standardizedCompetenciesEnabled() && this.atlasEnabled()) {
            contentItems.push({
                routerLink: '/admin/standardized-competencies',
                icon: faFlag,
                title: 'Competencies',
                translation: 'global.menu.admin.sidebar.competencies',
                testId: 'admin-standardized-competencies',
            });
        }
        contentItems.push({
            routerLink: '/admin/course-requests',
            icon: faClipboardList,
            title: 'Course Requests',
            translation: 'global.menu.admin.sidebar.courseRequests',
            testId: 'admin-course-requests',
        });
        if (this.examEnabled()) {
            contentItems.push({
                routerLink: '/admin/exam-rooms',
                icon: faDoorOpen,
                title: 'Exam Rooms',
                translation: 'global.menu.admin.sidebar.examRooms',
                testId: 'admin-exam-rooms',
            });
        }
        contentItems.push({
            routerLink: '/admin/upcoming-exams-and-exercises',
            icon: faBookOpen,
            title: 'Upcoming',
            translation: 'global.menu.admin.sidebar.upcoming',
            testId: 'admin-upcoming-exams-and-exercises',
        });
        if (this.atlasEnabled() && this.scienceEnabled()) {
            contentItems.push({
                routerLink: '/admin/science',
                icon: faFlask,
                title: 'Science',
                translation: 'global.menu.admin.sidebar.science',
                testId: 'admin-science',
            });
        }

        // Sort alphabetically by title
        contentItems.sort((a, b) => a.title.localeCompare(b.title));

        groups.push({
            translation: 'global.menu.admin.groups.contentAndLearning',
            items: contentItems,
        });

        // Group 3: Monitoring & Diagnostics
        const monitoringItems: AdminSidebarItem[] = [
            {
                routerLink: '/admin/audits',
                icon: faBell,
                title: 'Audits',
                translation: 'global.menu.admin.sidebar.audits',
                testId: 'admin-audits',
            },
            {
                routerLink: '/admin/configuration',
                icon: faList,
                title: 'Configuration',
                translation: 'global.menu.admin.sidebar.configuration',
                testId: 'admin-configuration',
            },
            {
                routerLink: '/admin/health',
                icon: faHeart,
                title: 'Health',
                translation: 'global.menu.admin.sidebar.health',
                testId: 'admin-health',
            },
            {
                routerLink: '/admin/logs',
                icon: faTasks,
                title: 'Logs',
                translation: 'global.menu.admin.sidebar.logs',
                testId: 'admin-logs',
            },
            {
                routerLink: '/admin/metrics',
                icon: faTachometerAlt,
                title: 'Metrics',
                translation: 'global.menu.admin.sidebar.metrics',
                testId: 'admin-metrics',
            },
            {
                routerLink: '/admin/dependencies',
                icon: faCubes,
                title: 'Dependencies',
                translation: 'global.menu.admin.sidebar.dependencies',
                testId: 'admin-dependencies',
            },
            {
                routerLink: '/admin/user-statistics',
                icon: faEye,
                title: 'Statistics',
                translation: 'global.menu.admin.sidebar.statistics',
                testId: 'admin-statistics',
            },
            {
                routerLink: '/admin/feature-usage',
                icon: faChartLine,
                title: 'Feature Usage',
                translation: 'global.menu.admin.sidebar.featureUsage',
                testId: 'admin-feature-usage',
            },
            {
                routerLink: '/admin/error-analysis',
                icon: faBug,
                title: 'Error Analysis',
                translation: 'global.menu.admin.sidebar.errorAnalysis',
                testId: 'admin-error-analysis',
            },
            {
                routerLink: '/admin/websocket',
                icon: faPlug,
                title: 'Websocket',
                translation: 'global.menu.admin.sidebar.websocket',
                testId: 'admin-websocket',
            },
        ];

        if (this.hyperionGenerationEnabled() || this.aiWorkerEnabled()) {
            monitoringItems.push({
                routerLink: '/admin/ai-generation',
                icon: faRobot,
                title: 'AI Generation',
                translation: 'artemisApp.hyperion.workers.title',
                testId: 'admin-ai-generation',
            });
        }

        // Only surface the ingestion dashboard when the global search (Weaviate) integration is enabled for this instance.
        if (this.weaviateEnabled()) {
            monitoringItems.push({
                routerLink: '/admin/course-ingestion-dashboard',
                icon: faMagnifyingGlassChart,
                title: 'Ingestion Dashboard',
                translation: 'global.menu.admin.sidebar.courseIngestionDashboard',
                testId: 'admin-course-ingestion-dashboard',
            });
        }

        if (this.irisEnabled()) {
            monitoringItems.push({
                routerLink: '/admin/iris-dashboard',
                icon: faRobot,
                title: 'Iris Dashboard',
                translation: 'global.menu.admin.sidebar.irisDashboard',
                testId: 'admin-iris-dashboard',
            });
        }

        groups.push({
            translation: 'global.menu.admin.groups.monitoringAndDiagnostics',
            items: monitoringItems,
        });

        // Group 4: Build System (conditional)
        if (this.localCIActive()) {
            groups.push({
                translation: 'global.menu.admin.groups.buildSystem',
                items: [
                    {
                        routerLink: '/admin/build-agents',
                        icon: faGears,
                        title: 'Build Agents',
                        translation: 'global.menu.admin.sidebar.buildAgents',
                        testId: 'admin-build-agents',
                    },
                    {
                        routerLink: '/admin/build-overview',
                        icon: faList,
                        title: 'Build Overview',
                        translation: 'global.menu.admin.sidebar.buildQueue',
                        testId: 'admin-build-overview',
                    },
                ],
            });
        }

        // Group 5: System Configuration
        const systemConfigItems: AdminSidebarItem[] = [
            {
                routerLink: '/admin/cleanup-service',
                icon: faBroom,
                title: 'Cleanup',
                translation: 'global.menu.admin.sidebar.cleanup',
                testId: 'admin-cleanup-service',
            },
            {
                routerLink: '/admin/features',
                icon: faToggleOn,
                title: 'Features',
                translation: 'global.menu.admin.sidebar.features',
                testId: 'admin-features',
            },
            {
                routerLink: '/admin/exercise-statement-stylesheet',
                icon: faPalette,
                title: 'Exercise statement stylesheet',
                translation: 'global.menu.admin.sidebar.exerciseStyles',
                testId: 'admin-exercise-statement-stylesheet',
            },
            {
                routerLink: '/admin/imprint',
                icon: faStamp,
                title: 'Imprint',
                translation: 'global.menu.admin.sidebar.imprint',
                testId: 'admin-imprint',
            },
            {
                routerLink: '/admin/privacy-statement',
                icon: faLock,
                title: 'Privacy',
                translation: 'global.menu.admin.sidebar.privacy',
                testId: 'admin-privacy-statement',
            },
            {
                routerLink: '/admin/system-notification-management',
                icon: faBell,
                title: 'Notifications',
                translation: 'global.menu.admin.sidebar.notifications',
                testId: 'admin-system-notifications',
            },
        ];

        // Sort alphabetically by title
        systemConfigItems.sort((a, b) => a.title.localeCompare(b.title));

        groups.push({
            translation: 'global.menu.admin.groups.systemConfiguration',
            items: systemConfigItems,
        });

        return groups;
    });
}
