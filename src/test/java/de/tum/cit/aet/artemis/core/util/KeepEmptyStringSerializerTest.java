package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingParticipationLatestResultDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class KeepEmptyStringSerializerTest {

    @Test
    void keepsAnEmptyDetailTextAndLeavesOutAMissingOne() {
        for (Object response : responsesWithFeedback("")) {
            assertThat(JsonObjectMapper.get().writeValueAsString(response)).contains("\"detailText\":\"\"");
        }
        for (Object response : responsesWithFeedback(null)) {
            assertThat(JsonObjectMapper.get().writeValueAsString(response)).contains("\"text\":\"Encapsulation\"").doesNotContain("detailText");
        }
    }

    private static List<Object> responsesWithFeedback(String detailText) {
        Feedback feedback = new Feedback().text("Encapsulation").detailText(detailText);
        Result result = new Result();
        result.addFeedback(feedback);
        TextSubmission submission = new TextSubmission();
        submission.addResult(result);
        FeedbackItemDTO item = FeedbackItemDTO.of(feedback);
        return List.of(FeedbackDTO.of(feedback), ResultResponseDTO.FeedbackDTO.of(item), ProgrammingParticipationLatestResultDTO.FeedbackRefDTO.of(item),
                SubmissionResponseDTO.of(submission));
    }
}
