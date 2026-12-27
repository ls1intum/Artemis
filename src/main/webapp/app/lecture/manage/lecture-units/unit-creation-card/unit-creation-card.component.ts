import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faFileVideo } from '@fortawesome/free-solid-svg-icons/faFileVideo';
import { faLink } from '@fortawesome/free-solid-svg-icons/faLink';
import { faScroll } from '@fortawesome/free-solid-svg-icons/faScroll';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { Params, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';

interface UnitCreationOption {
    type: LectureUnitType;
    buttonId: string;
    /** The page with the form: the lecture form opens it in its content section, only a file or video has a page of its own. */
    link: string;
    queryParams?: Params;
    icon: IconDefinition;
    label: string;
}

/** The buttons that add one content item of a kind, either by opening its form on the page or by linking to the page with the form. */
@Component({
    selector: 'jhi-unit-creation-card',
    templateUrl: './unit-creation-card.component.html',
    imports: [RouterLink, FaIconComponent, TumAetUiButtonDirective, TranslateDirective, DocumentationButtonComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UnitCreationCardComponent {
    protected readonly documentationType: DocumentationType = 'Units';

    /** Emits the chosen kind instead of navigating, for a page that opens the form itself. */
    readonly emitEvents = input<boolean>(false);

    readonly onUnitCreationCardClicked = output<LectureUnitType>();

    protected readonly options: UnitCreationOption[] = [
        {
            type: LectureUnitType.TEXT,
            buttonId: 'createTextUnitButton',
            link: '../edit',
            queryParams: { createUnit: LectureUnitType.TEXT },
            icon: faScroll,
            label: 'artemisApp.lectureUnit.unitCreationCard.text',
        },
        {
            type: LectureUnitType.EXERCISE,
            buttonId: 'createExerciseUnitButton',
            link: '../edit',
            queryParams: { createUnit: LectureUnitType.EXERCISE },
            icon: faCheck,
            label: 'artemisApp.lectureUnit.unitCreationCard.exercise',
        },
        {
            type: LectureUnitType.ONLINE,
            buttonId: 'createOnlineUnitButton',
            link: '../edit',
            queryParams: { createUnit: LectureUnitType.ONLINE },
            icon: faLink,
            label: 'artemisApp.lectureUnit.unitCreationCard.online',
        },
        {
            type: LectureUnitType.ATTACHMENT_VIDEO,
            buttonId: 'createAttachmentVideoUnitButton',
            link: './attachment-video-units/create',
            icon: faFileVideo,
            label: 'artemisApp.lectureUnit.unitCreationCard.attachmentVideo',
        },
    ];

    onButtonClicked(type: LectureUnitType) {
        this.onUnitCreationCardClicked.emit(type);
    }
}
