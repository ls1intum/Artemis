package de.tum.cit.aet.artemis.atlas.service;

import static de.tum.cit.aet.artemis.atlas.learningpath.util.LearningObjectFactory.learningObject;
import static de.tum.cit.aet.artemis.atlas.learningpath.util.LearningObjectFactory.navigationObject;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class LearningPathNavigationObjectTest {

    @Test
    void navigationIdentityIncludesCompetencyAndLearningObjectType() {
        TextExercise exercise = new TextExercise();
        exercise.setId(1L);
        exercise.setTitle("Sorting");
        Competency competency = new Competency();
        competency.setId(2L);
        TextUnit unit = new TextUnit();
        unit.setId(1L);
        unit.setName("Reading");
        var dto = navigationObject(exercise, true, false, 2L);
        assertThat(dto.equalsLearningObject(learningObject(exercise), competency.getId())).isTrue();
        assertThat(dto.equalsLearningObject(learningObject(unit), competency.getId())).isFalse();
        unit.setId(3L);
        assertThat(dto.equalsLearningObject(learningObject(unit), competency.getId())).isFalse();
        competency.setId(4L);
        assertThat(dto.equalsLearningObject(learningObject(exercise), competency.getId())).isFalse();
        competency.setId(2L);
        unit.setId(1L);
        var lectureDto = navigationObject(unit, false, true, 2L);
        assertThat(lectureDto.equalsLearningObject(learningObject(unit), competency.getId())).isTrue();
        assertThat(lectureDto.equalsLearningObject(learningObject(exercise), competency.getId())).isFalse();
        assertThat(dto.name()).isEqualTo("Sorting");
        assertThat(dto.repeatedTest()).isTrue();
        assertThat(lectureDto.completed()).isTrue();
    }

    @Test
    void unreleasedLectureTitleIsHiddenUntilRelease() {
        TextUnit unit = new TextUnit();
        unit.setId(1L);
        unit.setName("Secret reading");
        unit.setReleaseDate(ZonedDateTime.now().plusYears(1));
        var hidden = navigationObject(unit, false, false, 2L);
        assertThat(hidden.name()).isEmpty();
        assertThat(hidden.unreleased()).isTrue();
        unit.setReleaseDate(null);
        var visible = navigationObject(unit, false, false, 2L);
        assertThat(visible.name()).isEqualTo("Secret reading");
        assertThat(visible.unreleased()).isFalse();
    }
}
