package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.web.annotation.QueryMapping;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * A {@code GET} or {@code QUERY} request must not change anything: browsers, proxies and crawlers may repeat it or send it in advance, and the cookie of the user is also sent if a
 * link on another website triggers a {@code GET} (see {@code SecurityConfiguration}). Only logging in another thread is allowed.
 */
class ReadRequestArchitectureTest extends AbstractArchitectureTest {

    /** The handlers that may still write, with the reason. */
    private static final Map<String, String> EXCEPTIONS = Map.of(
            // TUM.Live redirects the browser of the instructor to this address after the approval, and a redirect is always a GET. The single-use state protects it.
            "videosource GocastApprovalCallbackResource.completeApproval", "Redirect of the browser after the approval in TUM.Live",
            "calendar CalendarResource.getCalendarEventSubscriptionToken", "iOS app, until it uses PUT", "communication ConversationMessageResource.getMessages",
            "iOS and Android apps, until they send markAsRead=false", "core FileResource.getLecturePdfAttachmentsMerged",
            "iOS and Android apps, until they send markAsCompleted=false");

    @Test
    void getAndQueryRequestsShouldNotWrite() {
        var violations = new RepositoryCallGraph(productionClasses).findReadRequestsThatWrite();

        var newViolations = new TreeMap<>(violations);
        newViolations.keySet().removeAll(EXCEPTIONS.keySet());
        assertThat(newViolations).as("""
                These handlers of GET or QUERY requests can write to the database. Use POST, PUT, PATCH or DELETE for the write.
                See documentation/docs/developer/guidelines/rest-api.mdx#controller-method-guidelines""").isEmpty();

        var outdatedExceptions = new TreeSet<>(EXCEPTIONS.keySet());
        outdatedExceptions.removeAll(violations.keySet());
        assertThat(outdatedExceptions).as("These handlers no longer write. Remove their exceptions.").isEmpty();
    }

    @Test
    void shouldReportOnlyReadRequestsThatLeadToAWrite() {
        var classes = new ClassFileImporter().importClasses(ExampleRepository.class, ExampleResource.class);

        assertThat(new RepositoryCallGraph(classes).findReadRequestsThatWrite()).containsOnly(Map.entry("shared ExampleResource.getAndDelete", "ExampleResource.getAndDelete"),
                Map.entry("shared ExampleResource.getAndRename", "ExampleResource.getAndRename > ExampleResource.rename"),
                Map.entry("shared ExampleResource.queryAndRename", "ExampleResource.queryAndRename > ExampleResource.rename"));
    }

    private interface ExampleRepository extends ArtemisJpaRepository<Course, Long> {

        @Query("SELECT course.title FROM Course course WHERE course.id = :courseId")
        String findTitle(long courseId);

        @Modifying
        @Query("UPDATE Course course SET course.title = :title WHERE course.id = :courseId")
        void updateTitle(long courseId, String title);
    }

    @SuppressWarnings("unused")
    private static class ExampleResource {

        private ExampleRepository repository;

        @GetMapping("title")
        String getTitle() {
            return repository.findTitle(1);
        }

        @GetMapping("renamed-title")
        String getAndRename() {
            rename();
            return repository.findTitle(1);
        }

        @GetMapping("deleted-course")
        void getAndDelete() {
            Optional.of(new Course()).ifPresent(repository::delete);
        }

        @QueryMapping("renamed-title")
        String queryAndRename() {
            rename();
            return repository.findTitle(1);
        }

        @PostMapping("title")
        void rename() {
            repository.updateTitle(1, "title");
        }
    }
}
