import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal, model } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMultiSelectComponent } from '@tumaet/ui-angular/multi-select';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getCompetenciesWithProgressResource } from 'app/openapi/api/competency-resources';

const EXAMPLES = ['template', 'postage', 'account', 'stations', 'stack', 'booking', 'routes'] as const;
type Source = (typeof EXAMPLES)[number] | 'goals';
const TRANSLATIONS = 'artemisApp.hyperion.generation.briefSources.';

/** Insert editable text only. Selecting a source does not change the brief or create competency links. */
@Component({
    selector: 'jhi-hyperion-brief-sources',
    templateUrl: './hyperion-brief-sources.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [FormsModule, TumAetUiSelectComponent, TumAetUiMultiSelectComponent, TumAetUiButtonComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class HyperionBriefSourcesComponent {
    private readonly translate = inject(TranslateService);
    private readonly atlas = inject(ProfileService).isModuleFeatureActive(MODULE_FEATURE_ATLAS);
    private readonly language = toSignal(this.translate.onLangChange);
    readonly courseId = input.required<number>();
    readonly maximumLength = input.required<number>();
    readonly brief = model.required<string>();

    readonly source = linkedSignal({ source: this.courseId, computation: (): Source | undefined => undefined });
    protected readonly choices = computed(() => {
        this.language();
        const choices = EXAMPLES.map((value) => ({ value, label: this.translate.instant(TRANSLATIONS + value + '.label') }));
        return this.atlas ? [{ value: 'goals', label: this.translate.instant(TRANSLATIONS + 'goals') }, ...choices] : choices;
    });

    private readonly requestedCourse = computed(() => (this.atlas && this.source() === 'goals' ? this.courseId() : undefined));
    protected readonly competencies = getCompetenciesWithProgressResource(this.requestedCourse);
    protected readonly options = computed(() => (this.competencies.hasValue() ? this.competencies.value().filter((goal) => goal.title?.trim()) : []));
    readonly selected = linkedSignal({ source: this.requestedCourse, computation: (): number[] => [] });

    private readonly addition = computed(() => {
        this.language();
        const source = this.source();
        if (!source) {
            return '';
        }
        if (source !== 'goals') {
            return this.translate.instant(TRANSLATIONS + source + '.text');
        }
        // Only include the course's teaching goals, never progress data or other linked content.
        const goals = this.options()
            .filter((goal) => this.selected().includes(goal.id))
            .map((goal) => {
                const level = goal.taxonomy ? ' (' + this.translate.instant('artemisApp.courseCompetency.taxonomies.' + goal.taxonomy) + ')' : '';
                const description = goal.description?.trim().replace(/\s+/g, ' ');
                return '- ' + goal.title + level + (description ? ' — ' + description : '');
            });
        return goals.length ? this.translate.instant(TRANSLATIONS + 'objectives') + '\n' + goals.join('\n') : '';
    });

    private readonly combined = computed(() => (this.brief().trim() ? this.brief() + '\n\n' : '') + this.addition());
    protected readonly tooLong = computed(() => !!this.addition() && this.combined().length > this.maximumLength());

    insert(): void {
        if (this.addition() && !this.tooLong()) {
            this.brief.set(this.combined());
            this.source.set(undefined);
        }
    }
}
