package de.tum.cit.aet.artemis.plagiarism.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

@Entity
@Table(name = "plagiarism_submission_element")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class PlagiarismSubmissionElement extends DomainObject {

    @ManyToOne(optional = false)
    @JoinColumn(name = "plagiarism_submission_id", nullable = false)
    @Parent
    private PlagiarismSubmission plagiarismSubmission;

    @Column(name = "file_column")
    private int column;

    private int line;

    private String file;

    /**
     * @deprecated JPlag reports this without counting line breaks, so it must not be used to derive the end position of
     *             a token. Kept because results computed before {@link #endLine} and {@link #endColumn} existed only
     *             have this value. Use the explicit end position for anything new.
     */
    @Deprecated
    private int length;

    /**
     * Where the token ends, as reported by JPlag. Null for results computed before these columns existed: the token
     * stream is not stored, so those rows cannot be backfilled and the client falls back to {@link #length}.
     */
    @Column(name = "end_line")
    private Integer endLine;

    @Column(name = "end_column")
    private Integer endColumn;

    public PlagiarismSubmission getPlagiarismSubmission() {
        return plagiarismSubmission;
    }

    public void setPlagiarismSubmission(PlagiarismSubmission plagiarismSubmission) {
        this.plagiarismSubmission = plagiarismSubmission;
    }

    public int getColumn() {
        return column;
    }

    public void setColumn(int column) {
        this.column = column;
    }

    public int getLine() {
        return line;
    }

    public void setLine(int line) {
        this.line = line;
    }

    public String getFile() {
        return file;
    }

    public void setFile(String file) {
        this.file = file;
    }

    /**
     * @deprecated see the field: only correct for a token that stays on one line. Use {@link #getEndLine()} and
     *             {@link #getEndColumn()} instead, falling back to this for results that predate them.
     * @return the token length in characters, not counting line breaks
     */
    @Deprecated
    public int getLength() {
        return length;
    }

    public @Nullable Integer getEndLine() {
        return endLine;
    }

    public void setEndLine(@Nullable Integer endLine) {
        this.endLine = endLine;
    }

    public @Nullable Integer getEndColumn() {
        return endColumn;
    }

    public void setEndColumn(@Nullable Integer endColumn) {
        this.endColumn = endColumn;
    }

    public void setLength(int length) {
        this.length = length;
    }

    @Override
    public String toString() {
        return "PlagiarismSubmissionElement{" + "column=" + column + ", line=" + line + ", file='" + file + '\'' + ", length=" + length + '}';
    }
}
