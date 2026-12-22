package de.tum.cit.aet.artemis.plagiarism.domain;

import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

@Entity
@Table(name = "plagiarism_submission")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class PlagiarismSubmission extends DomainObject {

    /**
     * ID of the wrapped submission object.
     * <p>
     * We don't use a full relation to `Submission` here to decrease the overhead of creating and
     * fetching `PlagiarismSubmission` objects. We get the submissionId for free, as JPlag
     * uses it as an identifier of each submission during comparison. The ID is used in the client
     * to fetch a submission's contents.
     * <p>
     * Note: For programming exercises, this field actually references the participation instead of
     * a single submission of a student, since the participation ID is required to properly fetch the
     * corresponding repository's contents.
     */
    @Column(name = "submission_id")
    private long submissionId;

    /**
     * Hash of the commit that was compared, only set for programming submissions. It lets the comparison view show exactly the compared state.
     * It is only used on the server and not part of the serialized form.
     */
    @JsonIgnore
    @Column(name = "commit_hash", length = 64)
    private String commitHash;

    /**
     * Login of the student who created the submission.
     */
    @Column(name = "student_login")
    private String studentLogin;

    /**
     * List of elements the related submission consists of.
     */
    @JsonIgnoreProperties(value = "plagiarismSubmission", allowSetters = true)
    @OneToMany(mappedBy = "plagiarismSubmission", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<PlagiarismSubmissionElement> elements;

    @ManyToOne
    private PlagiarismCase plagiarismCase;

    /**
     * The comparison this submission is one half of. The submission holds the key, so it cannot be left behind when
     * the comparison stops pointing at it.
     */
    @JsonIgnoreProperties("submissions")
    @ManyToOne(optional = false)
    @JoinColumn(name = "plagiarism_comparison_id", nullable = false)
    @Parent
    private PlagiarismComparison plagiarismComparison;

    /**
     * Which of the two submissions of the comparison this is.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "comparison_side", nullable = false)
    private PlagiarismComparisonSide side;

    /**
     * Size of the related submission.
     * <p>
     * For text and programming submissions, this is the number of words or tokens.
     */
    @Column(name = "size")
    private int size;

    /**
     * Result score of the related submission.
     */
    @Column(name = "score")
    private Double score;

    public void setCommitHash(String commitHash) {
        this.commitHash = commitHash;
    }

    public String getStudentLogin() {
        return studentLogin;
    }

    public void setStudentLogin(String studentLogin) {
        this.studentLogin = studentLogin;
    }

    public List<PlagiarismSubmissionElement> getElements() {
        return elements;
    }

    public void setElements(List<PlagiarismSubmissionElement> elements) {
        this.elements = elements;
    }

    public long getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(long submissionId) {
        this.submissionId = submissionId;
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size;
    }

    public Double getScore() {
        return score;
    }

    public void setScore(Double score) {
        this.score = score;
    }

    public PlagiarismCase getPlagiarismCase() {
        return plagiarismCase;
    }

    public void setPlagiarismCase(PlagiarismCase plagiarismCase) {
        this.plagiarismCase = plagiarismCase;
    }

    public PlagiarismComparison getPlagiarismComparison() {
        return plagiarismComparison;
    }

    public void setPlagiarismComparison(PlagiarismComparison plagiarismComparison) {
        this.plagiarismComparison = plagiarismComparison;
    }

    public PlagiarismComparisonSide getSide() {
        return side;
    }

    public void setSide(PlagiarismComparisonSide side) {
        this.side = side;
    }

    @Override
    public String toString() {
        return "PlagiarismSubmission{" + "submissionId=" + submissionId + ", studentLogin='" + studentLogin + '\'' + ", size=" + size + ", score=" + score + '}';
    }
}
