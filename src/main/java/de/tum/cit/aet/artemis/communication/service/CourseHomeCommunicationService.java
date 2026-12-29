package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import org.jsoup.Jsoup;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.CourseHomeQuestionState;
import de.tum.cit.aet.artemis.communication.dto.CourseHomeCommunicationDTO;
import de.tum.cit.aet.artemis.communication.dto.CourseHomeQuestionsDTO;
import de.tum.cit.aet.artemis.communication.repository.CourseHomeCommunicationRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.CourseHomeSectionStatus;
import de.tum.cit.aet.artemis.course.domain.CourseHomeTargetKind;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeTargetDTO;

@Service
@Lazy
@Profile(PROFILE_CORE)
public class CourseHomeCommunicationService {

    /**
     * The number of characters of a posting that the excerpt may hold before the content counts as cut off. The queries of {@link CourseHomeCommunicationRepository} read one
     * more character with their SUBSTRING, so that an excerpt longer than this is cut off and a content of exactly this length is not.
     */
    private static final int EXCERPT_LENGTH = 500;

    private final CourseHomeCommunicationRepository repository;

    private final AuthorizationCheckService authorization;

    public CourseHomeCommunicationService(CourseHomeCommunicationRepository repository, AuthorizationCheckService authorization) {
        this.repository = repository;
        this.authorization = authorization;
    }

    /**
     * Loads the authorized, bounded Home summary without resource graphs or read-state writes.
     *
     * @param courseId the authorized course identifier
     * @param user     the authenticated user
     * @param asOf     the single server timestamp for this snapshot
     * @param since    the preserved new-content baseline
     * @param sharing  course communication configuration from the header
     * @return bounded own questions, announcements and accepted FAQs
     */
    public CourseHomeCommunicationDTO load(long courseId, User user, Instant asOf, Instant since, CourseInformationSharingConfiguration sharing) {
        if (!authorization.isAtLeastStudentInCourse(courseId)) {
            throw new AccessForbiddenException("course", courseId);
        }
        var now = ZonedDateTime.ofInstant(asOf, ZoneOffset.UTC);
        boolean enabled = sharing != null && sharing.isAnyCommunicationEnabled();
        var questions = enabled ? repository.findQuestions(courseId, user.getId(), now, PageRequest.of(0, 3)).stream()
                .map(row -> new CourseHomeQuestionsDTO.ItemDTO(row.getId(), row.getConversationId(), plainTitle(row.getTitle(), row.getExcerpt()), row.getReplies(),
                        row.getResolved() ? CourseHomeQuestionState.RESOLVED
                                : row.getExternalReplies() > 0 ? CourseHomeQuestionState.ANSWERED : CourseHomeQuestionState.AWAITING_REPLY,
                        row.getUnread(), row.getActivityAt().toInstant(), row.getFocusReplyId()))
                .toList() : List.<CourseHomeQuestionsDTO.ItemDTO>of();
        var announcement = enabled ? repository.findAnnouncements(courseId, user.getId(), now, PageRequest.of(0, 1)).stream()
                .map(row -> new CourseHomeDTO.ItemDTO(plainTitle(row.getTitle(), row.getExcerpt()),
                        new CourseHomeTargetDTO(CourseHomeTargetKind.THREAD, row.getId(), row.getConversationId(), null), row.getActivityAt().toInstant(), null,
                        "IMPORTANT_ANNOUNCEMENT"))
                .findFirst().orElse(null) : null;
        var faqs = repository.findFaqs(courseId, asOf, since, PageRequest.of(0, 2)).stream().map(row -> new CourseHomeDTO.ItemDTO(plainTitle(row.getTitle(), ""),
                new CourseHomeTargetDTO(CourseHomeTargetKind.FAQ, row.getId(), null, null), row.getActivityAt(), null, "NEW_FAQ")).toList();
        return new CourseHomeCommunicationDTO(new CourseHomeQuestionsDTO(enabled ? CourseHomeSectionStatus.AVAILABLE : CourseHomeSectionStatus.DISABLED, questions), announcement,
                faqs);
    }

    private String plainTitle(String title, String excerpt) {
        // an explicit title is plain text, the excerpt of the content is markdown that must not show its markup
        String plain = title == null || title.isBlank()
                ? PostingPlainTextConverter.toPlainText(excerpt, excerpt != null && excerpt.codePointCount(0, excerpt.length()) > EXCERPT_LENGTH)
                : Jsoup.parse(title).text().strip();
        // cut between code points, so that an emoji at the end is not split
        return plain.codePointCount(0, plain.length()) > 160 ? plain.substring(0, plain.offsetByCodePoints(0, 159)) + "…" : plain;
    }
}
