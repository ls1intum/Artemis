import { AfterViewInit, Component, DestroyRef, ElementRef, OnDestroy, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { MODULE_FEATURE_ATHENA, MODULE_FEATURE_ATLAS, MODULE_FEATURE_HYPERION, MODULE_FEATURE_IRIS, MODULE_FEATURE_LTI } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Subscription } from 'rxjs';
import { CoursePreparationComponent } from '../preparation/course-preparation.component';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseManagementService } from '../services/course-management.service';
import { CourseManagementDetailViewDto } from 'app/course/shared/entities/course-management-detail-view-dto.model';
import { getCurrentLocaleSignal, onError } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { faBolt } from '@fortawesome/free-solid-svg-icons/faBolt';
import { faChartBar } from '@fortawesome/free-solid-svg-icons/faChartBar';
import { faClipboard } from '@fortawesome/free-solid-svg-icons/faClipboard';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faFlag } from '@fortawesome/free-solid-svg-icons/faFlag';
import { faGraduationCap } from '@fortawesome/free-solid-svg-icons/faGraduationCap';
import { faListAlt } from '@fortawesome/free-solid-svg-icons/faListAlt';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faTable } from '@fortawesome/free-solid-svg-icons/faTable';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { AccountService } from 'app/core/auth/account.service';
import { DetailOverviewListComponent, DetailOverviewSection, DetailType } from 'app/shared-ui/detail-overview-list/detail-overview-list.component';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { Detail } from 'app/shared-ui/detail-overview-list/detail.model';
import { CourseDetailDoughnutChartComponent } from './course-detail-doughnut-chart.component';
import { CourseDetailLineChartComponent } from './course-detail-line-chart.component';
import { QuickActionsComponent } from 'app/course/manage/quick-actions/quick-actions.component';
import { ControlCenterComponent } from 'app/course/manage/control-center/control-center.component';
import { OnboardingExploreComponent } from 'app/course/manage/onboarding/pages/onboarding-explore.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { TranslateService } from '@ngx-translate/core';
import { DoughnutChartType } from 'app/shared-ui/chart/doughnut-chart-type';

@Component({
    selector: 'jhi-course-detail',
    templateUrl: './course-detail.component.html',
    styleUrls: ['./course-detail.component.css'],
    imports: [
        CourseDetailDoughnutChartComponent,
        CourseDetailLineChartComponent,
        DetailOverviewListComponent,
        CoursePreparationComponent,
        QuickActionsComponent,
        ControlCenterComponent,
        OnboardingExploreComponent,
        FaIconComponent,
        TranslateDirective,
    ],
})
export class CourseDetailComponent implements OnInit, OnDestroy, AfterViewInit {
    private eventManager = inject(EventManager);
    private courseManagementService = inject(CourseManagementService);
    private organizationService = inject(OrganizationManagementService);
    private route = inject(ActivatedRoute);
    private alertService = inject(AlertService);
    private profileService = inject(ProfileService);
    private accountService = inject(AccountService);
    private irisSettingsService = inject(IrisSettingsService);
    private router = inject(Router);
    private markdownService = inject(ArtemisMarkdownService);
    private destroyRef = inject(DestroyRef);

    private readonly translateService = inject(TranslateService);
    private readonly locale = getCurrentLocaleSignal(this.translateService);

    protected readonly DoughnutChartType = DoughnutChartType;
    protected readonly FeatureToggle = FeatureToggle;

    protected readonly faTimes = faTimes;
    protected readonly faEye = faEye;
    protected readonly faWrench = faWrench;
    protected readonly faTable = faTable;
    protected readonly faFlag = faFlag;
    protected readonly faListAlt = faListAlt;
    protected readonly faChartBar = faChartBar;
    protected readonly faClipboard = faClipboard;
    protected readonly faGraduationCap = faGraduationCap;
    protected readonly faQuestion = faQuestion;
    protected readonly faBolt = faBolt;
    protected readonly faFileImport = faFileImport;

    private readonly exploreSection = viewChild<ElementRef>('exploreSection');

