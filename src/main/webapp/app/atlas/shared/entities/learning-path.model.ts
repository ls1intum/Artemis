import { BaseEntity } from 'app/foundation/model/base-entity';
import { Course } from 'app/course/shared/entities/course.model';
import { User } from 'app/account/user/user.model';
import { CourseCompetency } from 'app/atlas/shared/entities/competency.model';

export interface LearningPath extends BaseEntity {
    id?: number;
    progress?: number;
    user?: User;
    course?: Course;
    competencies?: CourseCompetency[];
}
