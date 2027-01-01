import { EventEmitter } from '@angular/core';
import { Observable } from 'rxjs';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';

/**
 * Defines the type of the action handled by delete dialog
 */
export enum ActionType {
    Delete = 'delete',
    Reset = 'reset',
    Cleanup = 'cleanup',
    Remove = 'remove',
    Unlink = 'unlink',
    NoButtonTextDelete = 'noButtonTextDelete',
    EndNow = 'endNow',
}

/**
 * Summary of the entity that will be deleted.
 * Key is i18n key, value is the value that will be displayed
 */
export interface EntitySummary {
    [key: string]: string | number | boolean | undefined;
}

/**
 * A single item in an entity summary category
 */
export interface EntitySummaryItem {
    labelKey: string;
    value: string | number | boolean | undefined;
    // emphasises the value, e.g. because it is a large amount of data that is about to be deleted
    highlight?: boolean;
    // the amount is never emphasised, e.g. because it counts infrastructure or registrations instead of student work that would be lost
    neverHighlight?: boolean;
}

/**
 * A category grouping related summary items
 */
export interface EntitySummaryCategory {
    titleKey: string;
    items: EntitySummaryItem[];
    // makes the category a warning that is shown above the others: its title is the warning, followed by these lines
    warningLines?: string[];
}

export type DeleteDialogDeleteHandler = EventEmitter<{ [key: string]: boolean }> | ((additionalChecksValues: { [key: string]: boolean }) => void);

export function triggerDeleteDialogDelete(handler: DeleteDialogDeleteHandler, additionalChecksValues: { [key: string]: boolean } = {}): void {
    if (handler instanceof EventEmitter) {
        handler.emit(additionalChecksValues);
        return;
    }
    handler(additionalChecksValues);
}

/**
 * Data that will be passed to the delete dialog component
 */
export interface DeleteDialogData {
    // error message emitted from the component delete method, that will be handled by the dialog
    // when delete method succeeded empty message is sent
    dialogError?: Observable<string>;

    // title of the entity we want to delete
    entityTitle?: string;

    // i18n key, that will be translated
    deleteQuestion?: string;

    // i18n key, that will be translated
    entitySummaryTitle?: string;

    // observable that will fetch the entity summary (flat structure)
    fetchEntitySummary?: Observable<EntitySummary>;

    // observable that will fetch the categorized entity summary (grouped structure)
    fetchCategorizedEntitySummary?: Observable<EntitySummaryCategory[]>;

    // parameters used for the delete question
    translateValues: { [key: string]: unknown };

    // i18n key, if undefined no safety check will take place (input name of the entity)
    deleteConfirmationText?: string;

    // object with check name as a key and i18n key as a value, check names will be used for the return statement
    additionalChecks?: { [key: string]: string };

    // type of the action that the delete dialog will handle
    actionType: ActionType;

    //button type determining the style of the button
    buttonType: ButtonType;

    // callback passed to the delete dialog component
    delete: DeleteDialogDeleteHandler;

    // require the confirmation security check only when at least one additional check is selected
    requireConfirmationOnlyForAdditionalChecks: boolean;
}
