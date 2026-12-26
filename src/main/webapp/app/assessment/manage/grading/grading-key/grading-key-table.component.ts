import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { Component, OnInit, computed, inject, input, model, signal } from '@angular/core';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { GradeStep, GradeStepsDTO } from 'app/assessment/shared/entities/grade-step.model';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { GradeEditMode } from 'app/assessment/manage/grading/grading.component';
import { BonusApi } from 'app/openapi/api/bonus-api';
import { toBonus } from 'app/assessment/shared/util/bonus-response.util';
import { map } from 'rxjs/operators';
import { Observable } from 'rxjs';
import { ActivatedRoute } from '@angular/router';
import { loadGradingKeyUrlParams } from 'app/assessment/manage/grading/grading-key-overview/grading-key-helper';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { GradeStepBoundsPipe } from 'app/foundation/pipes/grade-step-bounds.pipe';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ScoresStorageService } from 'app/course/manage/course-scores/scores-storage.service';

@Component({
    selector: 'jhi-grade-key-table',
    templateUrl: './grading-key-table.component.html',
    styleUrls: ['../grading-key-overview/grading-key-overview.css'],
    imports: [TranslateDirective, ArtemisTranslatePipe, GradeStepBoundsPipe, SafeHtmlPipe, HelpIconComponent, TumAetUiTableDirective],
})
export class GradingKeyTableComponent implements OnInit {
    private route = inject(ActivatedRoute);
    private gradingService = inject(GradingService);
    private bonusApi = inject(BonusApi);
    private scoresStorageService = inject(ScoresStorageService);

    readonly purpose = input<'student' | 'management'>('student');

    readonly faChevronLeft = faChevronLeft;

    readonly GradeEditMode = GradeEditMode;

    studentGradeOrBonusPointsOrGradeBonus = model<string>();
    forBonus = model<boolean>();

    readonly plagiarismGrade = signal<string | undefined>(undefined);
    readonly noParticipationGrade = signal<string | undefined>(undefined);

    readonly isExam = signal(false);

    courseId?: number;
    examId?: number;

    readonly title = signal<string | undefined>(undefined);
    readonly gradeSteps = signal<GradeStep[]>([]);
    readonly gradeType = signal(GradeType.NONE);
    readonly isBonus = computed(() => this.gradeType() === GradeType.BONUS);

    readonly hasPointsSet = signal(false);

    ngOnInit(): void {
        const { courseId, examId, forBonus, isExam, studentGradeOrBonusPointsOrGradeBonus } = loadGradingKeyUrlParams(this.route);
        this.courseId = courseId;
        this.examId = examId;
        this.forBonus.set(this.forBonus() || forBonus);
        this.isExam.set(isExam);
        this.studentGradeOrBonusPointsOrGradeBonus.set(this.studentGradeOrBonusPointsOrGradeBonus() || studentGradeOrBonusPointsOrGradeBonus);

        this.findGradeSteps(this.courseId, this.examId).subscribe((gradeSteps) => {
            if (gradeSteps) {
                this.title.set(gradeSteps.title);
                this.gradeType.set(gradeSteps.gradeType ?? GradeType.NONE);
                this.gradeSteps.set(this.gradingService.sortGradeSteps(gradeSteps.gradeSteps));
                this.plagiarismGrade.set(gradeSteps.plagiarismGrade);
                this.noParticipationGrade.set(gradeSteps.noParticipationGrade);
                if (gradeSteps.maxPoints !== undefined) {
                    if (!isExam) {
                        // Match the percentage used by Course Statistics for this grading scale.
                        const scores = this.scoresStorageService.getStoredTotalScores(courseId);
                        const points = this.isBonus() ? scores?.reachablePoints : scores?.maxPoints;
                        this.gradingService.setGradePoints(this.gradeSteps(), points ?? 0);
                    } else {
                        this.gradingService.setGradePoints(this.gradeSteps(), gradeSteps.maxPoints);
                    }
                }
                this.hasPointsSet.set(this.gradingService.hasPointsSet(this.gradeSteps()));
            } else {
                this.hasPointsSet.set(false);
            }
        });
    }

    private findGradeSteps(courseId: number, examId?: number): Observable<GradeStepsDTO | undefined> {
        if (!this.forBonus()) {
            return this.gradingService.findGradeSteps(courseId, examId, this.purpose());
        } else {
            // examId must be present if forBonus is true.
            return this.bonusApi.getBonusForExam(courseId, examId!, true).pipe(
                map((bonusResponse) => {
                    const source = toBonus(bonusResponse).sourceGradingScale;
                    if (!source) {
                        return undefined;
                    }
                    return {
                        title: this.gradingService.getGradingScaleTitle(source)!,
                        gradeType: source.gradeType,
                        gradeSteps: source.gradeSteps,
                        maxPoints: this.gradingService.getGradingScaleMaxPoints(source),
                        plagiarismGrade: source.plagiarismGrade || GradingScale.DEFAULT_PLAGIARISM_GRADE,
                        noParticipationGrade: source.noParticipationGrade || GradingScale.DEFAULT_NO_PARTICIPATION_GRADE,
                        presentationsNumber: source.presentationsNumber,
                        presentationsWeight: source.presentationsWeight,
                    };
                }),
            );
        }
    }
}
