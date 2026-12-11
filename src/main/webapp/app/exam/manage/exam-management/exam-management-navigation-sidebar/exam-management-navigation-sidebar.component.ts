import { isRealExam } from 'app/exam/overview/exam.utils';
import { ChangeDetectionStrategy, Component, ElementRef, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { CourseSidebarToggleButtonComponent } from 'app/course/shared/course-sidebar-toggle-button/course-sidebar-toggle-button.component';
import { DocumentationButtonComponent, DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';
import { faClipboard } from '@fortawesome/free-solid-svg-icons/faClipboard';
import { faDisplay } from '@fortawesome/free-solid-svg-icons/faDisplay';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFlaskVial } from '@fortawesome/free-solid-svg-icons/faFlaskVial';
import { faGraduationCap } from '@fortawesome/free-solid-svg-icons/faGraduationCap';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { faListAlt } from '@fortawesome/free-solid-svg-icons/faListAlt';
import { faThList } from '@fortawesome/free-solid-svg-icons/faThList';
import { faUser } from '@fortawesome/free-solid-svg-icons/faUser';
import { faVial } from '@fortawesome/free-solid-svg-icons/faVial';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { NavigationEnd, Router, RouterModule } from '@angular/router';
import { filter } from 'rxjs/operators';
import { SidebarSubpageItem } from 'app/exam/manage/exam-management/exam-management-navigation-sidebar/sidebar-subpage-item/sidebar-subpage-item';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Course } from 'app/course/shared/entities/course.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FeatureToggleHideDirective } from 'app/foundation/feature-toggle/feature-toggle-hide.directive';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

@Component({
    selector: 'jhi-exam-management-navigation-sidebar',
    templateUrl: './exam-management-navigation-sidebar.component.html',
    styleUrls: ['./exam-management-navigation-sidebar.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        CourseTitleBarTitleComponent,
        CourseSidebarToggleButtonComponent,
        DocumentationButtonComponent,
        TumAetUiPanelComponent,
        FaIconComponent,
        RouterModule,
        SidebarSubpageItem,
        ArtemisTranslatePipe,
        TranslateDirective,
        FeatureToggleHideDirective,
        TumAetUiTooltipDirective,
    ],
})
export class ExamManagementNavigationSidebarComponent {
    private router = inject(Router);
    private elementRef = inject(ElementRef<HTMLElement>);

    protected readonly isRealExam = isRealExam;
    protected readonly ExamMode = ExamMode;
    protected readonly FeatureToggle = FeatureToggle;

    readonly isCollapsed = input<boolean>(false);

    readonly course = input.required<Course>();
    readonly exams = input.required<Exam[]>();

    readonly toggleSidebar = output<void>();

    readonly documentationType: DocumentationType = 'Exams';

    // Icons
    readonly faListAlt = faListAlt;
    readonly faInfoCircle = faInfoCircle;
    readonly faThList = faThList;
    readonly faWrench = faWrench;
    readonly faUser = faUser;
    readonly faEye = faEye;
    readonly faFlaskVial = faFlaskVial;
    readonly faClipboard = faClipboard;
    readonly faDisplay = faDisplay;
    readonly faGraduationCap = faGraduationCap;
    readonly faVial = faVial;

    // State for the accordion
    readonly expandedExams = signal<Set<number>>(new Set<number>());

    constructor() {
        // Automatically expand the exam that matches the current URL
        this.router.events
            .pipe(
                filter((event) => event instanceof NavigationEnd),
                takeUntilDestroyed(),
            )
            .subscribe(() => this.expandActiveExam());

        // Check initial URL
        this.expandActiveExam();
    }

    private expandActiveExam() {
        let route = this.router.routerState.root.snapshot;
        let examIdStr: string | null = null;

        // Traverse down the route tree to find the examId param
        while (route) {
            if (route.paramMap.has('examId')) {
                examIdStr = route.paramMap.get('examId');
            }
            route = route.firstChild!;
        }

        if (examIdStr) {
            const examId = parseInt(examIdStr, 10);
            if (!isNaN(examId)) {
                // Expand exam
                this.expandedExams.update((set) => {
                    const newSet = new Set(set);
                    newSet.add(examId);
                    return newSet;
                });

                // Scroll to the link that is actually active, not to the panel holding it. Opening a deep link far
                // down a long list leaves the panel header already on screen, so `nearest` scrolled nothing while
                // the active link itself sat below the fold. Fall back to the panel when no link is active yet.
                setTimeout(() => {
                    const activeLink = this.elementRef.nativeElement.querySelector('a.active');
                    const target = activeLink ?? document.getElementById('exam-' + examId);
                    target?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
                }, 100);
            }
        }
    }

    toggleExam(examId: number) {
        this.expandedExams.update((set) => {
            const newSet = new Set(set);
            if (newSet.has(examId)) {
                newSet.delete(examId);
            } else {
                newSet.add(examId);
            }
            return newSet;
        });
    }

    onPanelClick(examId: number, event: MouseEvent) {
        // prevent collapse when clicking inside content
        const target = event.target as HTMLElement | null;
        if (target?.closest('.tumaet-ui-panel-content-container') || target?.closest('.tumaet-ui-panel-toggler')) {
            return;
        }

        this.toggleExam(examId);
    }
}
