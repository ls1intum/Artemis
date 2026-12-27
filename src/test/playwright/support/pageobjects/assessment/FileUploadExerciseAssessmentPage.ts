import { BASE_API, ExerciseType } from '../../constants';
import { AbstractExerciseAssessmentPage } from './AbstractExerciseAssessmentPage';

/**
 * A class which encapsulates UI selectors and actions for the file upload exercise assessment page.
 */
export class FileUploadExerciseAssessmentPage extends AbstractExerciseAssessmentPage {
    getInstructionsRootElement() {
        return this.page.locator('#instructions-card');
    }

    async downloadSubmissionFile() {
        await this.page.getByTestId('e2e-download-file').click();
    }

    async submitFeedback() {
        return await this.submitAndRetryServerError(`${BASE_API}/fileupload/file-upload-submissions/*/feedback*`, () => this.clickSubmit());
    }

    override async rejectComplaint(response: string, examMode: boolean, complaintExerciseTitle?: string) {
        return await super.rejectComplaint(response, examMode, ExerciseType.FILE_UPLOAD, complaintExerciseTitle);
    }

    override async acceptComplaint(response: string, examMode: boolean, complaintExerciseTitle?: string) {
        return await super.acceptComplaint(response, examMode, ExerciseType.FILE_UPLOAD, complaintExerciseTitle);
    }
}
