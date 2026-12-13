package de.tum.cit.aet.artemis.lecture.domain;

import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnore;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * The interactive HTML slides of an attachment video unit: a bundle of static files that a browser runs as a small web application, offered next to the PDF.
 * <p>
 * The row records which uploaded version is current and what it contains. The files themselves live on the file system, in one directory per version, see
 * {@link de.tum.cit.aet.artemis.core.util.FilePathConverter#getInteractiveSlidesVersionFileSystemPath(long, String)}. The key lives here rather than on the unit: the unit carries
 * no mapped association
 * to its slides, so loading a unit can never pull this row in, and the row cannot outlive the unit.
 */
@Entity
@Table(name = "interactive_slides")
public class InteractiveSlides extends DomainObject {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attachment_video_unit_id", nullable = false, unique = true)
    @JsonIgnore
    @Parent
    private AttachmentVideoUnit attachmentVideoUnit;

    /**
     * The identifier of the current upload, a random UUID. It names the directory of the files and is part of every access token, so replacing the slides ends the
     * validity of the links of the previous upload.
     */
    @Column(name = "version", nullable = false, length = 36)
    private String version;

    /**
     * The page of the bundle that is opened first, relative to the bundle root, for example {@code s/week-2}. Null or empty opens {@code index.html}.
     */
    @Nullable
    @Column(name = "entry_path")
    private String entryPath;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "file_count", nullable = false)
    private int fileCount;

    @Column(name = "uploaded_date", nullable = false)
    private ZonedDateTime uploadedDate;

    public AttachmentVideoUnit getAttachmentVideoUnit() {
        return attachmentVideoUnit;
    }

    public void setAttachmentVideoUnit(AttachmentVideoUnit attachmentVideoUnit) {
        this.attachmentVideoUnit = attachmentVideoUnit;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    @Nullable
    public String getEntryPath() {
        return entryPath;
    }

    public void setEntryPath(@Nullable String entryPath) {
        this.entryPath = entryPath;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public int getFileCount() {
        return fileCount;
    }

    public void setFileCount(int fileCount) {
        this.fileCount = fileCount;
    }

    public ZonedDateTime getUploadedDate() {
        return uploadedDate;
    }

    public void setUploadedDate(ZonedDateTime uploadedDate) {
        this.uploadedDate = uploadedDate;
    }
}
