import { AccountService } from 'app/core/auth/account.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ActivatedRoute, Params, RouterLink } from '@angular/router';
import { Course } from 'app/course/shared/entities/course.model';
import { Observable, Subscription, combineLatestWith } from 'rxjs';
import { SortService } from 'app/foundation/service/sort.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { TranslateService } from '@ngx-translate/core';
import { onError } from 'app/foundation/util/global.utils';
import { getLinkToSubmissionAssessment } from 'app/foundation/util/navigation.utils';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faFolderOpen } from '@fortawesome/free-solid-svg-icons/faFolderOpen';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';

import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDurationFromSecondsPipe } from 'app/foundation/pipes/artemis-duration-from-seconds.pipe';
import { ComplaintDTO } from 'app/assessment/shared/entities/complaint-dto.model';

@Component({
    selector: 'jhi-complaint-list',
    templateUrl: './list-of-complaints.component.html',
    imports: [
        TranslateDirective,
        FormsModule,
        FaIconComponent,
        TumAetUiTooltipDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        ArtemisDurationFromSecondsPipe,
        RouterLink,
        TumAetUiButtonDirective,
        TumAetUiTableDirective,
        TumAetUiSelectComponent,
        TumAetUiCheckboxComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
    ],
    providers: [ArtemisDatePipe],
})
export class ListOfComplaintsComponent implements OnInit {
    complaintService = inject(ComplaintService);
    private accountService = inject(AccountService);
    private alertService = inject(AlertService);
    private route = inject(ActivatedRoute);
    private sortService = inject(SortService);
    private translateService = inject(TranslateService);
    private artemisDatePipe = inject(ArtemisDatePipe);
    private courseManagementService = inject(CourseManagementService);

    readonly ComplaintType = ComplaintType;

    // Async-loaded, template-bound state — signals so the list/loading state render under zoneless without markForCheck.
    readonly complaints = signal<Complaint[]>([]);
    readonly complaintType = signal<ComplaintType>(undefined!);

    private courseId!: number; // set in ngOnInit() from route params
    private exerciseId!: number; // set in ngOnInit() from route params
    private tutorId!: number; // set in ngOnInit() from route query params
    private examId?: number;
    readonly course = signal<Course>(undefined!);
    /** The correction round the list was opened for; an accepted complaint is assessed in the round after it. */
    readonly correctionRound = signal(0);
    private readonly sortingPredicateState = signal('id');
    private readonly reverseOrderState = signal(false);

    get complaintsSortingPredicate(): string {
        return this.sortingPredicateState();
    }
    set complaintsSortingPredicate(value: string) {
        this.sortingPredicateState.set(value);
    }

    get complaintsReverseOrder(): boolean {
        return this.reverseOrderState();
    }
    set complaintsReverseOrder(value: boolean) {
        this.reverseOrderState.set(value);
    }
    readonly complaintsToShow = signal<Complaint[]>([]);
    readonly showAddressedComplaints = signal(false);
    readonly allComplaintsForTutorLoaded = signal(false);
    readonly isLoadingAllComplaints = signal(false);
    readonly filterOption = signal<number | undefined>(undefined);
    readonly assessorFilter = signal<string | undefined>(undefined); // assessorKey, only meaningful once allComplaintsForTutorLoaded()

    readonly loading = signal(true);
    // Cached so toggling "mine"/"all" after the first fetch is a pure client-side swap, no repeat request.
    // Cleared whenever the route identity (course/exercise/exam/tutor/type) changes.
    private ownComplaints?: Complaint[];
    private allTutorsComplaints?: Complaint[];
    private mineScopeSubscription?: Subscription;
    private allScopeSubscription?: Subscription;
    private routeIdentity?: string;
    private selectedComplaintScope: 'mine' | 'all' = 'mine';

    /** Distinct assessors among the currently loaded complaints, for the "all" scope's assessor filter. */
    assessorFilterOptions(): { key: string | undefined; label: string }[] {
        return [
            { key: undefined, label: this.translateService.instant('artemisApp.complaint.listOfComplaints.allAssessors') },
            ...this.assessorOptions().map((assessor) => ({
                key: assessor.key,
                label: assessor.label || this.translateService.instant('artemisApp.complaint.listOfComplaints.unknownAssessor'),
            })),
        ];
    }

