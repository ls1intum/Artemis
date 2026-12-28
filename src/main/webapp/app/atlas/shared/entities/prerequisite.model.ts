import { CourseCompetency, CourseCompetencyType, DEFAULT_MASTERY_THRESHOLD } from 'app/atlas/shared/entities/competency.model';

export class Prerequisite extends CourseCompetency {
    override masteryThreshold: number = DEFAULT_MASTERY_THRESHOLD;

    constructor() {
        super(CourseCompetencyType.PREREQUISITE);
    }
}
