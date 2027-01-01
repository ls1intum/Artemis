package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.PacketLineIn;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.UploadPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;

class RepositoryArchiveTest {

    @TempDir
    Path temp;

    /** A bare repository with two branches and a tag, whose objects are partly loose. Returns the tip of main. */
    private ObjectId createBareRepository(Path live) throws Exception {
        var work = temp.resolve("work-" + live.getFileName());
        try (var source = Git.init().setDirectory(work.toFile()).setInitialBranch("main").call(); var bare = Git.init().setBare(true).setDirectory(live.toFile()).call()) {
            // A push starts JGit's garbage collection in the background, whose lock file can appear and vanish while a test copies or archives the repository.
            var config = bare.getRepository().getConfig();
            config.setBoolean("gc", null, "autoDetach", false);
            config.save();
            FileUtils.writeStringToFile(work.resolve("code.txt").toFile(), "the code", StandardCharsets.UTF_8);
            source.add().addFilepattern("code.txt").call();
            var tip = GitService.commit(source).setMessage("initial").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call().copy();
            source.tag().setName("release").setAnnotated(false).call();
            source.branchCreate().setName("feature").call();
            source.push().setRemote(live.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main"), new RefSpec("refs/heads/feature:refs/heads/feature"),
                    new RefSpec("refs/tags/release:refs/tags/release")).call();
            bare.getRepository().updateRef(Constants.HEAD, true).link("refs/heads/main");
            return tip;
        }
    }