    readonly assessorOptions = computed(() => {
        const byKey = new Map<string, string>();
        for (const complaint of this.complaints()) {
            byKey.set(complaint.assessorKey ?? '', complaint.assessorLabel ?? '');
        }
        return Array.from(byKey, ([key, label]) => ({ key, label })).sort((a, b) => a.label.localeCompare(b.label));
    });

    /** The link and query parameters that open each shown complaint's assessment, by complaint id. Complaints that cannot be opened have no entry. */
    readonly assessmentLinks = computed(() => {
        const links = new Map<number, { link: string[]; queryParams: Params }>();
        for (const complaint of this.complaintsToShow()) {
            const assessmentLink = this.assessmentLinkFor(complaint);
            if (complaint.id !== undefined && assessmentLink) {
                links.set(complaint.id, assessmentLink);
            }
        }
        return links;
    });

    /** The scope controls serve both views, so their wording follows the complaint type of the current route. */
    readonly scopeTranslationKeyRoot = computed(() =>
        this.complaintType() === ComplaintType.MORE_FEEDBACK ? 'artemisApp.moreFeedback.list' : 'artemisApp.complaint.listOfComplaints',
    );
    // Icons
    faFolderOpen = faFolderOpen;
    faExclamationTriangle = faExclamationTriangle;

    readonly FILTER_OPTION_ADDRESSED_COMPLAINTS = 4; // the number passed by the chart through the route indicating that only addressed complaints should be shown

    ngOnInit(): void {
        this.route.params.pipe(combineLatestWith(this.route.queryParams, this.route.data)).subscribe((result) => {
            const params = result[0];
            const queryParams = result[1];
            const data = result[2];

            const courseId = Number(params['courseId']);
            const exerciseId = Number(params['exerciseId']);
            const examId = Number(params['examId']);
            const tutorId = Number(queryParams['tutorId']);
            const complaintType = data.complaintType as ComplaintType;
            const identity = `${courseId}|${exerciseId}|${examId}|${tutorId}|${complaintType}`;

            if (this.routeIdentity !== undefined && this.routeIdentity !== identity) {
                this.resetComplaintScopeForRouteChange();
            }
            this.routeIdentity = identity;

            this.courseId = courseId;
            this.exerciseId = exerciseId;
            this.examId = examId;
            this.tutorId = tutorId;
            this.correctionRound.set(Number(queryParams['correctionRound']) || 0);
            if (queryParams['filterOption']) {
                this.filterOption.set(Number(queryParams['filterOption']));
            }

            this.complaintType.set(complaintType);

            this.loadComplaints();
        });
    }

    /** Drop mine/all caches and cancel in-flight fetches so a prior route cannot update this one. */
    private resetComplaintScopeForRouteChange = (): void => {
        this.mineScopeSubscription?.unsubscribe();
        this.mineScopeSubscription = undefined;
        this.allScopeSubscription?.unsubscribe();
        this.allScopeSubscription = undefined;
        this.ownComplaints = undefined;
        this.allTutorsComplaints = undefined;
        this.selectedComplaintScope = 'mine';
        this.allComplaintsForTutorLoaded.set(false);
        this.isLoadingAllComplaints.set(false);
        this.assessorFilter.set(undefined);
        this.filterOption.set(undefined);
        this.showAddressedComplaints.set(false);
        this.complaints.set([]);
        this.complaintsToShow.set([]);
        this.loading.set(true);
    };

    loadComplaints() {
        let complaintResponse: Observable<HttpResponse<ComplaintDTO[]>>;

        if (!this.accountService.isAtLeastInstructorInCourseWithId(this.courseId)) {
            complaintResponse = this.exerciseId
                ? this.complaintService.findForTutorByExerciseId(this.exerciseId, this.complaintType())
                : this.complaintService.findForTutorByCourseId(this.courseId, this.complaintType());
        } else if (this.tutorId) {
            if (this.exerciseId) {
                complaintResponse = this.complaintService.findAllByTutorIdForExerciseId(this.tutorId, this.exerciseId, this.complaintType());
            } else if (this.examId) {
                // TODO make exam complaints visible for tutors too
                complaintResponse = this.complaintService.findAllByTutorIdForCourseId(this.tutorId, this.courseId, this.complaintType());
            } else {
                complaintResponse = this.complaintService.findAllByTutorIdForCourseId(this.tutorId, this.courseId, this.complaintType());
            }
        } else {
            if (this.exerciseId) {
                complaintResponse = this.complaintService.findAllByExerciseId(this.exerciseId, this.complaintType());
            } else if (this.examId) {
                complaintResponse = this.complaintService.findAllByCourseIdAndExamId(this.courseId, this.examId);
            } else {
                complaintResponse = this.complaintService.findAllByCourseId(this.courseId, this.complaintType());
            }
        }
        this.mineScopeSubscription?.unsubscribe();
        this.mineScopeSubscription = this.subscribeToComplaintResponse(complaintResponse, 'mine');
        this.courseManagementService.findForManagement(this.courseId).subscribe((response) => {
            // eslint-disable-next-line @typescript-eslint/no-non-null-asserted-optional-chain
            this.course.set(response?.body!);
        });
    }

