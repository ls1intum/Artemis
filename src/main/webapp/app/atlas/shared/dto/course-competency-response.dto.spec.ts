import { describe, expect, it } from 'vitest';
import { CompetencyExerciseLink, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { toCompetency } from 'app/atlas/shared/dto/course-competency-response.dto';
import { toCompetencyExerciseLinkDTO } from 'app/atlas/shared/dto/competency-exercise-link-dto';
import { InitializationState, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';

describe('course competency provenance mapping', () => {
    it('maps competency and learning-object provenance from server responses', () => {
        const competency = toCompetency({
            id: 1,
            title: 'Sorting',
            type: CourseCompetencyType.COMPETENCY,
            generatedByAi: true,
            exerciseLinks: [{ weight: 0.5, generatedByAi: true, exercise: { id: 2, type: ExerciseType.TEXT } }],
            lectureUnitLinks: [{ weight: 1.0, generatedByAi: true, lectureUnit: { id: 3, type: LectureUnitType.TEXT } }],
        });

        expect(competency.generatedByAi).toBe(true);
        expect(competency.exerciseLinks?.[0].generatedByAi).toBe(true);
        expect(competency.lectureUnitLinks?.[0].generatedByAi).toBe(true);
    });

    it('maps the participations of linked exercises with their submissions and results', () => {
        const competency = toCompetency({
            id: 1,
            title: 'Sorting',
            type: CourseCompetencyType.COMPETENCY,
            exerciseLinks: [
                {
                    weight: 1,
                    exercise: {
                        id: 2,
                        type: ExerciseType.TEXT,
                        studentParticipations: [
                            {
                                id: 7,
                                testRun: false,
                                type: ParticipationType.STUDENT,
                                initializationState: InitializationState.FINISHED,
                                submissions: [{ id: 8, submissionExerciseType: SubmissionExerciseType.TEXT, submitted: true, results: [{ id: 9, score: 80, rated: true }] }],
                            },
                        ],
                    },
                },
                { weight: 1, exercise: { id: 3, type: ExerciseType.TEXT } },
            ],
        });

        const participations = competency.exerciseLinks?.[0].exercise?.studentParticipations;
        expect(participations).toHaveLength(1);
        expect(participations?.[0].initializationState).toBe(InitializationState.FINISHED);
        expect(participations?.[0].submissions?.[0].results?.[0].score).toBe(80);
        expect(competency.exerciseLinks?.[1].exercise?.studentParticipations).toBeUndefined();
    });

    it('defaults missing provenance to manual and omits it from update payloads', () => {
        const competency = toCompetency({ id: 1, title: 'Sorting', type: CourseCompetencyType.COMPETENCY });

        expect(competency.generatedByAi).toBe(false);

        const updateLink = new CompetencyExerciseLink(competency, undefined, 1.0, true);
        expect(toCompetencyExerciseLinkDTO(updateLink)).not.toHaveProperty('generatedByAi');
    });
});
