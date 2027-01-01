import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterOutlet } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import dayjs from 'dayjs/esm';
import { map, merge } from 'rxjs';

import { CourseOverviewService } from 'app/course/overview/services/course-overview.service';
import { CourseTabRefreshService } from 'app/course/overview/services/course-tab-refresh.service';
import { CourseSidebarToggleButtonComponent } from 'app/course/shared/course-sidebar-toggle-button/course-sidebar-toggle-button.component';
import { SidebarComponent } from 'app/course/sidebar/sidebar.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { CollapseState, SidebarCardElement, SidebarData, SidebarItemShowAlways } from 'app/foundation/types/sidebar';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { isAssessed, presentationResultText } from 'app/presentation/overview/student-presentation.util';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';

// The list is flat, so the sidebar has no groups to collapse or to keep open.
const collapseStateRecord: Record<string, boolean> = {};
const COLLAPSE_STATE = collapseStateRecord as CollapseState;
const showAlwaysRecord: Record<string, boolean> = {};
const SHOW_ALWAYS = showAlwaysRecord as SidebarItemShowAlways;
const STORAGE_ID = 'presentation';

type PresentationFilter = 'all' | 'pending' | 'assessed';

/** Lists the presentations of the signed-in student in a course and shows the selected one next to the list. */
@Component({
    selector: 'jhi-course-presentations',
    templateUrl: './course-presentations.component.html',
    styleUrls: ['../../course/overview/course-overview/course-overview.css'],
    imports: [SidebarComponent, CourseSidebarToggleButtonComponent, RouterOutlet, FormsModule, TumAetUiSelectButtonComponent, TranslateDirective, ArtemisTranslatePipe],
    providers: [StudentPresentationsStore],
})
export class CoursePresentationsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly sessionStorageService = inject(SessionStorageService);
    private readonly translateService = inject(TranslateService);
    private readonly courseOverviewService = inject(CourseOverviewService);
    private readonly courseTabRefreshService = inject(CourseTabRefreshService);
    protected readonly store = inject(StudentPresentationsStore);

    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly COLLAPSE_STATE = COLLAPSE_STATE;
    protected readonly SHOW_ALWAYS = SHOW_ALWAYS;

    readonly courseId = toSignal(this.route.parent!.paramMap.pipe(map((params) => Number(params.get('courseId')))), { requireSync: true });
    protected readonly presentationSelected = signal(false);
    readonly isCollapsed = signal(this.courseOverviewService.getSidebarCollapseStateFromStorage(STORAGE_ID));
    protected readonly filter = signal<PresentationFilter>('all');
    protected readonly filterOptions = computed<{ label: string; value: PresentationFilter }[]>(() => {
        this.translationChanges();
        return [
            { label: this.translateService.instant('artemisApp.presentationAssessment.filter.all'), value: 'all' },
            { label: this.translateService.instant('artemisApp.presentationAssessment.filter.pending'), value: 'pending' },
            { label: this.translateService.instant('artemisApp.presentationAssessment.assessed'), value: 'assessed' },
        ];
    });

    readonly sidebarData = computed<SidebarData | undefined>(() => {
        this.translationChanges();
        const presentations = this.store.presentations();
        if (!presentations) {
            return undefined;
        }
        const filter = this.filter();
        const shownPresentations = presentations.filter((presentation) => filter === 'all' || isAssessed(presentation) === (filter === 'assessed'));
        return {
            groupByCategory: false,
            sidebarType: 'default',
            storageId: STORAGE_ID,
            ungroupedData: shownPresentations.map((presentation) => this.toSidebarCard(presentation)),
        };
    });

    /** What the content area says while no presentation is open. */
    readonly placeholderKey = computed(() => {
        if (this.store.loadFailed()) {
            return 'artemisApp.presentationAssessment.studentView.loadFailed';
        }
        return this.store.presentations()?.length
            ? 'artemisApp.presentationAssessment.studentView.selectPresentation'
            : 'artemisApp.presentationAssessment.studentView.noPresentations';
    });

    constructor() {
        toObservable(this.courseId)
            .pipe(takeUntilDestroyed())
            .subscribe((courseId) => this.store.load(courseId));
        toObservable(this.store.presentations)
            .pipe(takeUntilDestroyed())
            .subscribe((presentations) => this.preselectPresentation(presentations ?? []));
        this.courseTabRefreshService
            .reselections(this.route)
            .pipe(takeUntilDestroyed())
            .subscribe(() => this.store.refresh(this.courseId()));
    }

    /** Collapses or opens the list and remembers it for the next visit. */
    protected toggleSidebar(): void {
        this.isCollapsed.update((collapsed) => !collapsed);
        this.courseOverviewService.setSidebarCollapseState(STORAGE_ID, this.isCollapsed());
    }

    /** Opens the last selected presentation, otherwise the next one from today on, or the latest if all are over. */
    private preselectPresentation(presentations: StudentPresentationAssessment[]): void {
        if (this.route.firstChild || !presentations.length) {
            return;
        }
        const lastSelectedId = this.sessionStorageService.retrieve<number>(`sidebar.lastSelectedItem.${STORAGE_ID}.byCourse.${this.courseId()}`);
        const today = dayjs().startOf('day');
        const preselected =
            presentations.find((presentation) => presentation.instanceId === lastSelectedId) ??
            presentations.find((presentation) => !dayjs(presentation.presentationDate).isBefore(today)) ??
            presentations.at(-1)!;
        void this.router.navigate([preselected.instanceId], { relativeTo: this.route, replaceUrl: true });
    }

    private toSidebarCard(presentation: StudentPresentationAssessment): SidebarCardElement {
        return {
            id: presentation.instanceId!,
            title: presentation.presentationAssessment?.title ?? '',
            subtitleLeft: presentation.presentationDate ? dayjs(presentation.presentationDate).format('MMM DD, YYYY') : undefined,
            subtitleRight: presentationResultText(presentation, (key) => this.translateService.instant(key)),
            size: 'M',
        };
    }
}