    /**
     * Always updates the Mine/All cache for {@link scope}. Only writes the displayed list when that scope
     * is still selected and {@link routeIdentity} still matches the request's identity.
     */
    subscribeToComplaintResponse(complaintResponse: Observable<HttpResponse<ComplaintDTO[]>>, scope: 'mine' | 'all'): Subscription {
        const identity = this.routeIdentity;
        return complaintResponse.subscribe({
            next: (res) => {
                const complaints = res.body?.map((complaintDTO) => this.complaintService.convertComplaintFromServerInList(complaintDTO)) ?? [];
                if (scope === 'mine') {
                    this.ownComplaints = complaints;
                } else {
                    this.allTutorsComplaints = complaints;
                }
                if (identity !== this.routeIdentity || scope !== this.selectedComplaintScope) {
                    return;
                }
                this.complaints.set(complaints);
                if (scope === 'all') {
                    this.allComplaintsForTutorLoaded.set(true);
                }
                this.applyComplaintFilter();
            },
            error: (error: HttpErrorResponse) => {
                if (identity !== this.routeIdentity) {
                    return;
                }
                if (scope === 'all') {
                    this.isLoadingAllComplaints.set(false);
                    this.selectedComplaintScope = 'mine';
                    this.assessorFilter.set(undefined);
                    this.complaints.set(this.ownComplaints ?? []);
                    this.applyComplaintFilter();
                } else {
                    // `complete` never runs after an error, so the spinner would stay forever without this.
                    this.loading.set(false);
                }
                onError(this.alertService, error);
            },
            complete: () => {
                if (identity !== this.routeIdentity) {
                    return;
                }
                if (scope === 'all') {
                    this.isLoadingAllComplaints.set(false);
                } else {
                    this.loading.set(false);
                }
            },
        });
    }

    /**
     * Re-applies the addressed/unaddressed filter to the currently loaded {@link complaints} and updates {@link complaintsToShow}.
     */
    private applyComplaintFilter(): void {
        if (this.filterOption() === this.FILTER_OPTION_ADDRESSED_COMPLAINTS) {
            this.showAddressedComplaints.set(true);
        }

        let filtered: Complaint[];
        if (!this.showAddressedComplaints()) {
            filtered = this.complaints().filter((complaint) => complaint.accepted === undefined);
        } else if (this.filterOption() === this.FILTER_OPTION_ADDRESSED_COMPLAINTS) {
            filtered = this.complaints().filter((complaint) => complaint.accepted !== undefined);
        } else {
            filtered = this.complaints();
        }

        const assessorKey = this.assessorFilter();
        if (assessorKey !== undefined) {
            filtered = filtered.filter((complaint) => (complaint.assessorKey ?? '') === assessorKey);
        }

        this.complaintsToShow.set(filtered);
    }

    private assessmentLinkFor(complaint: Complaint): { link: string[]; queryParams: Params } | undefined {
        const submission = complaint.result?.submission;
        const participation = submission?.participation;
        const exercise = participation?.exercise;
        if (!submission?.id || !exercise?.type || exercise.id === undefined) {
            return undefined;
        }
        const acceptedComplaint = this.complaintType() === ComplaintType.COMPLAINT && complaint.accepted;
        const link = getLinkToSubmissionAssessment(
            exercise.type,
            this.courseId,
            exercise.id,
            participation?.id,
            submission.id,
            undefined, // even if the list of complaints are part of an exam, the assessment of non-exam exercises gets executed
            undefined,
            complaint.result!.id,
        );
        return { link, queryParams: { 'correction-round': this.correctionRound() + (acceptedComplaint ? 1 : 0) } };
    }

    protected onSortChange(event: TumAetUiTableSortEvent): void {
        this.complaintsSortingPredicate = event.field;
        this.complaintsReverseOrder = event.order === 1;
        this.sortRows();
    }