    readonly courseDTO = signal<CourseManagementDetailViewDto | undefined>(undefined);
    protected readonly llmCostLabel = computed(() => {
        const stats = this.courseDTO();
        const locale = this.locale();
        if (!stats) {
            return undefined;
        }
        const cost = stats.currentTotalLlmCostInUsd;
        const hasUnpricedRequests = stats.unpricedLlmRequestCount > 0;
        if (cost === 0 && hasUnpricedRequests) {
            return this.translateService.instant('artemisApp.course.detail.llmCostNotPriced');
        }

        // Keep paid sub-cent requests distinguishable from free ones and keep a partial total a true lower bound.
        const amount = new Intl.NumberFormat(locale, {
            notation: cost >= 10000 ? 'compact' : 'standard',
            minimumFractionDigits: 2,
            maximumFractionDigits: cost > 0 && cost < 0.01 ? 8 : 2,
            roundingMode: hasUnpricedRequests ? 'floor' : 'halfExpand',
        }).format(cost);
        return (hasUnpricedRequests ? '≥ ' : '') + amount + ' USD';
    });
    readonly course = signal<Course | undefined>(undefined);
    private readonly fromWizardCourseId = signal<number | undefined>(undefined);
    readonly fromOnboarding = computed(() => !!this.course()?.id && this.course()?.id === this.fromWizardCourseId());
    private readonly preparationExpanded = signal<boolean | undefined>(undefined);
    protected readonly showOverview = computed(() => !!this.course() && (!this.course()!.isAtLeastInstructor || this.preparationExpanded() === false));

    readonly courseDetailSections = signal<DetailOverviewSection[]>([]);

    readonly messagingEnabled = signal(false);
    readonly communicationEnabled = signal(false);
    readonly irisEnabled = signal(false);
    readonly irisChatEnabled = signal(false);
    readonly ltiEnabled = signal(false);
    readonly isAthenaEnabled = signal(false);
    readonly isHyperionEnabled = signal(false);
    readonly isAtlasEnabled = signal(false);

    readonly isAdmin = signal(false);

    private eventSubscription?: Subscription;
    private courseRefresh?: Subscription;
    private dashboardRequests?: Subscription;
    private loadedDashboardCourseId?: number;