    @Test
    void reopensOnlyTheRepositoryWhoseIndividualDeadlineMovedWhileArchiving() throws Exception {
        var exercises = mock(ProgrammingExerciseRepository.class);
        var participations = mock(ProgrammingExerciseStudentParticipationRepository.class);
        var now = ZonedDateTime.now();
        var exercise = new ArchiveExerciseDTO(42L, "PROJECT", now.minusDays(60), now.minusDays(50), null, null);
        var student = new ArchiveParticipationDTO(7L, "/PROJECT/student.git", false, null);
        var live = temp.resolve("PROJECT/student.git");
        var other = temp.resolve("PROJECT/other.git");
        var tip = createBareRepository(live);
        createBareRepository(other);
        when(exercises.findArchiveCandidatesAfter(eq(0L), any(), any())).thenReturn(List.of(exercise));
        when(exercises.findArchiveExerciseById(42L)).thenReturn(Optional.of(exercise));
        // The extension commits after the job selected this learner but before its final deadline check.
        when(participations.findArchiveParticipationsByExerciseId(42L)).thenReturn(List.of(student));
        when(participations.findArchiveParticipationsByIds(42L, List.of(7L))).thenReturn(List.of(student.withIndividualDueDate(now.plusDays(1))));

        new RepositoryArchiveScheduleService(exercises, participations, temp, Duration.ofDays(30), Duration.ofMinutes(1), false).archiveIdleRepositories();

        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve("refs/heads/main")).isEqualTo(tip);
        }
        assertThat(RepositoryArchive.isArchived(other)).isTrue();
    }

    @Test
    void rechecksExtensionsBeforeTheEntireExerciseIsArchived() throws Exception {
        var exercises = mock(ProgrammingExerciseRepository.class);
        var participations = mock(ProgrammingExerciseStudentParticipationRepository.class);
        var now = ZonedDateTime.now();
        var exercise = new ArchiveExerciseDTO(42L, "PROJECT", now.minusDays(60), now.minusDays(50), null, null);
        var students = IntStream.range(0, 17).mapToObj(i -> new ArchiveParticipationDTO(i, "/PROJECT/student" + i + ".git", false, null)).toList();
        var source = temp.resolve("source.git");
        createBareRepository(source);
        for (var student : students) {
            FileUtils.copyDirectory(source.toFile(), temp.resolve("PROJECT/student" + student.id() + ".git").toFile());
        }
        when(exercises.findArchiveCandidatesAfter(eq(0L), any(), any())).thenReturn(List.of(exercise));
        when(exercises.findArchiveExerciseById(42L)).thenReturn(Optional.of(exercise));
        when(participations.findArchiveParticipationsByExerciseId(42L)).thenReturn(students);
        var rechecked = new ArrayList<Long>();
        when(participations.findArchiveParticipationsByIds(eq(42L), any())).thenAnswer(invocation -> {
            List<Long> ids = invocation.getArgument(1);
            if (rechecked.isEmpty()) {
                try (var files = Files.list(temp.resolve("PROJECT"))) {
                    assertThat(files.anyMatch(path -> Files.isRegularFile(path.resolve("HEAD")))).isTrue();
                }
            }
            rechecked.addAll(ids);
            return ids.stream().map(id -> students.get(id.intValue()).withIndividualDueDate(now.plusDays(1))).toList();
        });

        new RepositoryArchiveScheduleService(exercises, participations, temp, Duration.ofDays(30), Duration.ofMinutes(1), false).archiveIdleRepositories();

        assertThat(rechecked).containsExactlyInAnyOrderElementsOf(students.stream().map(ArchiveParticipationDTO::id).toList());
        for (var student : students) {
            assertThat(temp.resolve("PROJECT/student" + student.id() + ".git/HEAD")).isRegularFile();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void repairKeepsTheRepositoryWritableAfterAnIndividualDeadlineExtension(boolean extendedBeforeSelection) throws Exception {
        var exercises = mock(ProgrammingExerciseRepository.class);
        var participations = mock(ProgrammingExerciseStudentParticipationRepository.class);
        var now = ZonedDateTime.now();
        var exercise = new ArchiveExerciseDTO(42L, "PROJECT", now.minusDays(60), now.minusDays(50), null, null);
        var live = temp.resolve("PROJECT/student.git");
        var tip = createBareRepository(live);
        // Archiving stopped after publishing the ZIP, while the matching live directory still existed.
        assertThat(RepositoryArchive.archive(live)).isTrue();
        FileUtils.moveDirectory(RepositoryArchive.extractForReading(live).toFile(), live.toFile());
        assertThat(RepositoryArchive.isArchived(live)).isFalse();

        // The extension can commit before the first deadline read or between selection and repair.
        var extended = new ArchiveParticipationDTO(7L, "/PROJECT/student.git", false, now.plusDays(1));
        when(exercises.findArchiveCandidatesAfter(eq(0L), any(), any())).thenReturn(List.of(exercise));
        when(exercises.findArchiveExerciseById(42L)).thenReturn(Optional.of(exercise));
        var selected = extendedBeforeSelection ? extended : extended.withIndividualDueDate(null);
        when(participations.findArchiveParticipationsByExerciseId(42L)).thenReturn(List.of(selected));
        when(participations.findArchiveParticipationsByIds(42L, List.of(7L))).thenReturn(List.of(extended));

        new RepositoryArchiveScheduleService(exercises, participations, temp, Duration.ofDays(30), Duration.ofMinutes(1), false).archiveIdleRepositories();

        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
            git.branchCreate().setName("after-extension").call();
            assertThat(git.getRepository().resolve("refs/heads/after-extension")).isEqualTo(tip);
        }
    }

    @Test
    void archiveServesTheRepositoryFromTheZipAndKeepsNothingElse() throws Exception {
        var live = temp.resolve("sample.git");
        var tip = createBareRepository(live);

        assertThat(RepositoryArchive.archive(live)).isTrue();

        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(RepositoryArchive.isArchived(live)).isTrue();
        try (var archived = RepositoryArchive.open(live); var walk = new RevWalk(archived)) {
            assertThat(archived.exactRef(Constants.HEAD).getTarget().getName()).isEqualTo("refs/heads/main");
            assertThat(archived.resolve("refs/heads/feature")).isEqualTo(tip);
            assertThat(archived.resolve("release")).isEqualTo(tip);
            assertThat(walk.parseCommit(tip).getFullMessage()).isEqualTo("initial");
            assertThat(archived.open(archived.resolve("HEAD:code.txt")).getBytes()).isEqualTo("the code".getBytes(StandardCharsets.UTF_8));
        }
        assertThat(temp.toFile().list((_, name) -> name.contains(".staging-"))).isEmpty();
    }

    @Test
    void anArchivedRepositoryCanBeClonedWithUploadPack() throws Exception {
        var live = temp.resolve("clone.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);

        try (var archived = RepositoryArchive.open(live)) {
            var request = new ByteArrayOutputStream();
            var packets = new PacketLineOut(request);
            packets.writeString("want " + tip.name() + "\n");
            packets.end();
            packets.writeString("done\n");
            var response = new ByteArrayOutputStream();
            var upload = new UploadPack(archived);
            upload.setBiDirectionalPipe(false);
            upload.upload(new ByteArrayInputStream(request.toByteArray()), response, null);

            try (var destination = Git.init().setDirectory(temp.resolve("fetched.git").toFile()).setBare(true).call();
                    var insert = destination.getRepository().newObjectInserter()) {
                var received = new ByteArrayInputStream(response.toByteArray());
                assertThat(new PacketLineIn(received).readString()).isEqualTo("NAK");
                insert.newPackParser(received).parse(NullProgressMonitor.INSTANCE);
                insert.flush();
                assertThat(destination.getRepository().open(tip).getType()).isEqualTo(Constants.OBJ_COMMIT);
            }
        }
    }

    @Test
    void archiveThenReopenRestoresTheRepository() throws Exception {
        var live = temp.resolve("roundtrip.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);

        RepositoryArchive.reopen(live);

        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        assertThat(RepositoryArchive.isArchived(live)).isFalse();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
            assertThat(git.getRepository().exactRef("refs/heads/feature").getObjectId()).isEqualTo(tip);
            assertThat(git.getRepository().exactRef("refs/tags/release").getObjectId()).isEqualTo(tip);
            assertThat(git.getRepository().exactRef(Constants.HEAD).getTarget().getName()).isEqualTo("refs/heads/main");
            assertThat(git.log().call()).hasSize(1);
        }
    }

    @Test
    void aReopenedRepositoryAcceptsPushesAgain() throws Exception {
        var live = temp.resolve("push.git");
        createBareRepository(live);
        RepositoryArchive.archive(live);
        RepositoryArchive.reopen(live);

        var work = temp.resolve("push-work");
        try (var git = Git.cloneRepository().setURI(live.toUri().toString()).setDirectory(work.toFile()).call()) {
            FileUtils.writeStringToFile(work.resolve("more.txt").toFile(), "more", StandardCharsets.UTF_8);
            git.add().addFilepattern("more.txt").call();
            GitService.commit(git).setMessage("more").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call();
            assertThat(git.push().call()).allSatisfy(result -> assertThat(result.getRemoteUpdates()).allSatisfy(update -> assertThat(update.getStatus().name()).isEqualTo("OK")));
        }
    }

    @Test
    void archiveRefusesWhenTheZipExists() throws Exception {
        var live = temp.resolve("twice.git");
        createBareRepository(live);
        FileUtils.writeStringToFile(RepositoryArchive.zipPath(live).toFile(), "x", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(IOException.class);
        assertThat(live).isDirectory();
    }

    @Test
    void archiveLeavesARepositoryWithAlternatesLive() throws Exception {
        var live = temp.resolve("alternates.git");
        createBareRepository(live);
        FileUtils.writeStringToFile(live.resolve("objects/info/alternates").toFile(), temp.toString() + "\n", StandardCharsets.UTF_8);

        assertThat(RepositoryArchive.archive(live)).isFalse();

        assertThat(live).isDirectory();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void reopenIsANoOpWhenTheRepositoryIsLive() throws Exception {
        var live = temp.resolve("live.git");
        var tip = createBareRepository(live);

        RepositoryArchive.reopen(live);

        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
        }
    }

    @Test
    void repairFinishesTheArchivingWhenDirectoryAndZipAgree() throws Exception {
        var live = temp.resolve("finish.git");
        createBareRepository(live);
        var zipBackup = temp.resolve("backup.zip");
        // The crash happened after the ZIP was published and before the directory was deleted
        RepositoryArchive.archive(live);
        FileUtils.copyFile(RepositoryArchive.zipPath(live).toFile(), zipBackup.toFile());
        RepositoryArchive.reopen(live);
        FileUtils.copyFile(zipBackup.toFile(), RepositoryArchive.zipPath(live).toFile());

        RepositoryArchive.repair(live, true);

        assertThat(RepositoryArchive.isArchived(live)).isTrue();
    }

    @Test
    void repairKeepsTheDirectoryWhenTheRefsDiffer() throws Exception {
        var live = temp.resolve("differs.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        var zipBackup = temp.resolve("outdated.zip");
        FileUtils.copyFile(RepositoryArchive.zipPath(live).toFile(), zipBackup.toFile());
        RepositoryArchive.reopen(live);
        try (var git = Git.open(live.toFile())) {
            var update = git.getRepository().updateRef("refs/heads/newer");
            update.setNewObjectId(tip);
            update.update();
        }
        FileUtils.copyFile(zipBackup.toFile(), RepositoryArchive.zipPath(live).toFile());

        RepositoryArchive.repair(live, true);

        assertThat(live).isDirectory();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/newer")).isNotNull();
        }
    }

    @Test
    void archivingIsTakenBackWhenARefMovedAfterTheZipWasCompared() throws Exception {
        var live = temp.resolve("pushed.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        var zipBackup = temp.resolve("before-push.zip");
        FileUtils.copyFile(RepositoryArchive.zipPath(live).toFile(), zipBackup.toFile());
        RepositoryArchive.reopen(live);
        // A push that was let in before the ZIP became visible finishes after the ZIP was compared to the directory
        FileUtils.copyFile(zipBackup.toFile(), RepositoryArchive.zipPath(live).toFile());
        try (var git = Git.open(live.toFile())) {
            var update = git.getRepository().updateRef("refs/heads/pushed");
            update.setNewObjectId(tip);
            update.update();
        }

        assertThat(RepositoryArchive.removeArchivedDirectory(live, RepositoryArchive.zipPath(live))).isFalse();

        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
        assertThat(temp.toFile().list((_, name) -> name.contains(".staging-") || name.contains(RepositoryArchive.UNVERIFIED_INFIX))).isEmpty();
        // The repository is archived with the push the next time
        assertThat(RepositoryArchive.archive(live)).isTrue();
        try (var archived = RepositoryArchive.open(live)) {
            assertThat(archived.exactRef("refs/heads/pushed")).isNotNull();
        }
    }

    /** The state after the server stopped between moving the directory away and comparing it to the ZIP. Returns the directory that was moved away. */
    private Path interruptArchivingAfterTheRename(Path live, String pushedRef) throws Exception {
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        var zipBackup = temp.resolve("backup-" + live.getFileName() + ".zip");
        FileUtils.copyFile(RepositoryArchive.zipPath(live).toFile(), zipBackup.toFile());
        RepositoryArchive.reopen(live);
        FileUtils.copyFile(zipBackup.toFile(), RepositoryArchive.zipPath(live).toFile());
        Files.delete(zipBackup);
        if (pushedRef != null) {
            try (var git = Git.open(live.toFile())) {
                var update = git.getRepository().updateRef(pushedRef);
                update.setNewObjectId(tip);
                update.update();
            }
        }
        var unverified = live.resolveSibling(live.getFileName() + RepositoryArchive.UNVERIFIED_INFIX + UUID.randomUUID());
        FileUtils.moveDirectory(live.toFile(), unverified.toFile());
        return unverified;
    }

    @Test
    void recoverPutsTheDirectoryBackWhenItHoldsAPushTheZipDoesNotHave() throws Exception {
        var live = temp.resolve("stopped-with-push.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");
        assertThat(RepositoryArchive.isUnverifiedDirectory(unverified)).isTrue();

        RepositoryArchive.recover(unverified);

        assertThat(unverified).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
    }

    @Test
    void reopenKeepsBothCopiesWhenItCannotCompareTheInterruptedArchive() throws Exception {
        var live = temp.resolve("unreadable.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");
        var zip = RepositoryArchive.zipPath(live);
        var failure = new IOException("Cannot compare the archive");
        try (var archives = mockStatic(ArchivedGitRepository.class)) {
            archives.when(() -> ArchivedGitRepository.open(zip)).thenThrow(failure);
            assertThatThrownBy(() -> RepositoryArchive.reopen(live)).isSameAs(failure);
        }
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(unverified).isDirectory();
        assertThat(live).doesNotExist();

        RepositoryArchive.reopen(live);
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void recoverRemovesTheDirectoryWhenTheZipHoldsTheSame() throws Exception {
        var live = temp.resolve("stopped.git");
        var unverified = interruptArchivingAfterTheRename(live, null);

        RepositoryArchive.recover(unverified);

        assertThat(RepositoryArchive.isArchived(live)).isTrue();
        assertThat(temp.toFile().list((_, name) -> name.contains(".staging-") || name.contains(RepositoryArchive.UNVERIFIED_INFIX))).isEmpty();
    }

    @Test
    void recoverKeepsTheDirectoryWhenTheRepositoryWasReopenedInTheMeantime() throws Exception {
        var live = temp.resolve("stopped-and-reopened.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");
        // Another node reopened the repository, which has accepted a push since
        FileUtils.copyDirectory(unverified.toFile(), live.toFile());
        FileUtils.writeStringToFile(live.resolve("accepted-after-reopen").toFile(), "push", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> RepositoryArchive.recover(unverified)).isInstanceOf(IOException.class).hasMessageContaining("was reopened");

        assertThat(live.resolve("accepted-after-reopen")).exists();
        try (var git = Git.open(unverified.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
    }

    @Test
    void anArchivingThatFindsTheRepositoryReopenedAndItsZipGoneKeepsBothCopies() throws Exception {
        var live = temp.resolve("reopened-during-finish.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");
        // The repository was reopened after recover looked at it: the ZIP is gone, and the repository has accepted a push
        FileUtils.copyDirectory(unverified.toFile(), live.toFile());
        FileUtils.writeStringToFile(live.resolve("accepted-after-reopen").toFile(), "push", StandardCharsets.UTF_8);
        Files.delete(RepositoryArchive.zipPath(live));

        assertThatThrownBy(() -> RepositoryArchive.finishArchiving(unverified, live, RepositoryArchive.zipPath(live))).isInstanceOf(IOException.class)
                .hasMessageContaining("was reopened");

        assertThat(live.resolve("accepted-after-reopen")).exists();
        assertThat(unverified).isDirectory();
    }

    @Test
    void recoveryDoesNotDiscardAPathClaimedAfterTheInitialCheck() throws Exception {
        var live = temp.resolve("recovery-race.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");
        // Another writer took the path during the comparison, before its HEAD was visible.
        Files.createDirectory(live);
        var other = Files.createFile(live.resolve("other"));

        assertThatThrownBy(() -> RepositoryArchive.finishArchiving(unverified, live, RepositoryArchive.zipPath(live))).isInstanceOf(IOException.class);

        assertThat(other).exists();
        assertThat(RepositoryArchive.zipPath(live)).exists();
        try (var git = Git.open(unverified.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
    }

    @Test
    void deletingARepositoryRejectsAnUnexpectedRegularFile() throws Exception {
        var file = Files.createFile(temp.resolve("broken.git"));

        assertThatThrownBy(() -> RepositoryArchive.delete(file)).isInstanceOf(IOException.class);
        assertThat(file).isRegularFile();
    }

    @Test
    void reopenFinishesAnInterruptedArchivingBeforeItRestoresTheZip() throws Exception {
        var live = temp.resolve("stopped-then-reopened.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");

        RepositoryArchive.reopen(live);

        // The push that only the moved directory has is not left behind by restoring the older ZIP
        assertThat(unverified).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().exactRef("refs/heads/pushed")).isNotNull();
        }
    }

    @Test
    void reopenRestoresTheZipWhenTheMovedDirectoryHoldsTheSame() throws Exception {
        var live = temp.resolve("stopped-same-then-reopened.git");
        var unverified = interruptArchivingAfterTheRename(live, null);

        RepositoryArchive.reopen(live);

        assertThat(unverified).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        assertThat(live.resolve(RepositoryArchive.HEAD)).exists();
    }

    @Test
    void reopenCannotRemoveTheLastCopyAfterRepairRenamesTheDirectory() throws Exception {
        var live = temp.resolve("repaired.git");
        var moved = interruptArchivingAfterTheRename(live, null);
        FileUtils.moveDirectory(moved.toFile(), live.toFile());
        var head = live.resolve(RepositoryArchive.HEAD);
        var repaired = new AtomicBoolean();
        // Another node finishes repair after the reopen has seen HEAD but before it can remove the ZIP.
        try (var ignored = mockStatic(Files.class, invocation -> {
            var result = invocation.callRealMethod();
            if (invocation.getMethod().getName().equals("isRegularFile") && head.equals(invocation.getArgument(0)) && Boolean.TRUE.equals(result)
                    && repaired.compareAndSet(false, true)) {
                RepositoryArchive.repair(live, true);
            }
            return result;
        })) {
            assertThatThrownBy(() -> RepositoryArchive.reopen(live)).isInstanceOf(IOException.class);
        }
        assertThat(repaired).isTrue();
        assertThat(RepositoryArchive.isArchived(live)).isTrue();
        RepositoryArchive.reopen(live);
        assertThat(head).isRegularFile();
    }

    @Test
    void deletionCannotMissAnArchivingThatRenamesTheDirectoryAfterTheListing() throws Exception {
        var live = temp.resolve("deleting.git");
        var moved = interruptArchivingAfterTheRename(live, null);
        FileUtils.moveDirectory(moved.toFile(), live.toFile());
        var listed = new AtomicBoolean();
        try (var ignored = mockStatic(Files.class, invocation -> {
            if (invocation.getMethod().getName().equals("list") && temp.equals(invocation.getArgument(0)) && listed.compareAndSet(false, true)) {
                try (var siblings = (Stream<?>) invocation.callRealMethod()) {
                    var snapshot = siblings.toList();
                    // An archiver that already published its ZIP now tries to move the live directory.
                    if (Files.exists(live)) {
                        FileUtils.moveDirectory(live.toFile(), moved.toFile());
                    }
                    return snapshot.stream();
                }
            }
            return invocation.callRealMethod();
        })) {
            RepositoryArchive.delete(live);
        }
        assertThat(listed).isTrue();
        if (Files.exists(moved)) {
            RepositoryArchive.recover(moved);
        }
        assertThat(live).doesNotExist();
        assertThat(moved).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void deletionCancelsAnExtractedReopenWithoutRemovingAReader() throws Exception {
        var live = temp.resolve("reopening.git");
        createBareRepository(live);
        RepositoryArchive.archive(live);
        var reader = RepositoryArchive.extractForReading(live);
        var deleted = new AtomicBoolean();
        try (var ignored = mockStatic(Files.class, invocation -> {
            if (invocation.getMethod().getName().equals("move") && live.equals(invocation.getArgument(1)) && deleted.compareAndSet(false, true)) {
                // A second node deletes the repository after extraction but before publication.
                RepositoryArchive.delete(live);
            }
            return invocation.callRealMethod();
        })) {
            assertThatThrownBy(() -> RepositoryArchive.reopen(live)).isInstanceOf(IOException.class);
        }
        assertThat(deleted).isTrue();
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        assertThat(reader.resolve(RepositoryArchive.HEAD)).isRegularFile();
    }

    @Test
    void deletionCancelsAStagedZipBeforeItCanBePublished() throws Exception {
        var live = temp.resolve("publishing.git");
        createBareRepository(live);
        var staged = Files.createFile(temp.resolve("publishing.git.staging-" + UUID.randomUUID()));
        var other = Files.createFile(temp.resolve("other.git.staging-" + UUID.randomUUID()));
        var reader = Files.createDirectory(temp.resolve("publishing.git.staging-" + UUID.randomUUID()));

        RepositoryArchive.delete(live);

        assertThat(staged).doesNotExist();
        assertThat(other).isRegularFile();
        assertThat(reader).isDirectory();
    }

    @Test
    void deleteRemovesTheDirectoriesOfInterruptedArchivingsAndTheZipToo() throws Exception {
        var live = temp.resolve("deleted.git");
        var unverified = interruptArchivingAfterTheRename(live, "refs/heads/pushed");

        RepositoryArchive.delete(live);

        assertThat(unverified).doesNotExist();
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        // Nothing is left that a later recovery could publish as the repository
        assertThat(temp.toFile().list((_, name) -> name.startsWith("deleted.git"))).isEmpty();
    }

    @Test
    void deleteLeavesTheOtherRepositoriesOfTheProjectAlone() throws Exception {
        var live = temp.resolve("deleted-one.git");
        var other = temp.resolve("deleted-one.git-other.git");
        createBareRepository(live);
        createBareRepository(other);
        RepositoryArchive.archive(other);

        RepositoryArchive.delete(live);

        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.isArchived(other)).isTrue();
    }

    @Test
    void aReopenKeepsTheZipWhenOnlyADirectoryWithoutARepositoryTookThePath() throws Exception {
        var live = temp.resolve("partial.git");
        createBareRepository(live);
        RepositoryArchive.archive(live);
        var staging = temp.resolve("partial.git.staging-extracted");
        Files.createDirectories(staging.resolve("objects/pack"));
        // What a push that migrates its objects creates at the path after the repository was archived
        Files.createDirectories(live.resolve("objects/pack"));
        FileUtils.writeStringToFile(live.resolve("objects/pack/migrated").toFile(), "x", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> RepositoryArchive.publishReopened(staging, live)).isInstanceOf(IOException.class);

        assertThat(RepositoryArchive.zipPath(live)).exists();
    }

    @Test
    void aReopenAcceptsARepositoryThatAConcurrentReopenPublishedFirst() throws Exception {
        var live = temp.resolve("published-first.git");
        createBareRepository(live);
        var staging = temp.resolve("published-first.git.staging-extracted");
        Files.createDirectories(staging.resolve("objects/pack"));
        FileUtils.writeStringToFile(staging.resolve("objects/pack/other").toFile(), "x", StandardCharsets.UTF_8);

        RepositoryArchive.publishReopened(staging, live);

        assertThat(live.resolve(RepositoryArchive.HEAD)).exists();
    }

    @Test
    void anArchivingWhoseDirectoryCannotBeDeletedStaysArchivedAndLeavesAStagingDirectoryOfTheRepository() throws Exception {
        var live = temp.resolve("undeletable.git");
        var unverified = interruptArchivingAfterTheRename(live, null);
        var pack = unverified.resolve("objects/pack");
        assertThat(pack.toFile().setWritable(false)).isTrue();
        try {
            // A superuser can delete the directory anyway
            assumeThat(Files.isWritable(pack)).isFalse();

            assertThatThrownBy(() -> RepositoryArchive.finishArchiving(unverified, live, RepositoryArchive.zipPath(live))).isInstanceOf(IOException.class)
                    .isNotInstanceOf(NoSuchFileException.class);

            // The ZIP holds the same, so the repository stays archived instead of being put back
            assertThat(RepositoryArchive.isArchived(live)).isTrue();
            assertThat(unverified).doesNotExist();
            // What the deletion left behind has the name of a staging directory of the repository, which the nightly job removes
            var leftovers = temp.toFile().list((_, name) -> name.startsWith("undeletable.git.") && !name.endsWith(".zip"));
            assertThat(leftovers).hasSize(1);
            assertThat(leftovers[0]).matches("undeletable\\.git\\.staging-[0-9a-f-]{36}");
        }
        finally {
            for (var leftover : temp.toFile().listFiles((_, name) -> name.contains(".staging-"))) {
                new File(leftover, "objects/pack").setWritable(true);
            }
        }
    }

    @Test
    void aRepositoryWithALeftoverDirectoryNextToItsArchiveCountsAsArchived() throws Exception {
        var live = temp.resolve("leftover-archived.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        Files.createDirectories(live.resolve("refs/heads"));

        assertThat(RepositoryArchive.isArchived(live)).isTrue();
        try (var archived = RepositoryArchive.open(live)) {
            assertThat(archived.resolve(Constants.HEAD)).isEqualTo(tip);
        }
    }

    @Test
    void repairKeepsTheArchiveWhenTheDirectoryIsNotARepository() throws Exception {
        var live = temp.resolve("leftover.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        // What a push leaves behind that fails because the repository was archived while it was running
        Files.createDirectories(live.resolve("refs/heads"));

        RepositoryArchive.repair(live, true);

        assertThat(RepositoryArchive.isArchived(live)).isTrue();
        try (var archived = RepositoryArchive.open(live)) {
            assertThat(archived.resolve(Constants.HEAD)).isEqualTo(tip);
        }
        assertThat(temp.toFile().list((_, name) -> name.contains(".staging-"))).isEmpty();
    }

    @Test
    void reopenRestoresTheArchiveWhenTheDirectoryIsNotARepository() throws Exception {
        var live = temp.resolve("leftover-reopen.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);
        Files.createDirectories(live.resolve("refs/heads"));

        RepositoryArchive.reopen(live);

        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
        }
    }

    @Test
    void concurrentReopensOfTheSameRepositoryAllSucceed() throws Exception {
        var live = temp.resolve("concurrent.git");
        var tip = createBareRepository(live);
        RepositoryArchive.archive(live);

        try (var executor = Executors.newFixedThreadPool(4)) {
            List<Callable<Void>> reopens = IntStream.range(0, 4).<Callable<Void>>mapToObj(_ -> () -> {
                RepositoryArchive.reopen(live);
                return null;
            }).toList();
            for (var future : executor.invokeAll(reopens)) {
                future.get();
            }
        }

        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
        }
    }

    @Test
    void anArchiveWithAnUnexpectedEntryIsRejected() throws Exception {
        var live = temp.resolve("tampered.git");
        createBareRepository(live);
        RepositoryArchive.archive(live);
        var zip = RepositoryArchive.zipPath(live);
        var tampered = temp.resolve("tampered.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(tampered))) {
            out.putNextEntry(new ZipEntry("../evil"));
            out.write(1);
            out.closeEntry();
        }
        FileUtils.copyFile(tampered.toFile(), zip.toFile());

        assertThatThrownBy(() -> RepositoryArchive.reopen(live)).isInstanceOf(IOException.class);
        assertThat(live).doesNotExist();
    }
}
