package runner

import (
	"archive/tar"
	"cmp"
	"context"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"log/slog"
	"os"
	"path"
	"runtime/debug"
	"slices"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file copies the repositories into the container and the reports out of it. Both
// travel as tar archives through the Docker API, so the agent and the containers need no
// common directory.

// writeRepositories writes a tar archive with one directory for each repository. It
// refuses links and special files.
//
// Stage only the checked-out repositories. In particular the parent job
// directory may contain SSH metadata and must never be copied.
func writeRepositories(ctx context.Context, output io.Writer, repos []repository) error {
	archive := tar.NewWriter(output)
	seen := map[string]bool{}
	for _, repo := range repos {
		if seen[repo.directory] {
			continue
		}
		seen[repo.directory] = true
		// A root only opens files below its directory, even if a path contains links.
		root, err := os.OpenRoot(repo.directory)
		if err != nil {
			return err
		}
		err = fs.WalkDir(root.FS(), ".", func(name string, entry fs.DirEntry, err error) error {
			if err != nil {
				return err
			}
			if ctx.Err() != nil {
				return ctx.Err()
			}
			info, err := entry.Info()
			if err != nil {
				return err
			}
			// Git is configured with core.symlinks=false. Never dereference
			// a link if an unexpected one appears in the working tree.
			if !info.IsDir() && !info.Mode().IsRegular() {
				return fmt.Errorf("unexpected special file in checkout")
			}
			header, err := tar.FileInfoHeader(info, "")
			if err != nil {
				return err
			}
			// Commons Compress TarArchiveEntry(Path, ...) in the Java agent
			// normalizes permissions, including executable Git entries.
			header.Mode = 0644
			if info.IsDir() {
				header.Mode = 0755
			}
			header.Name = path.Join(repo.slug, name)
			if err = archive.WriteHeader(header); err != nil {
				return err
			}
			if info.IsDir() {
				return nil
			}
			source, err := root.Open(name)
			if err != nil {
				return err
			}
			_, err = io.Copy(archive, source)
			return errors.Join(err, source.Close())
		})
		root.Close()
		if err != nil {
			return err
		}
	}
	return archive.Close()
}

// retryCopy calls the operation up to three times. It does not repeat it if the container
// or the file does not exist, because that would not change.
func retryCopy(ctx context.Context, logs *buildLogs, operation func() error) error {
	var err error
	for attempt := 0; attempt < 3; attempt++ {
		if attempt > 0 {
			logs.line("Retrying Docker archive transfer (attempt %d of 3)...", attempt+1)
			if err = wait(ctx, time.Duration(50<<attempt)*time.Millisecond); err != nil {
				return err
			}
		}
		if err = operation(); err == nil || errdefs.IsNotFound(err) || ctx.Err() != nil {
			break
		}
	}
	return err
}

// errCopy marks a build whose repositories did not get into the container. Its script has not
// run yet, so this says nothing about the code of the student.
var errCopy = errors.New("copy repositories")

// populate copies the repositories into the container and then to their directories. It
// also writes the build script there. The id is the one of the container.
func (runner *Runner) populate(ctx context.Context, id, jobID string, repos []repository, configureReports bool, logs *buildLogs, env []string) error {
	// Copy tests first so an assignment checkout nested below the test
	// project wins collisions. Paths are arguments, never shell source.
	repos = slices.Clone(repos)
	slices.SortStableFunc(repos, func(first, second repository) int {
		return cmp.Compare(copyOrder(first.role), copyOrder(second.role))
	})
	err := retryCopy(ctx, logs, func() error {
		// A pipe connects the goroutine that writes the archive with the request that
		// reads it, so the archive is never in memory as a whole.
		reader, writer := io.Pipe()
		// Closing the reader ends the goroutine below, which waits until its data is read.
		// This call is for a panic of the copy. The normal way closes it before the wait.
		defer reader.Close()
		done := make(chan error, 1)
		go func() {
			var err error
			defer func() {
				// A panic can only be stopped in its own goroutine. It would end the
				// agent with all its builds otherwise.
				if reason := recover(); reason != nil {
					slog.Error("writing the repositories panicked", "job", jobID, "panic", reason, "stack", string(debug.Stack()))
					err = fmt.Errorf("panic: %v", reason)
				}
				writer.CloseWithError(err)
				done <- err
			}()
			err = writeRepositories(ctx, writer, repos)
		}()
		_, err := runner.docker.CopyToContainer(ctx, id, client.CopyToContainerOptions{DestinationPath: "/var/tmp", Content: reader})
		reader.Close()
		return errors.Join(err, <-done)
	})
	if err != nil {
		return fmt.Errorf("%w: %w", errCopy, err)
	}
	script := prepareScript
	if configureReports {
		script = gradle.ConfigureReports + script
	}
	args := []string{"bash", "-ec", script, "prepare"}
	for _, repo := range repos {
		args = append(args, "/var/tmp/"+repo.slug, repo.checkout)
	}
	return runner.setupWithEnv(ctx, id, env, args...)
}

// copyOrder returns the position of a repository when they are copied. The later one wins
// if two contain the same file.
func copyOrder(role repositoryRole) int {
	switch role {
	case testRole:
		return 0
	case assignmentRole:
		return 1
	default:
		return 2
	}
}

// prepareScript copies every repository to its directory and writes the build script. Its
// arguments are pairs of a source and a target.
//
// Match the start marker and clock-resolution probe in
// BuildJobContainerService.buildStartMarkerCommand (also works on BusyBox).
const prepareScript = `
mkdir -p /var/tmp/testing-dir
chmod 777 /var/tmp/testing-dir
while (( $# )); do
    mkdir -p "$2"
    cp -r "$1/." "$2"
    shift 2
done
printf '%s\n' "$SCRIPT" > /var/tmp/script.sh
chmod +x /var/tmp/script.sh
marker=/var/tmp/.build-start
touch "$marker"
i=0
until [ -n "$(find "$marker.probe" -newer "$marker" 2>/dev/null)" ]; do
    i=$((i+1))
    [ "$i" -le 300 ] || exit 1
    sleep 0.01 2>/dev/null || sleep 1
    touch "$marker.probe"
done
rm -f "$marker.probe"`

// collectScript moves the report files to one directory. Its arguments are the patterns of
// the exercise. It deletes files that are older than the start of the build, for example
// reports that a student has committed.
//
// Each argument has already passed the Java path allowlist. Expand globstar
// in the container only. A nonmatching result path is normal on compile errors.
const collectScript = `
shopt -s globstar nullglob
mkdir -p /var/tmp/results || exit 1
for pattern in "$@"; do
    files=( $pattern )
    if (( ${#files[@]} )); then mv -- "${files[@]}" /var/tmp/results; fi
done
if [ -e /var/tmp/.build-start ]; then
    find /var/tmp/results -mindepth 1 ! -type d ! -newer /var/tmp/.build-start -delete
fi`

// collect reads the reports from the container and adds them to the result.
func (runner *Runner) collect(ctx context.Context, id string, patterns []string, result *model.BuildResult, logs *buildLogs) error {
	args := append([]string{"bash", "-c", collectScript, "collect"}, patterns...)
	if err := runner.setup(ctx, id, args...); err != nil {
		return err
	}
	var archive client.CopyFromContainerResult
	err := retryCopy(ctx, logs, func() error {
		var err error
		archive, err = runner.docker.CopyFromContainer(ctx, id, client.CopyFromContainerOptions{SourcePath: "/var/tmp/results"})
		return err
	})
	if errdefs.IsNotFound(err) {
		logs.line("The build execution did not produce a result archive")
		return nil
	}
	if err != nil {
		return err
	}
	defer archive.Content.Close()
	return readReports(archive.Content, result, logs, runner.config.FeedbackChars)
}