    /**
     * On init load the course information and subscribe to listen for changes in courses.
     */
    ngOnInit() {
        this.ltiEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_LTI));
        this.isAthenaEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATHENA));
        this.isHyperionEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_HYPERION));
        this.isAtlasEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS));
        this.irisEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS));

        this.route.queryParams.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
            if (params['fromOnboarding'] === 'true') {
                this.fromWizardCourseId.set(Number(this.route.snapshot.paramMap.get('courseId')));
                void this.router.navigate([], { queryParams: {}, replaceUrl: true });
            }
        });

        this.route.data.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(({ course }) => {
            this.isAdmin.set(this.accountService.isAdmin());
            if (!course) return;
            if (this.course()?.id !== course.id || this.course()?.isAtLeastInstructor !== course.isAtLeastInstructor) {
                this.courseRefresh?.unsubscribe();
                this.resetDashboard();
                this.preparationExpanded.set(undefined);
                this.registerChangeInCourses(course.id);
            }
            this.setCourse(course);
        });
    }

    protected onPreparationState(state: { courseId: number; expanded: boolean | undefined }): void {
        if (state.courseId !== this.course()?.id) return;
        this.preparationExpanded.set(state.expanded);
        this.loadDashboardIfVisible();
    }

    private setCourse(course: Course): void {
        this.course.set(course);
        this.messagingEnabled.set(!!course.courseInformationSharingConfiguration?.includes('MESSAGING'));
        this.communicationEnabled.set(!!course.courseInformationSharingConfiguration?.includes('COMMUNICATION'));
        this.loadDashboardIfVisible();
    }

    private loadDashboardIfVisible(): void {
        const course = this.course();
        if (!course?.id || !this.showOverview() || this.loadedDashboardCourseId === course.id) return;
        this.loadedDashboardCourseId = course.id;
        const requests = new Subscription();
        this.dashboardRequests = requests;
        this.getCourseDetailSections();
        requests.add(this.fetchCourseStatistics(course.id));
        requests.add(this.fetchOrganizations(course.id));
        if (this.irisEnabled() && course.isAtLeastInstructor) {
            requests.add(
                this.irisSettingsService.getCourseSettingsWithRateLimit(course.id).subscribe((irisSettings) => {
                    this.irisChatEnabled.set(irisSettings?.settings?.enabled ?? false);
                }),
            );
        }
    }

    private resetDashboard(): void {
        this.dashboardRequests?.unsubscribe();
        this.loadedDashboardCourseId = undefined;
        this.courseDTO.set(undefined);
        this.irisChatEnabled.set(false);
        this.courseDetailSections.set([]);
    }

    ngAfterViewInit() {
        if (this.fromOnboarding()) {
            setTimeout(() => {
                this.exploreSection()?.nativeElement?.scrollIntoView({ behavior: 'smooth', block: 'center' });
            }, 300);
        }
    }

    getGeneralDetailSection(): DetailOverviewSection {
        const currentCourse = this.course();
        const generalDetails: Detail[] = [
            { type: DetailType.Text, title: 'artemisApp.course.title', data: { text: currentCourse?.title } },
            { type: DetailType.Text, title: 'artemisApp.course.shortName', data: { text: currentCourse?.shortName } },
            { type: DetailType.Date, title: 'artemisApp.course.startDate', data: { date: currentCourse?.startDate } },
            { type: DetailType.Date, title: 'artemisApp.course.endDate', data: { date: currentCourse?.endDate } },
            { type: DetailType.Text, title: 'artemisApp.course.semester', data: { text: currentCourse?.semester } },
        ];

        if (currentCourse?.organizations?.length) {
            // insert detail after shortName
            generalDetails.splice(2, 0, {
                type: DetailType.Text,
                title: 'artemisApp.course.organizations',
                data: { text: currentCourse.organizations.map((orga) => orga.name).join(', ') },
            });
        }
        return {
            headline: 'artemisApp.course.detail.sections.general',
            details: generalDetails,
        };
    }

    getComplaintsDetails(): Detail[] {
        const currentCourse = this.course();
        if (currentCourse?.complaintsEnabled) {
            return [
                {
                    type: DetailType.Text,
                    title: 'artemisApp.course.maxComplaints.title',
                    data: { text: currentCourse.maxComplaints },
                },
                {
                    type: DetailType.Text,
                    title: 'artemisApp.course.maxTeamComplaints.title',
                    data: { text: currentCourse.maxTeamComplaints },
                },
                {
                    type: DetailType.Text,
                    title: 'artemisApp.course.maxComplaintTimeDays.title',
                    data: { text: currentCourse.maxComplaintTimeDays },
                },
                {
                    type: DetailType.Text,
                    title: 'artemisApp.course.maxComplaintTextLimit.title',
                    data: { text: currentCourse.maxComplaintTextLimit },
                },
                {
                    type: DetailType.Text,
                    title: 'artemisApp.course.maxComplaintResponseTextLimit.title',
                    data: { text: currentCourse.maxComplaintResponseTextLimit },
                },
            ];
        }
        return [];
    }

    getModeDetailSection(): DetailOverviewSection {
        const currentCourse = this.course();
        const complaintsDetails = this.getComplaintsDetails();

        const details: Detail[] = [
            {
                type: DetailType.Text,
                title: 'artemisApp.course.maxPoints.title',
                titleHelpText: 'artemisApp.course.maxPoints.info',
                data: { text: currentCourse?.maxPoints },
            },
            {
                type: DetailType.Text,
                title: 'artemisApp.course.accuracyOfScores.title',
                titleHelpText: 'artemisApp.course.accuracyOfScores.info',
                data: { text: currentCourse?.accuracyOfScores },
            },
            {
                type: DetailType.Text,
                title: 'artemisApp.course.defaultProgrammingLanguage',
                data: { text: currentCourse?.defaultProgrammingLanguage },
            },
            {
                type: DetailType.Boolean,
                title: 'artemisApp.course.testCourse.title',
                data: { boolean: currentCourse?.testCourse },
            },
            ...complaintsDetails,
        ];

        // inserting optional details in reversed order, so that no index calculation is needed
        if (currentCourse?.requestMoreFeedbackEnabled) {
            // insert detail after the complaintDetails
            details.splice(4 + complaintsDetails.length, 0, {
                type: DetailType.Text,
                title: 'artemisApp.course.maxRequestMoreFeedbackTimeDays.title',
                data: { text: currentCourse.maxRequestMoreFeedbackTimeDays },
            });
        }

        details.splice(4, 0, {
            type: DetailType.Text,
            title: 'artemisApp.forms.configurationForm.timeZoneInput.label',
            data: { text: currentCourse?.timeZone },
        });

        if (this.ltiEnabled()) {
            // insert lti detail after testCourse detail
            details.splice(4, 0, {
                type: DetailType.Boolean,
                title: 'artemisApp.course.onlineCourse.title',
                data: { boolean: currentCourse?.onlineCourse },
            });
        }

        return {
            headline: 'artemisApp.course.detail.sections.mode',
            details: details,
        };
    }

    getEnrollmentDetailSection(): DetailOverviewSection {
        const currentCourse = this.course();
        const enrollmentDetails: Detail[] = [
            { type: DetailType.Boolean, title: 'artemisApp.course.enrollmentEnabled.title', data: { boolean: currentCourse?.enrollmentEnabled } },
            { type: DetailType.Boolean, title: 'artemisApp.course.unenrollmentEnabled.title', data: { boolean: currentCourse?.unenrollmentEnabled } },
        ];

        if (currentCourse?.enrollmentEnabled) {
            // insert enrollment details after enrollmentEnabled detail
            enrollmentDetails.splice(
                1,
                0,
                { type: DetailType.Date, title: 'artemisApp.course.enrollmentStartDate', data: { date: currentCourse.enrollmentStartDate } },
                { type: DetailType.Date, title: 'artemisApp.course.enrollmentEndDate', data: { date: currentCourse.enrollmentEndDate } },
                {
                    type: DetailType.Markdown,
                    title: 'artemisApp.course.enrollmentConfirmationMessage',
                    data: { innerHtml: this.markdownService.safeHtmlForMarkdown(currentCourse.enrollmentConfirmationMessage) },
                },
            );
        }

        if (currentCourse?.unenrollmentEnabled) {
            // insert unenrollment detail after unenrollmentEnabled detail
            enrollmentDetails.push({ type: DetailType.Date, title: 'artemisApp.course.unenrollmentEndDate', data: { date: currentCourse.unenrollmentEndDate } });
        }
        return {
            headline: 'artemisApp.course.detail.sections.enrollment',
            details: enrollmentDetails,
        };
    }

    getMessagingDetailSection(): DetailOverviewSection {
        const currentCourse = this.course();
        return {
            headline: 'artemisApp.course.detail.sections.messaging',
            details: [
                { type: DetailType.Boolean, title: 'artemisApp.course.courseCommunicationSetting.communicationEnabled.label', data: { boolean: this.communicationEnabled() } },
                { type: DetailType.Boolean, title: 'artemisApp.course.courseCommunicationSetting.messagingEnabled.label', data: { boolean: this.messagingEnabled() } },
                {
                    type: DetailType.Markdown,
                    title: 'artemisApp.course.courseCommunicationSetting.messagingEnabled.codeOfConduct',
                    data: { innerHtml: this.markdownService.safeHtmlForMarkdown(currentCourse?.courseInformationSharingMessagingCodeOfConduct) },
                },
            ],
        };
    }

    getCourseDetailSections() {
        const generalSection = this.getGeneralDetailSection();
        const modeSection = this.getModeDetailSection();
        const enrollmentSection = this.getEnrollmentDetailSection();
        const messagingSection = this.getMessagingDetailSection();
        this.courseDetailSections.set([generalSection, modeSection, enrollmentSection, messagingSection]);
    }

    /**
     * Subscribe to changes in courses and reload the course after a change.
     */
    registerChangeInCourses(courseId: number) {
        if (this.eventSubscription) {
            this.eventManager.destroy(this.eventSubscription);
        }
        this.eventSubscription = this.eventManager.subscribe('courseListModification', () => {
            this.courseRefresh?.unsubscribe();
            this.courseRefresh = this.courseManagementService.findForManagement(courseId).subscribe(({ body }) => {
                if (body && this.course()?.id === courseId) {
                    this.resetDashboard();
                    this.setCourse(body);
                }
            });
        });
    }

    /**
     * On destroy unsubscribe all subscriptions.
     */
    ngOnDestroy() {
        this.dashboardRequests?.unsubscribe();
        this.courseRefresh?.unsubscribe();
        if (this.eventSubscription) {
            this.eventManager?.destroy(this.eventSubscription);
        }
    }

    /**
     * fetch the course specific statistics separately because it takes quite long for larger courses
     */
    private fetchCourseStatistics(courseId: number) {
        return this.courseManagementService.getCourseStatisticsForDetailView(courseId).subscribe({
            next: (courseResponse: HttpResponse<CourseManagementDetailViewDto>) => {
                this.courseDTO.set(courseResponse.body!);
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    private fetchOrganizations(courseId: number) {
        return this.organizationService.getOrganizationsByCourse(courseId).subscribe((organizations) => {
            const currentCourse = this.course();
            if (currentCourse) {
                this.course.set(hydrate(new Course(), currentCourse, { organizations }));
                this.getCourseDetailSections();
            }
        });
    }
}
