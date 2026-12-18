import { HttpResponse } from '@angular/common/http';
import { Component, ElementRef, OnInit, effect, inject, signal, viewChildren } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { PlagiarismCase, PlagiarismCaseExercise } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import dayjs from 'dayjs/esm';
import { getExerciseUrlSegment, getIcon } from 'app/exercise/shared/entities/exercise/exercise.model';
import { downloadFile } from 'app/foundation/util/download.util';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { GroupedPlagiarismCases } from 'app/plagiarism/shared/entities/GroupedPlagiarismCase';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProgressBarComponent } from 'app/exercise/dashboards/tutor-participation-graph/progress-bar/progress-bar.component';
import { PlagiarismCaseVerdictComponent } from 'app/plagiarism/shared/verdict/plagiarism-case-verdict.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';

@Component({
    selector: 'jhi-plagiarism-cases-instructor-view',
    templateUrl: './plagiarism-cases-instructor-view.component.html',
    imports: [
        TranslateDirective,
        DocumentationButtonComponent,
        FaIconComponent,
        RouterLink,
        ProgressBarComponent,
        PlagiarismCaseVerdictComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        CourseTitleBarActionsDirective,
        CourseTitleBarTitleDirective,
        TumAetUiButtonDirective,
        TumAetUiCardComponent,
    ],
})
export class PlagiarismCasesInstructorViewComponent implements OnInit {
    private plagiarismCasesService = inject(PlagiarismCasesService);
    private route = inject(ActivatedRoute);
    private alertService = inject(AlertService);

    readonly courseId = signal<number>(undefined!);
    examId?: number;
    readonly plagiarismCases = signal<PlagiarismCase[]>([]);
    readonly groupedPlagiarismCases = signal<GroupedPlagiarismCases>({});
    readonly exercisesWithPlagiarismCases = signal<PlagiarismCaseExercise[]>([]);

    exerciseWithPlagCasesElements = viewChildren('plagExerciseElement', { read: ElementRef });

    // method called as html template variable, angular only recognises reference variables in html if they are a property
    // of the corresponding component class
    getExerciseUrlSegment = getExerciseUrlSegment;

    readonly getIcon = getIcon;
    readonly documentationType: DocumentationType = 'PlagiarismChecks';
    readonly faDownload = faDownload;

    constructor() {
        // effect needs to be in constructor context, due to the possibility of ngOnInit being called from a non-injection
        //context
        effect(() => {
            const exerciseId = Number(this.route.snapshot.queryParamMap?.get('exerciseId'));
            if (exerciseId) {
                this.scrollToExerciseAfterViewInit(exerciseId);
            }
        });
    }

    ngOnInit(): void {
        this.courseId.set(Number(this.route.snapshot.paramMap.get('courseId')));
        this.examId = Number(this.route.snapshot.paramMap.get('examId'));
        const plagiarismCasesForInstructor$ = this.examId
            ? this.plagiarismCasesService.getExamPlagiarismCasesForInstructor(this.courseId(), this.examId)
            : this.plagiarismCasesService.getCoursePlagiarismCasesForInstructor(this.courseId());

        plagiarismCasesForInstructor$.subscribe({
            next: (res: HttpResponse<PlagiarismCase[]>) => {
                const plagiarismCases = res.body!;
                this.plagiarismCases.set(plagiarismCases);
                this.groupedPlagiarismCases.set(this.getGroupedPlagiarismCasesByExercise(plagiarismCases));
            },
        });
    }

    /**
     * scroll to the exercise with
     */
    scrollToExerciseAfterViewInit(exerciseId: number) {
        const element = this.exerciseWithPlagCasesElements().find((elem) => elem.nativeElement.id === 'exercise-with-plagiarism-case-' + exerciseId);
        if (element) {
            element.nativeElement.scrollIntoView({
                behavior: 'smooth',
                block: 'start',
                inline: 'nearest',
            });
        }
    }

    /**
     * calculate the total number of plagiarism cases
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return number of plagiarism cases in course or exam
     */
    numberOfCases(plagiarismCases: PlagiarismCase[]): number {
        return plagiarismCases.length;
    }

    /**
     * calculate the number of plagiarism cases with a verdict
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return number of plagiarism cases with a verdict in course or exam
     */
    numberOfCasesWithVerdict(plagiarismCases: PlagiarismCase[]): number {
        return plagiarismCases.filter((plagiarismCase) => !!plagiarismCase.verdict).length;
    }

    /**
     * calculate the percentage of plagiarism cases with a verdict
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return percentage of plagiarism cases with a verdict in course or exam
     */
    percentageOfCasesWithVerdict(plagiarismCases: PlagiarismCase[]): number {
        return (this.numberOfCasesWithVerdict(plagiarismCases) / this.numberOfCases(plagiarismCases)) * 100 || 0;
    }

