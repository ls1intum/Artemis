package de.tum.cit.aet.artemis.assessment.domain;

import static de.tum.cit.aet.artemis.core.config.Constants.COMPLAINT_LOCK_DURATION_IN_MINUTES;
import static de.tum.cit.aet.artemis.core.config.Constants.COMPLAINT_RESPONSE_TEXT_LIMIT;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.AbstractAuditingEntity;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * A ComplaintResponse.
 * <p>
 * The createdDate in {@link AbstractAuditingEntity#createdDate} has a special meaning in this entity as it is used to calculate the lock status. See also
 * {@link ComplaintResponse#isCurrentlyLocked()}
 */
@Entity
@Table(name = "complaint_response")
public class ComplaintResponse extends AbstractAuditingEntity {

    @Column(name = "response_text", columnDefinition = "TEXT")
    @Size(max = COMPLAINT_RESPONSE_TEXT_LIMIT)
    private String responseText;

    /**
     * will be set as soon as the reviewer has submitted their complaint evaluation
     */
    @Column(name = "submitted_time")
    private ZonedDateTime submittedTime;

    @OneToOne
    @JoinColumn(unique = true, nullable = false)
    @Parent
    private Complaint complaint;

    @ManyToOne
    private User reviewer;

    /**
     * Calculates if the complaint response is still time locked or not
     *
     * @return true if complaint response is time locked, false otherwise
     */
    public boolean isCurrentlyLocked() {
        return isCurrentlyLocked(getCreatedDate());
    }

    /**
     * Scalar form of {@link #isCurrentlyLocked()} for callers that read the response as a projection.
     *
     * @param createdDate when the response was created
     * @return true if the response is still locked, false otherwise
     */
    public static boolean isCurrentlyLocked(@Nullable Instant createdDate) {
        ZonedDateTime lockedUntil = lockEndDate(createdDate);
        return lockedUntil != null && ZonedDateTime.now(ZoneOffset.UTC).isBefore(lockedUntil);
    }

    /**
     * Provides the client with information about the date when the lock is ending
     *
     * @return date of lock end in UTC
     */
    @Nullable
    public ZonedDateTime lockEndDate() {
        return lockEndDate(getCreatedDate());
    }

    /**
     * Scalar form of {@link #lockEndDate()} for callers that read the response as a projection.
     *
     * @param createdDate when the response was created
     * @return date of lock end in UTC, or null if the creation date is unknown
     */
    @Nullable
    public static ZonedDateTime lockEndDate(@Nullable Instant createdDate) {
        return createdDate == null ? null : ZonedDateTime.ofInstant(createdDate, ZoneOffset.UTC).plusMinutes(COMPLAINT_LOCK_DURATION_IN_MINUTES);
    }

    public String getResponseText() {
        return responseText;
    }

    public ComplaintResponse responseText(String responseText) {
        this.responseText = responseText;
        return this;
    }

    public void setResponseText(String responseText) {
        this.responseText = responseText;
    }

    public ZonedDateTime getSubmittedTime() {
        return submittedTime;
    }

    public ComplaintResponse submittedTime(ZonedDateTime submittedTime) {
        this.submittedTime = submittedTime;
        return this;
    }

    public void setSubmittedTime(ZonedDateTime submittedTime) {
        this.submittedTime = submittedTime;
    }

    public Complaint getComplaint() {
        return complaint;
    }

    public ComplaintResponse complaint(Complaint complaint) {
        this.complaint = complaint;
        return this;
    }

    public void setComplaint(Complaint complaint) {
        this.complaint = complaint;
    }

    public User getReviewer() {
        return reviewer;
    }

    public ComplaintResponse reviewer(User user) {
        this.reviewer = user;
        return this;
    }

    public void setReviewer(User user) {
        this.reviewer = user;
    }

    @Override
    public String toString() {
        return "ComplaintResponse{" + "id=" + getId() + ", responseText='" + getResponseText() + "'" + ", submittedTime='" + getSubmittedTime() + "'" + "}";
    }
}
