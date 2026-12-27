import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import dayjs from 'dayjs/esm';
import { Component, inject, input } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { CompetencyProgress, CompetencyStatus, CourseCompetency, getCompetencyStatus, getIcon, getMastery, getProgress } from 'app/atlas/shared/entities/competency.model';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CompetencyRingsComponent } from 'app/atlas/shared/competency-rings/competency-rings.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';

@Component({
    selector: 'jhi-competency-card',
    templateUrl: './competency-card.component.html',
    imports: [RouterLink, FaIconComponent, TumAetUiTagComponent, TranslateDirective, CompetencyRingsComponent, ArtemisTranslatePipe, ArtemisTimeAgoPipe, MarkdownDirective],
})
export class CompetencyCardComponent {
    translateService = inject(TranslateService);

    courseId = input<number | undefined>();
    competency = input<CourseCompetency>();
    isPrerequisite = input<boolean>();
    noProgressRings = input<boolean>(false);

    protected readonly getIcon = getIcon;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faCheck = faCheck;
    protected readonly CompetencyStatus = CompetencyStatus;

    getUserProgress(): CompetencyProgress {
        const userProgress = this.competency()?.userProgress?.first();
        if (userProgress) {
            return userProgress;
        }
        return { progress: 0, confidence: 1 };
    }

    get progress(): number {
        return getProgress(this.getUserProgress());
    }

    get mastery(): number {
        return getMastery(this.getUserProgress());
    }

    get status(): CompetencyStatus {
        return getCompetencyStatus(this.getUserProgress(), this.competency()?.masteryThreshold);
    }

    get isMastered(): boolean {
        return this.status === CompetencyStatus.MASTERED;
    }

    get isLinked(): boolean {
        return !!this.courseId() && !!this.competency()?.id;
    }

    get softDueDatePassed(): boolean {
        return dayjs().isAfter(this.competency()?.softDueDate);
    }
}
