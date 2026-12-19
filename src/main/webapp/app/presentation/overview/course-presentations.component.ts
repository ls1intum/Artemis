import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterOutlet } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { map, merge } from 'rxjs';

import { SidebarComponent } from 'app/course/sidebar/sidebar.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CollapseState, SidebarCardElement, SidebarData, SidebarItemShowAlways } from 'app/foundation/types/sidebar';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { presentationResultText } from 'app/presentation/overview/student-presentation.util';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';

// The list is flat, so the sidebar has no groups to collapse or to keep open.
const collapseStateRecord: Record<string, boolean> = {};
const COLLAPSE_STATE = collapseStateRecord as CollapseState;
const showAlwaysRecord: Record<string, boolean> = {};
const SHOW_ALWAYS = showAlwaysRecord as SidebarItemShowAlways;

/** Lists the presentations of the signed-in student in a course and shows the selected one next to the list. */
@Component({
    selector: 'jhi-course-presentations',
    templateUrl: './course-presentations.component.html',
    styleUrls: ['../../course/overview/course-overview/course-overview.css'],
    imports: [SidebarComponent, RouterOutlet, TranslateDirective],
    providers: [StudentPresentationsStore],
})
export class CoursePresentationsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);
    protected readonly store = inject(StudentPresentationsStore);

    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly COLLAPSE_STATE = COLLAPSE_STATE;
    protected readonly SHOW_ALWAYS = SHOW_ALWAYS;

    readonly courseId = toSignal(this.route.parent!.paramMap.pipe(map((params) => Number(params.get('courseId')))), { requireSync: true });
    protected readonly presentationSelected = signal(false);

    readonly sidebarData = computed<SidebarData | undefined>(() => {
        this.translationChanges();
        const presentations = this.store.presentations();
        if (!presentations) {
            return undefined;
        }
        return { groupByCategory: false, sidebarType: 'default', storageId: 'presentation', ungroupedData: presentations.map((presentation) => this.toSidebarCard(presentation)) };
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
    }

    private toSidebarCard(presentation: StudentPresentationAssessment): SidebarCardElement {
        return {
            id: presentation.instanceId!,
            title: presentation.presentationAssessment?.title ?? '',
            subtitleLeft: presentation.presentationDate ? dayjs(presentation.presentationDate).format('MMM DD, YYYY HH:mm') : undefined,
            subtitleRight: presentationResultText(presentation, (key) => this.translateService.instant(key)),
            size: 'M',
        };
    }
}
