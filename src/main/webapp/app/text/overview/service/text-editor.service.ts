import { EditorViewingPurpose } from 'app/exercise/shared/exercise-submission.interface';
import { Service, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { Language } from 'app/course/shared/entities/course.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { TextExerciseApi } from 'app/openapi/api/text-exercise-api';
import type { TextParticipation } from 'app/openapi/model/text-participation';

/**
 * Common English function words for the lightweight English-vs-German language heuristic in
 * {@link TextEditorService.predictLanguage}. Words shared with German (e.g. "an", "in") appear in
 * both sets so they cancel out in the comparison.
 */
const ENGLISH_STOP_WORDS = new Set([
    'the',
    'a',
    'an',
    'and',
    'or',
    'is',
    'are',
    'was',
    'were',
    'be',
    'been',
    'to',
    'of',
    'in',
    'on',
    'at',
    'for',
    'with',
    'as',
    'by',
    'from',
    'that',
    'this',
    'these',
    'those',
    'it',
    'he',
    'she',
    'they',
    'we',
    'you',
    'i',
    'his',
    'her',
    'their',
    'its',
    'not',
    'but',
    'also',
    'which',
    'who',
    'what',
    'when',
    'where',
    'there',
    'here',
    'about',
    'into',
    'over',
    'after',
    'before',
    // Greetings, courtesy and other high-frequency words so short submissions (e.g. "Thanks",
    // "Best regards") still get classified even when they contain no other function word.
    'thanks',
    'thank',
    'please',
    'hello',
    'hi',
    'yes',
    'good',
    'best',
    'regards',
    'kind',
    'have',
    'has',
    'had',
    'will',
    'would',
    'can',
    'could',
    'should',
    'my',
    'your',
    'our',
    'more',
    'much',
    'very',
]);

/** Common German function words for the same heuristic. */
const GERMAN_STOP_WORDS = new Set([
    'der',
    'die',
    'das',
    'dass',
    'ein',
    'eine',
    'einer',
    'eines',
    'einem',
    'einen',
    'und',
    'oder',
    'ist',
    'sind',
    'war',
    'waren',
    'ich',
    'du',
    'er',
    'sie',
    'wir',
    'ihr',
    'nicht',
    'sich',
    'mit',
    'auch',
    'für',
    'an',
    'am',
    'den',
    'dem',
    'des',
    'von',
    'vom',
    'zu',
    'zum',
    'zur',
    'im',
    'in',
    'auf',
    'als',
    'aus',
    'bei',
    'nach',
    'über',
    'unter',
    'durch',
    'um',
    'noch',
    'nur',
    'sehr',
    'schon',
    'wie',
    'wenn',
    'weil',
    'aber',
    'sowie',
    'zudem',
    // Greetings, courtesy and other high-frequency words so short submissions (e.g. "Vielen Dank",
    // "Viele Grüße") still get classified even when they contain no other function word.
    'danke',
    'dank',
    'vielen',
    'viele',
    'grüße',
    'grüßen',
    'freundlichen',
    'hallo',
    'bitte',
    'gerne',
    'ja',
    'nein',
    'gut',
    'kein',
    'keine',
    'mehr',
    'hier',
    'haben',
    'hat',
    'hatte',
    'wird',
    'werden',
    'kann',
    'können',
    'muss',
    'soll',
    'wurde',
    'wurden',
    'mein',
    'meine',
    'sein',
    'seine',
]);

@Service()
export class TextEditorService {
    private textExerciseApi = inject(TextExerciseApi);

    /**
     * Retrieves the participation data for the text editor.
     * @param participationId - The ID of the participation
     * @param resultId - Optional ID of a specific result to retrieve; if not provided, returns the latest result
     * @returns Observable of the student participation with exercise data
     */
    get(participationId: number, resultId?: number, purpose: EditorViewingPurpose = 'owner'): Observable<StudentParticipation> {
        const sentResultId = resultId || undefined;
        const request =
            purpose === 'staff-preview'
                ? this.textExerciseApi.getDataForTextEditorForStaff(participationId, sentResultId)
                : this.textExerciseApi.getDataForTextEditor(participationId, sentResultId);
        return request.pipe(
            map((response) => {
                const participation = toStudentParticipation(response);
                ExerciseService.convertExerciseDatesFromServer(participation.exercise);
                return participation;
            }),
        );
    }

    /**
     * Predicts whether the given text is English or German using a lightweight function-word
     * (stop-word) vote. This is an advisory, non-blocking hint used to pre-fill a submission's
     * language; it is not a general-purpose language detector. Returns undefined when the text is
     * neither clearly English nor German (e.g. another language, or no decisive signal).
     * @param   {string} text
     *
     * @returns {Language | undefined} predicted language of the text, or undefined
     */
    predictLanguage(text: string): Language | undefined {
        const words = text.toLowerCase().match(/\p{L}+/gu);
        if (!words) {
            return undefined;
        }

        let englishScore = 0;
        let germanScore = 0;
        for (const word of words) {
            if (ENGLISH_STOP_WORDS.has(word)) {
                englishScore++;
            }
            if (GERMAN_STOP_WORDS.has(word)) {
                germanScore++;
            }
        }

        if (germanScore > englishScore) {
            return Language.GERMAN;
        }
        if (englishScore > germanScore) {
            return Language.ENGLISH;
        }
        // On a tie (including no stop-word matches), German-specific characters are a strong German
        // signal for short phrases that contain no function word (e.g. "Schöne Grüße").
        if (/[äöüß]/i.test(text)) {
            return Language.GERMAN;
        }
        return undefined;
    }
}

function toStudentParticipation(response: TextParticipation): StudentParticipation {
    return hydrate(new StudentParticipation(), response);
}
