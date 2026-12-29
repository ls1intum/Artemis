package runner

import (
	"archive/tar"
	"cmp"
	"context"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path"
	"slices"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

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

func (runner *Runner) populate(ctx context.Context, id string, repos []repository, logs *buildLogs) error {
	// Copy tests first so an assignment checkout nested below the test
	// project wins collisions. Paths are arguments, never shell source.
	repos = slices.Clone(repos)
	slices.SortStableFunc(repos, func(first, second repository) int {
		return cmp.Compare(copyOrder(first.role), copyOrder(second.role))
	})
	err := retryCopy(ctx, logs, func() error {
		reader, writer := io.Pipe()
		done := make(chan error, 1)
		go func() {
			err := writeRepositories(ctx, writer, repos)
			writer.CloseWithError(err)
			done <- err
		}()
		_, err := runner.docker.CopyToContainer(ctx, id, client.CopyToContainerOptions{DestinationPath: "/var/tmp", Content: reader})
		reader.Close()
		return errors.Join(err, <-done)
	})
	if err != nil {
		return fmt.Errorf("copy repositories: %w", err)
	}
	args := []string{"bash", "-ec", prepareScript, "prepare"}
	for _, repo := range repos {
		args = append(args, "/var/tmp/"+repo.slug, repo.checkout)
	}
	return runner.setup(ctx, id, args...)
}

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