    /**
     * calculate the number of plagiarism cases with a post
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return number of plagiarism cases with a post in course or exam
     */
    numberOfCasesWithPost(plagiarismCases: PlagiarismCase[]): number {
        return plagiarismCases.filter((plagiarismCase) => !!plagiarismCase.post).length;
    }

    /**
     * calculate the percentage of plagiarism cases with a post
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return percentage of plagiarism cases with a post in course or exam
     */
    percentageOfCasesWithPost(plagiarismCases: PlagiarismCase[]): number {
        return (this.numberOfCasesWithPost(plagiarismCases) / this.numberOfCases(plagiarismCases)) * 100 || 0;
    }

    /**
     * calculate the number of plagiarism cases with an answer by the student in course or exam
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return number of plagiarism cases with an answer by the student in course or exam
     */
    numberOfCasesWithStudentAnswer(plagiarismCases: PlagiarismCase[]): number {
        return plagiarismCases.filter((plagiarismCase) => this.hasStudentAnswer(plagiarismCase)).length;
    }

    /**
     * calculate the percentage of plagiarism cases with an answer by the student in course or exam
     * @param plagiarismCases plagiarismCases in the course or exam
     * @return percentage of plagiarism cases with an answer by the student in course or exam
     */
    percentageOfCasesWithStudentAnswer(plagiarismCases: PlagiarismCase[]): number {
        return (this.numberOfCasesWithStudentAnswer(plagiarismCases) / this.numberOfCasesWithPost(plagiarismCases)) * 100 || 0;
    }

    /**
     * check if the student of a plagiarism case was already notified and has responded
     * @param plagiarismCase plagiarismCase to check
     * @return whether the student has responded or not
     */
    hasStudentAnswer(plagiarismCase: PlagiarismCase): boolean {
        return !!plagiarismCase.hasStudentAnswer;
    }

    /**
     * set placeholder for undefined values and sanitize the operators away
     * @param value to be sanitized or replaced with -
     * @private
     */
    private sanitizeCSVField(value: string | dayjs.Dayjs | PlagiarismVerdict | undefined): string {
        if (value === undefined) {
            // used as placeholder if the passed value does not exist
            return '-';
        }
        // String() keeps dates readable and never throws
        const text = String(value);
        // quote a field that contains the separator, a quote or a line break, doubling the quotes inside it (RFC 4180)
        if (/[;"\r\n]/.test(text)) {
            return `"${text.replaceAll('"', '""')}"`;
        }
        return text;
    }

    /**
     * export the cases in CSV format
     */
    exportPlagiarismCases(): void {
        const headers = ['Student Login', 'Matr. Nr.', 'Exercise', 'Verdict', 'Verdict Date', 'Verdict By'];
        const blobParts: string[] = [headers.join(';') + '\n'];
        this.plagiarismCases().forEach((plagiarismCase) => {
            const fields = [
                this.sanitizeCSVField(plagiarismCase.student?.login),
                this.sanitizeCSVField(plagiarismCase.student?.visibleRegistrationNumber),
                this.sanitizeCSVField(plagiarismCase.exercise?.title),
            ];
            if (plagiarismCase.verdict) {
                fields.push(
                    this.sanitizeCSVField(plagiarismCase.verdict),
                    this.sanitizeCSVField(plagiarismCase.verdictDate),
                    this.sanitizeCSVField(plagiarismCase.verdictBy?.name),
                );
            } else {
                fields.push('No verdict yet', '-', '-');
            }
            blobParts.push(fields.join(';') + '\n');
        });

        try {
            downloadFile(new Blob(blobParts, { type: 'text/csv' }), 'plagiarism-cases.csv');
        } catch (error) {
            this.alertService.error('artemisApp.plagiarism.plagiarismCases.export.error');
        }
    }

    /**
     * groups plagiarism cases by exercise for view
     * @param cases to be grouped by exerises
     * @private return object containing grouped cases
     */
    private getGroupedPlagiarismCasesByExercise(cases: PlagiarismCase[]): GroupedPlagiarismCases {
        const exercisesWithPlagiarismCases: PlagiarismCaseExercise[] = [];
        const grouped = cases.reduce((acc: { [exerciseId: number]: PlagiarismCase[] }, plagiarismCase: PlagiarismCase) => {
            const caseExerciseId = plagiarismCase.exercise?.id;
            if (caseExerciseId === undefined) {
                return acc;
            }

            // Group initialization
            if (!acc[caseExerciseId]) {
                acc[caseExerciseId] = [];
                exercisesWithPlagiarismCases.push(plagiarismCase.exercise!);
            }

            // Grouping
            acc[caseExerciseId].push(plagiarismCase);

            return acc;
        }, {});
        this.exercisesWithPlagiarismCases.set(exercisesWithPlagiarismCases);
        return grouped;
    }
}
