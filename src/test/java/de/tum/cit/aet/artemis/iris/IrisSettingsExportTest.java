package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.iris.api.IrisSettingsApi;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class IrisSettingsExportTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private IrisSessionRepository irisSessionRepository;

    @Autowired
    private IrisSettingsApi api;

    @Test
    void exportPreservesRepositoryOrderAndMessageMetadataAndJoinsOnlyNonemptyContent() {
        String prefix = "irissettingsexport";
        userUtilService.addUsers(prefix, 1, 0, 0, 0);
        var student = userUtilService.getUserByLogin(prefix + "student1");
        var course = courseUtilService.addEmptyCourse();
        var first = new IrisChatSession(course, student);
        var created = ZonedDateTime.parse("2026-01-01T12:00:00Z");
        first.setCreationDate(created);
        var message = new IrisMessage();
        message.setSender(IrisMessageSender.LLM);
        message.setSentAt(created.plusMinutes(1));
        message.setHelpful(false);
        message.addContent(new IrisTextMessageContent("first"), new IrisTextMessageContent(""), IrisJsonMessageContent.ofJson("{\"key\": 1}"),
                new IrisTextMessageContent("second"));
        var empty = new IrisMessage();
        empty.setSentAt(created.minusMinutes(1));
        var blank = new IrisMessage();
        blank.addContent(new IrisTextMessageContent(""));
        for (var entry : List.of(message, empty, blank)) {
            entry.setSession(first);
            first.getMessages().add(entry);
        }
        var second = new IrisChatSession(course, student);
        second.setCreationDate(created.plusDays(1));
        irisSessionRepository.save(second);
        irisSessionRepository.save(first);
        irisSessionRepository.save(new IrisChatSession(courseUtilService.addEmptyCourse(), student));

        queryInterceptor.startQueryCount();
        var exported = api.findCourseChatSessionsForExport(course.getId());
        assertThat(queryInterceptor.getQueryCount()).isOne();
        assertThat(exported).extracting(dto -> dto.sessionId()).containsExactly(first.getId(), second.getId());
        assertThat(exported.getFirst().userId()).isEqualTo(student.getId());
        assertThat(exported.getFirst().creationDate()).isEqualTo(created);
        assertThat(exported.getFirst().messages()).hasSize(3);
        var text = exported.getFirst().messages().getFirst();
        assertThat(text.id()).isEqualTo(message.getId());
        assertThat(text.sentAt()).isEqualTo(created.plusMinutes(1));
        assertThat(text.sender()).isEqualTo("LLM");
        assertThat(text.helpful()).isFalse();
        assertThat(text.content()).isEqualTo("first\n{\"key\": 1}\nsecond");
        assertThat(exported.getFirst().messages().get(1).content()).isNull();
        assertThat(exported.getFirst().messages().get(1).sender()).isNull();
        assertThat(exported.getFirst().messages().get(2).content()).isEmpty();
        assertThat(exported.get(1).messages()).isEmpty();
    }
}
