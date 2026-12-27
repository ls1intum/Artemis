import { Component, computed, input } from '@angular/core';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { DetailType } from 'app/shared-ui/detail-overview-list/detail-overview-list.component';
import { Detail, MarkdownDetail, ShownDetail } from 'app/shared-ui/detail-overview-list/detail.model';
import { ExerciseDetailDirective } from 'app/shared-ui/detail-overview-list/exercise-detail.directive';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { NoDataComponent } from 'app/shared-ui/components/no-data/no-data-component';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** The settings of a course as rows of name and value. A longer text is folded below the rows. */
@Component({
    selector: 'jhi-course-detail-list',
    templateUrl: './course-detail-list.component.html',
    styleUrl: './course-detail-list.component.css',
    imports: [ExerciseDetailDirective, FormFoldComponent, HelpIconComponent, MarkdownDirective, NoDataComponent, TranslateDirective],
})
export class CourseDetailListComponent {
    readonly details = input.required<Detail[]>();

    protected readonly DetailType = DetailType;

    protected readonly texts = computed(() =>
        this.details().filter((detail): detail is MarkdownDetail => !!detail && detail.type === DetailType.Markdown && !!detail.data.markdown),
    );
    protected readonly rows = computed(() => this.details().filter((detail): detail is ShownDetail => !!detail && !this.texts().some((text) => text === detail)));
}
