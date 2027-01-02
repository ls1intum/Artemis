import { Component, DestroyRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { mapValues } from 'lodash-es';
import {
    ActionType,
    DeleteDialogData,
    DeleteDialogDeleteHandler,
    EntitySummary,
    EntitySummaryCategory,
    EntitySummaryItem,
    triggerDeleteDialogDelete,
} from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { DeleteDialogWarningsComponent } from 'app/shared-ui/delete-dialog/component/delete-dialog-warnings.component';
import { hasLargeSummaryCount } from 'app/shared-ui/delete-dialog/entity-summary.util';
import { Observable } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faUndo } from '@fortawesome/free-solid-svg-icons/faUndo';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { FormsModule, NgForm } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ConfirmEntityNameComponent } from '../../confirm-entity-name/confirm-entity-name.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HttpErrorResponse } from '@angular/common/http';

let nextSummaryId = 0;

@Component({
    selector: 'jhi-delete-dialog',
    templateUrl: './delete-dialog.component.html',
    styleUrls: ['./delete-dialog.component.css'],
    imports: [
        FormsModule,
        TranslateDirective,
        ConfirmEntityNameComponent,
        DeleteDialogWarningsComponent,
        FaIconComponent,
        ArtemisTranslatePipe,
        TumAetUiTableDirective,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiProgressSpinnerComponent,
    ],
})
export class DeleteDialogComponent implements OnInit {
    private dialogRef = inject(TumAetUiDialogRef);
    private dialogConfig = inject<TumAetUiDialogConfig<DeleteDialogData>>(TumAetUiDialogConfig);
    private alertService = inject(AlertService);
    private destroyRef = inject(DestroyRef);

    protected readonly summaryId = `delete-summary-${nextSummaryId++}`;

    protected readonly faBan = faBan;
    protected readonly faSpinner = faSpinner;
    protected readonly faTimes = faTimes;
    protected readonly faTrash = faTrash;
    protected readonly faCheck = faCheck;
    protected readonly faUndo = faUndo;
    protected readonly faExclamationTriangle = faExclamationTriangle;

    readonly actionTypes = ActionType;
    protected readonly ButtonType = ButtonType;
    private delete!: DeleteDialogDeleteHandler; // set in ngOnInit() from dialog config data

    // Signals for reactive state
    submitDisabled = signal(false);
    entityTitle = signal('');
    buttonType = signal<ButtonType>(ButtonType.ERROR);
    entitySummary = signal<EntitySummary | undefined>({});
    categorizedEntitySummary = signal<EntitySummaryCategory[] | undefined>(undefined);
    isLoadingSummary = signal(false);
    readonly countCategories = computed(() => this.categorizedEntitySummary()?.filter((category) => !category.warningLines) ?? []);
    // The summary lists two items per row (label and value each), but a table in which no category has a second item per row only needs one pair of columns
    readonly summaryColumnCount = computed(() => (this.categorizedEntitySummary()?.some((category) => this.getItemPairs(category.items).some((pair) => pair.length > 1)) ? 4 : 2));
    // warn when the summary lists a lot of data, so nobody deletes an entity with much student work by accident
    readonly hasLargeCount = computed(() => hasLargeSummaryCount(this.categorizedEntitySummary()));

    // Regular properties for ngModel two-way binding
    confirmEntityName = '';
    // Backed by a signal via a getter/setter facade: the template binds [(ngModel)]="additionalChecksValues[checkKey]"
    // (a deep two-way target), so reads stay reactive while ngModel can still mutate the backing object in place.
    private readonly _additionalChecksValues = signal<{ [key: string]: boolean }>({});
    get additionalChecksValues(): { [key: string]: boolean } {
        return this._additionalChecksValues();
    }
    set additionalChecksValues(value: { [key: string]: boolean }) {
        this._additionalChecksValues.set(value);
    }

    private readonly deleteFormRef = viewChild.required<NgForm>('deleteForm');

    get deleteForm(): NgForm {
        return this.deleteFormRef();
    }

    readonly deleteQuestion = signal<string>(undefined!);
    readonly entitySummaryTitle = signal<string | undefined>(undefined);
    readonly translateValues = signal<{ [key: string]: unknown }>({});
    readonly deleteConfirmationText = signal<string>(undefined!);
    readonly requireConfirmationOnlyForAdditionalChecks = signal<boolean>(undefined!);
    readonly additionalChecks = signal<{ [key: string]: string } | undefined>(undefined);
    readonly actionType = signal<ActionType>(undefined!);
    // do not use faTimes icon if it's a confirmation but not a delete dialog
    readonly useFaCheckIcon = signal<boolean>(undefined!);

