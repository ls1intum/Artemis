import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Course } from 'app/course/shared/entities/course.model';
import { createAthenaCourseConfigState } from 'app/course/manage/services/athena-course-config.state';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

/**
 * The single course-level Athena toggle shown on the course overview, next to the Iris toggle. Each change is saved
 * immediately. Mirrors {@link IrisEnabledComponent}: one switch plus a link into the settings page for anything finer.
 */
@Component({
    selector: 'jhi-athena-enabled',
    templateUrl: './athena-enabled.component.html',
    imports: [TumAetUiToggleSwitchComponent, FormsModule, TranslateDirective, ArtemisTranslatePipe, RouterLink, TumAetUiButtonDirective, TumAetUiMessageComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AthenaEnabledComponent {
    course = input.required<Course>();

    /**
     * Loading, switching and rolling back are the same here as on the settings page and in the onboarding wizard, so
     * all three share this state. It is replaced whenever the course is: the course detail page stays on screen when
     * only its course id changes.
     */
    private readonly state = createAthenaCourseConfigState(computed(() => this.course()?.id));

    readonly masterEnabled = computed(() => this.state()?.masterEnabled() ?? false);

    /** Until the configuration has loaded, "Disabled" is only a fallback, so the toggle cannot be switched yet. */
    readonly loaded = computed(() => this.state()?.loaded() ?? false);

    /** After a failed load the toggle is hidden, since its state would be a guess; reloading the page loads it again. */
    readonly loadFailed = computed(() => this.state()?.loadFailed() ?? false);

    /**
     * Route to the settings page. Computed rather than a method, because `[routerLink]="settingsRoute()"` is evaluated
     * on every change-detection pass and a fresh array each pass makes RouterLink re-process the link every time.
     */
    readonly settingsRoute = computed(() => ['/course-management', String(this.course()?.id), 'athena-settings']);

    /**
     * Switch the course-overview toggle and save it right away.
     *
     * @param enabled whether Athena should be on for the course
     */
    setEnabled(enabled: boolean) {
        this.state()?.setMasterEnabled(enabled);
    }
}
