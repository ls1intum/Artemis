import { Component, input, signal } from '@angular/core';
import { IrisEnabledComponent } from 'app/iris/manage/settings/shared/iris-enabled/iris-enabled.component';
import { Course } from 'app/course/shared/entities/course.model';
import { IrisLogoComponent } from 'app/iris/overview/iris-logo/iris-logo.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AboutIrisModalComponent } from 'app/iris/overview/about-iris-modal/about-iris-modal.component';
import { AthenaEnabledComponent } from 'app/course/manage/control-center/athena-enabled/athena-enabled.component';
import { AthenaLogoComponent } from 'app/shared-ui/athena-logo/athena-logo.component';
import { AboutAthenaModalComponent } from 'app/course/manage/control-center/about-athena-modal/about-athena-modal.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

/** The AI features of a course, one line each: a switch, a link to the settings and a dialog that explains the feature. */
@Component({
    selector: 'jhi-control-center',
    imports: [
        IrisEnabledComponent,
        IrisLogoComponent,
        AthenaEnabledComponent,
        AthenaLogoComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        AboutIrisModalComponent,
        AboutAthenaModalComponent,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
    ],
    templateUrl: './control-center.component.html',
    styleUrls: ['./control-center.component.css'],
})
export class ControlCenterComponent {
    protected readonly faQuestionCircle = faQuestionCircle;

    course = input.required<Course>();
    irisEnabled = input.required<boolean>();
    athenaEnabled = input.required<boolean>();

    protected readonly aboutIrisModalVisible = signal(false);
    protected readonly aboutAthenaModalVisible = signal(false);
}
