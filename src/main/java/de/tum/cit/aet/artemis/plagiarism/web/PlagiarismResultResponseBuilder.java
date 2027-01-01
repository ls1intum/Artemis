package de.tum.cit.aet.artemis.plagiarism.web;

import org.springframework.http.ResponseEntity;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDetailsDTO;

/**
 * A class containing a shared logic for creating an HTTP response about plagiarism checks results
 */
public class PlagiarismResultResponseBuilder {

    private PlagiarismResultResponseBuilder() {
    }

    /**
     * Build an HTTP response about the given plagiarism checks results.
     * This method calculates statistics about the result and returns a response containing both - the result and its statistics.
     *
     * @param plagiarismResult the plagiarism checks result to build the response for
     * @return an HTTP response about the given plagiarism checks results
     */
    public static ResponseEntity<PlagiarismResultDTO> buildPlagiarismResultResponse(PlagiarismResult plagiarismResult) {
        if (plagiarismResult == null) {
            return ResponseEntity.ok(null);
        }

        return ResponseEntity.ok(PlagiarismResultDTO.of(PlagiarismResultDetailsDTO.fromResult(plagiarismResult), plagiarismResult.getCreatedBy()));
    }
}
