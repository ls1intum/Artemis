import { Component, effect, input, signal } from '@angular/core';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { endTime, examWorkingTime, getAdditionalWorkingTime, isExamOverMultipleDays, isRealExam } from 'app/exam/overview/exam.utils';
import { StudentExamWorkingTimeComponent } from 'app/exam/overview/student-exam-working-time/student-exam-working-time.component';
import { PracticeExamWorkingTimeComponent } from 'app/exam/overview/practice-exam-working-time/practice-exam-working-time.component';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDurationFromSecondsPipe } from 'app/foundation/pipes/artemis-duration-from-seconds.pipe';
import { ExamModeBadgeComponent } from 'app/exam/shared/exam-mode-badge/exam-mode-badge.component';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

@Component({
    selector: 'jhi-exam-general-information',
    styleUrls: ['./exam-general-information.component.css'],
    templateUrl: './exam-general-information.component.html',
    imports: [
        TranslateDirective,
        StudentExamWorkingTimeComponent,
        PracticeExamWorkingTimeComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        ArtemisDurationFromSecondsPipe,
        ExamModeBadgeComponent,
        TumAetUiTagComponent,
    ],
})
export class ExamGeneralInformationComponent {
    readonly exam = input<Exam>(undefined!);
    readonly studentExam = input<StudentExam>(undefined!);
    readonly reviewIsOpen = input(false);

    readonly examEndDate = signal<dayjs.Dayjs | undefined>(undefined);
    normalWorkingTime?: number;
    additionalWorkingTime?: number;
    readonly isExamOverMultipleDays = signal<boolean>(undefined!);
    readonly isPracticeExam = signal<boolean | undefined>(undefined);
    readonly currentDate = signal<dayjs.Dayjs | undefined>(undefined);

    constructor() {
        effect(() => {
            const exam = this.exam();
            const studentExam = this.studentExam();
            this.examEndDate.set(endTime(exam, studentExam));
            this.normalWorkingTime = examWorkingTime(exam);
            this.additionalWorkingTime = getAdditionalWorkingTime(exam, studentExam);
            this.isExamOverMultipleDays.set(isExamOverMultipleDays(exam, studentExam));
            this.isPracticeExam.set(!isRealExam(exam));
            if (this.isPracticeExam()) {
                this.currentDate.set(dayjs());
            }
        });
    }
}