    sortRows() {
        const sorted = [...this.complaintsToShow()];
        switch (this.complaintsSortingPredicate) {
            case 'responseTime':
                this.sortService.sortByFunction(sorted, (complaint) => this.complaintService.getResponseTimeInSeconds(complaint), this.complaintsReverseOrder);
                break;
            case 'lockStatus':
                this.sortService.sortByFunction(sorted, (complaint) => this.calculateComplaintLockStatus(complaint), this.complaintsReverseOrder);
                break;
            case 'assessorName':
                // Same fallback as the rendered cell: foreign assessors only carry assessorLabel, result.assessor is redacted.
                this.sortService.sortByFunction(sorted, (complaint) => complaint.result?.assessor?.name || complaint.assessorLabel || '', this.complaintsReverseOrder);
                break;
            default:
                this.sortService.sortByProperty(sorted, this.complaintsSortingPredicate, this.complaintsReverseOrder);
        }
        this.complaintsToShow.set(sorted);
    }

    triggerAddressedComplaints() {
        this.showAddressedComplaints.update((value) => !value);

        if (!this.showAddressedComplaints()) {
            this.filterOption.set(undefined);
        }
        this.applyComplaintFilter();
    }

    /**
     * Switches between the tutor's own complaints and all complaints in the current scope (the exercise when the route
     * is exercise-scoped, otherwise the course). The "all" list is fetched from the server once and cached, so
     * switching back and forth afterwards is instant.
     */
    setComplaintScope(scope: 'mine' | 'all') {
        const wantAll = scope === 'all';
        if ((wantAll ? 'all' : 'mine') === this.selectedComplaintScope) {
            return;
        }

        if (!wantAll) {
            this.allScopeSubscription?.unsubscribe();
            this.allScopeSubscription = undefined;
            this.isLoadingAllComplaints.set(false);
            this.selectedComplaintScope = 'mine';
            this.assessorFilter.set(undefined);
            this.complaints.set(this.ownComplaints ?? []);
            this.allComplaintsForTutorLoaded.set(false);
            this.applyComplaintFilter();
            return;
        }

        this.selectedComplaintScope = 'all';
        if (this.allTutorsComplaints) {
            this.complaints.set(this.allTutorsComplaints);
            this.allComplaintsForTutorLoaded.set(true);
            this.applyComplaintFilter();
            return;
        }

        if (this.ownComplaints === undefined) {
            this.ownComplaints = this.complaints();
        }
        this.isLoadingAllComplaints.set(true);
        this.allScopeSubscription?.unsubscribe();
        // Must match the scope the Mine list was loaded with, otherwise "All" shows complaints of other exercises.
        const allComplaintsResponse = this.exerciseId
            ? this.complaintService.findAllWithoutStudentInformationForExerciseId(this.exerciseId, this.complaintType())
            : this.complaintService.findAllWithoutStudentInformationForCourseId(this.courseId, this.complaintType());
        this.allScopeSubscription = this.subscribeToComplaintResponse(allComplaintsResponse, 'all');
    }

    onAssessorFilterChange(key: string | undefined) {
        this.assessorFilter.set(key);
        this.applyComplaintFilter();
    }

    calculateComplaintLockStatus(complaint: Complaint) {
        if (complaint.complaintResponse && this.complaintService.isComplaintLocked(complaint)) {
            if (this.complaintService.isComplaintLockedByLoggedInUser(complaint)) {
                const endDate = this.artemisDatePipe.transform(complaint.complaintResponse?.lockEndDate);
                return this.translateService.instant('artemisApp.locks.lockInformationYou', {
                    endDate,
                });
            } else {
                const endDate = this.artemisDatePipe.transform(complaint.complaintResponse?.lockEndDate);
                const user = complaint.complaintResponse?.reviewer?.login;

                return this.translateService.instant('artemisApp.locks.lockInformation', {
                    endDate,
                    user,
                });
            }
        } else {
            return this.translateService.instant('artemisApp.locks.notUnlocked');
        }
    }

    updateFilteredComplaints(complaints: Complaint[]) {
        this.complaintsToShow.set(complaints.filter((complaint) => complaint.accepted === undefined));
    }

    resetFilterOptions(): void {
        this.updateFilteredComplaints(this.complaints());
        this.showAddressedComplaints.set(false);
        this.filterOption.set(undefined);
    }
}