    // used by @for in the template
    objectKeys = Object.keys;

    warningTextColor!: string; // set in ngOnInit() based on buttonType

    /**
     * Life cycle hook called by Angular to indicate that Angular is done creating the component
     */
    ngOnInit(): void {
        const data = this.dialogConfig.data;
        if (!data) {
            throw new Error('Delete dialog requires its entity and action configuration');
        }
        this.entityTitle.set(data.entityTitle ?? '');
        this.deleteQuestion.set(data.deleteQuestion ?? 'entity.action.deleteQuestion');
        this.translateValues.set(data.translateValues);
        this.deleteConfirmationText.set(data.deleteConfirmationText ?? '');
        this.additionalChecks.set(data.additionalChecks);
        this.entitySummaryTitle.set(data.entitySummaryTitle);
        this.actionType.set(data.actionType);
        this.buttonType.set(data.buttonType);
        this.delete = data.delete;
        this.requireConfirmationOnlyForAdditionalChecks.set(data.requireConfirmationOnlyForAdditionalChecks);

        // Fetch entity summary if provided
        if (data.fetchCategorizedEntitySummary) {
            this.fetchCategorizedEntitySummary(data.fetchCategorizedEntitySummary);
        } else if (data.fetchEntitySummary) {
            this.fetchEntitySummary(data.fetchEntitySummary);
        }

        // Note: Error handling is done in DeleteDialogService since the dialog closes immediately on confirm.
        // The service subscribes to dialogError and displays errors via AlertService.

        if (this.additionalChecks()) {
            this.additionalChecksValues = mapValues(this.additionalChecks(), () => false);
        }
        this.useFaCheckIcon.set(this.buttonType() !== ButtonType.ERROR);
        if (ButtonType.ERROR !== this.buttonType()) {
            this.warningTextColor = '';
        } else {
            this.warningTextColor = 'text-state-danger';
        }
    }

    /**
     * Closes the dialog
     */
    clear(): void {
        this.dialogRef.close();
    }

    /**
     * Emits delete event, closes the dialog immediately, and passes additional checks from the dialog.
     * The dialog closes right away so that the progress bar overlay can be shown during the delete operation.
     */
    confirmDelete(): void {
        this.submitDisabled.set(true);
        triggerDeleteDialogDelete(this.delete, this.additionalChecksValues);
        this.dialogRef.close();
    }

    /**
     * Check if at least one additionalCheck is selected
     */
    get isAnyAdditionalCheckSelected(): boolean {
        return Object.values(this.additionalChecksValues).some((check) => check);
    }

    /**
     * Groups items into pairs for 4-column layout display
     */
    getItemPairs(items: EntitySummaryItem[]): EntitySummaryItem[][] {
        const visibleItems = items.filter((item) => item.value !== undefined);
        const pairs: EntitySummaryItem[][] = [];
        for (let i = 0; i < visibleItems.length; i += 2) {
            pairs.push(visibleItems.slice(i, i + 2));
        }
        return pairs;
    }

    /**
     * Fetches entity summary
     */
    private fetchEntitySummary(fetchEntitySummary: Observable<EntitySummary>): void {
        this.isLoadingSummary.set(true);
        fetchEntitySummary.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (entitySummary: EntitySummary) => {
                this.entitySummary.set(entitySummary);
                this.isLoadingSummary.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.isLoadingSummary.set(false);
                this.alertService.error('error.unexpectedError', { error: error.message });
            },
        });
    }

    /**
     * Fetches categorized entity summary
     */
    private fetchCategorizedEntitySummary(fetchCategorizedEntitySummary: Observable<EntitySummaryCategory[]>): void {
        this.isLoadingSummary.set(true);
        fetchCategorizedEntitySummary.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (categorizedEntitySummary: EntitySummaryCategory[]) => {
                this.categorizedEntitySummary.set(categorizedEntitySummary);
                this.isLoadingSummary.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.isLoadingSummary.set(false);
                this.alertService.error('error.unexpectedError', { error: error.message });
            },
        });
    }
}
