import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { ActivatedRoute, Router } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { Location } from '@angular/common';
import { onError } from 'app/foundation/util/global.utils';
import { AttachmentVideoUnitApi } from 'app/openapi/api/attachment-video-unit-api';
import type { LectureUnitSplit } from 'app/openapi/model/lecture-unit-split';
import type { LectureUnitSplitInformation } from 'app/openapi/model/lecture-unit-split-information';
import { convertDateFromClient, convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { LectureUnitApi } from 'app/openapi/api/lecture-unit-api';
import { combineLatest } from 'rxjs';
import dayjs from 'dayjs/esm';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';
import { Subject } from 'rxjs';
import { debounceTime, repeat, switchMap } from 'rxjs/operators';
import { LectureUnitLayoutComponent } from '../lecture-unit-layout/lecture-unit-layout.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableEmptyLayoutActionsDirective, TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/** A proposed section of the PDF, with the release date as the date picker works with it. */
export type SplitUnit = {
    unitName: string;
    releaseDate?: dayjs.Dayjs;
    startPage: number;
    endPage: number;
};

/** The PDF item whose file is split, when the lecture editor opened this page for one of its items. */
export interface SplitSourceUnit {
    id: number;
    name?: string;
}

/** What the page that opens this one passes in the navigation state. */
interface SplitNavigationState {
    file?: File;
    sourceUnit?: SplitSourceUnit;
    returnToEditor?: boolean;
}

@Component({
    selector: 'jhi-attachment-video-units',
    templateUrl: './attachment-video-units.component.html',
    imports: [
        LectureUnitLayoutComponent,
        TranslateDirective,
        FormsModule,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiDatePickerComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiTableDirective,
        TumAetUiTableEmptyLayoutActionsDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTooltipDirective,
        ArtemisTranslatePipe,
    ],
})
export class AttachmentVideoUnitsComponent implements OnInit {
    private activatedRoute = inject(ActivatedRoute);
    private router = inject(Router);
    private readonly attachmentVideoUnitApi = inject(AttachmentVideoUnitApi);
    private readonly lectureUnitApi = inject(LectureUnitApi);
    private alertService = inject(AlertService);
    private translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly location = inject(Location);

    lectureId!: number; // set in constructor from route params
    courseId!: number; // set in constructor from route params
    readonly isLoading = signal(false);
    isProcessingMode = false;
    readonly units = signal<SplitUnit[]>([]);
    readonly numberOfPages = signal<number>(undefined!);
    /** How many sections Artemis found in the PDF, before the user changed the proposal. */
    readonly foundSections = signal(0);
    /**
     * Only a proposal that was loaded can lack sections; a failed load shows its own error instead. Rows the user removed from a proposal
     * with sections do not mean that the PDF has none.
     */
    readonly showsNoSectionsHint = computed(() => !!this.numberOfPages() && this.foundSections() === 0 && this.units().length === 0);
    /** What Artemis found, which also says how many slides the ranges can use. */
    readonly summaryKey = computed(() => {
        const found = this.foundSections();
        return `artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.split.${found === 0 ? 'summaryNone' : found === 1 ? 'summarySingle' : 'summary'}`;
    });
    readonly createLabelKey = computed(() => {
        const count = this.units().length;
        return `artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.${count === 0 ? 'createEmpty' : count === 1 ? 'createSingle' : 'create'}`;
    });
    faBan = faBan;
    faTimes = faTimes;
    faPlus = faPlus;
    faExclamationTriangle = faExclamationTriangle;
    faCircleInfo = faCircleInfo;

    readonly invalidUnitTableMessage = signal<string | undefined>(undefined);
    //Comma-seperated keyphrases used to detect slides to be removed
    keyphrases = '';
    private search = new Subject<void>();
    readonly removedSlidesNumbers = signal<number[]>([]);

    /**
     * What the page that opened this one passed: the file, and from the lecture editor the PDF item it comes from. The browser keeps it in the
     * history entry, so a reload of the page still has it when the router no longer passes it.
     */
    private readonly navigationState = (this.router.currentNavigation()?.extras?.state ?? this.location.getState()) as SplitNavigationState | undefined;
    readonly file = this.navigationState?.file;
    /** The PDF item the file comes from; the lecture editor passes it only to instructors, who may delete content. */
    readonly sourceUnit: SplitSourceUnit | undefined = this.navigationState?.sourceUnit;
    /** Whether the PDF item is deleted once its sections exist as items, so the lecture does not hold the slides twice. */
    readonly removeSourceUnit = signal(true);
    readonly isRemovingSourceUnit = computed(() => !!this.sourceUnit && this.removeSourceUnit());
    /** Set when the lecture editor opened this page, which is the previous entry in the history and where the page leads back to. */
    private readonly returnToEditor = this.navigationState?.returnToEditor === true;
    filename!: string; // set asynchronously after the slides upload completes, before subsequent reads
    //time until the file gets uploaded again. Must be less or equal than minutesUntilDeletion in AttachmentVideoUnitResource.java
    readonly MINUTES_UNTIL_DELETION = 29;

    constructor() {
        const lectureRoute = this.activatedRoute.parent!.parent!;
        combineLatest([lectureRoute.paramMap, lectureRoute.parent!.paramMap]).subscribe(([params]) => {
            this.lectureId = Number(params.get('lectureId'));
            this.courseId = Number(params.get('courseId'));
        });
    }

    /**
     * Life cycle hook called by Angular to indicate that Angular is done creating the component
     */
    ngOnInit(): void {
        this.keyphrases = '';
        this.removedSlidesNumbers.set([]);
        this.isLoading.set(true);
        this.isProcessingMode = true;

        const file = this.file;
        if (!file) {
            // Opened without a file, such as through a link: there is nothing to split, so the page leads to the lecture editor, where a split starts.
            this.alertService.warning('artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.noFile');
            this.isLoading.set(false);
            if (this.returnToEditor) {
                this.backToEditor();
            } else {
                void this.router.navigate(this.editorRoute(), { replaceUrl: true });
            }
            return;
        }

        // Regularly re-upload the file when it gets deleted on the server, as long as the page is open.
        const reUpload = setTimeout(
            () => {
                this.attachmentVideoUnitApi
                    .uploadSlidesForProcessing(this.lectureId, file)
                    .pipe(repeat({ delay: 1000 * 60 * this.MINUTES_UNTIL_DELETION }), takeUntilDestroyed(this.destroyRef))
                    .subscribe({
                        next: (filename) => {
                            this.filename = filename;
                        },
                        error: (res: HttpErrorResponse) => {
                            onError(this.alertService, res);
                            this.isLoading.set(false);
                        },
                    });
            },
            1000 * 60 * this.MINUTES_UNTIL_DELETION,
        );
        this.destroyRef.onDestroy(() => clearTimeout(reUpload));

        this.attachmentVideoUnitApi
            .uploadSlidesForProcessing(this.lectureId, file)
            .pipe(
                switchMap((filename) => {
                    this.filename = filename;
                    return this.attachmentVideoUnitApi.getAttachmentVideoUnitsData(this.lectureId, filename);
                }),
            )
            .subscribe({
                next: (res) => {
                    // The server sends the release dates as text, but the date picker works with dates.
                    const proposedUnits = res.units?.map((unit) => this.toSplitUnit(unit)) ?? [];
                    this.units.set(res.units ? proposedUnits : this.units());
                    this.foundSections.set(proposedUnits.length);
                    this.numberOfPages.set(res.numberOfPages!);
                    this.isLoading.set(false);
                },
                error: (res: HttpErrorResponse) => {
                    onError(this.alertService, res);
                    this.isLoading.set(false);
                },
            });

        this.search
            .pipe(
                debounceTime(500),
                switchMap(() => {
                    return this.attachmentVideoUnitApi.getSlidesToRemove(this.lectureId, this.filename, this.keyphrases);
                }),
            )
            .subscribe({
                next: (res) => {
                    this.removedSlidesNumbers.set(res.map((n) => n + 1));
                },
                error: (res: HttpErrorResponse) => {
                    onError(this.alertService, res);
                },
            });
    }

    /**
     * Creates the attachment video units with the information given on this page, then deletes the PDF item they come from if the user chose so.
     */
    createAttachmentVideoUnits(): void {
        if (this.validUnitInformation()) {
            this.isLoading.set(true);
            const lectureUnitInformation: LectureUnitSplitInformation = {
                units: this.units().map((unit) => ({
                    unitName: unit.unitName,
                    releaseDate: convertDateFromClient(unit.releaseDate),
                    startPage: unit.startPage,
                    endPage: unit.endPage,
                })),
                numberOfPages: this.numberOfPages(),
                removeSlidesCommaSeparatedKeyPhrases: this.keyphrases,
            };

            this.attachmentVideoUnitApi.createAttachmentVideoUnits(this.lectureId, this.filename, lectureUnitInformation).subscribe({
                next: () => {
                    if (this.isRemovingSourceUnit()) {
                        this.deleteSourceUnitAndLeave(this.sourceUnit!.id);
                    } else {
                        this.leaveAfterCreation();
                    }
                },
                error: (res: HttpErrorResponse) => {
                    onError(this.alertService, res);
                    this.isLoading.set(false);
                },
            });
        }
    }

    private toSplitUnit(unit: LectureUnitSplit): SplitUnit {
        return { unitName: unit.unitName!, releaseDate: convertDateStringFromServer(unit.releaseDate), startPage: unit.startPage!, endPage: unit.endPage! };
    }

    private deleteSourceUnitAndLeave(sourceUnitId: number): void {
        this.lectureUnitApi.deleteLectureUnit(sourceUnitId, this.lectureId).subscribe({
            next: () => this.leaveAfterCreation(),
            error: (res: HttpErrorResponse) => {
                // The new items exist, so the page is left anyway; the alert tells that the PDF item is still there.
                onError(this.alertService, res);
                this.leaveAfterCreation();
            },
        });
    }

    private leaveAfterCreation(): void {
        this.isLoading.set(false);
        if (this.returnToEditor) {
            // The finished split stays in the history as the next entry; without its file, Forward leads back to the editor.
            this.location.replaceState(this.location.path(), '', { returnToEditor: true });
            this.backToEditor();
        } else {
            // The page replaces itself in the history, so Back does not open the finished split again.
            void this.router.navigate(['../../'], { relativeTo: this.activatedRoute, replaceUrl: true });
        }
    }

    /** Goes back to the lecture editor that opened this page, so the editor is not in the history twice and its Close leaves at once. */
    private backToEditor(): void {
        this.location.back();
    }

    private editorRoute(): string[] {
        return ['course-management', this.courseId.toString(), 'lectures', this.lectureId.toString(), 'edit'];
    }

    set searchTerm(searchTerm: string) {
        //only consider non-empty searches for slide removal
        if (searchTerm.trim() !== '') {
            this.keyphrases = searchTerm;
            this.search.next();
        } else {
            this.removedSlidesNumbers.set([]);
        }
    }

    get searchTerm(): string {
        return this.keyphrases;
    }

    /**
     * Goes back to the lecture editor when it opened this page, else to the lecture page
     */
    cancelSplit() {
        if (this.returnToEditor) {
            this.backToEditor();
        } else {
            void this.router.navigate(['course-management', this.courseId.toString(), 'lectures', this.lectureId.toString()]);
        }
    }

    addRow() {
        const unitDynamic = {
            unitName: '',
            startPage: 0,
            endPage: 0,
        };
        this.units.update((units) => [...units, unitDynamic]);
        return true;
    }

    deleteRow(i: number) {
        if (this.units().length === 1) {
            return false;
        } else {
            this.units.update((units) => {
                const updated = [...units];
                updated.splice(i, 1);
                return updated;
            });
            return true;
        }
    }

    validUnitInformation(): boolean {
        const numberOfPages = this.numberOfPages();
        for (const unit of this.units()) {
            if (!unit.unitName) {
                this.invalidUnitTableMessage.set(this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.empty.unitName`));
                return false;
            }

            if (unit.startPage === null) {
                this.invalidUnitTableMessage.set(this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.empty.startPage`));
                return false;
            }

            if (unit.endPage === null) {
                this.invalidUnitTableMessage.set(this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.empty.endPage`));
                return false;
            }

            if (unit.startPage < 1) {
                this.invalidUnitTableMessage.set(this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.startPage`));
                return false;
            }

            if (unit.startPage > numberOfPages) {
                this.invalidUnitTableMessage.set(
                    this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.startPageBigger`, {
                        max: numberOfPages ?? '',
                    }),
                );
                return false;
            }

            if (unit.endPage < 1) {
                this.invalidUnitTableMessage.set(this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.endPageLower`));
                return false;
            }

            if (unit.endPage > numberOfPages) {
                this.invalidUnitTableMessage.set(
                    this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.endPage`, {
                        max: numberOfPages ?? '',
                    }),
                );
                return false;
            }

            if (unit.startPage > unit.endPage) {
                this.invalidUnitTableMessage.set(
                    this.translateService.instant(`artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.validation.invalidPages`, {
                        unitName: unit.unitName ?? '',
                    }),
                );
                return false;
            }
        }

        this.invalidUnitTableMessage.set(undefined);
        return true;
    }
}
