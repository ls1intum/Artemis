package runner

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
)

// The private key belongs to one agent process. Neither it nor the host
// key file is under a directory copied to a build container.
type sshIdentity struct {
	cfg               config.Git
	private, public   string
	template          *url.URL
	mu                sync.Mutex
	keys              map[string]bool
	refreshed, failed time.Time
}

func makeIdentity(ctx context.Context, c config.Git) (*sshIdentity, error) {
	u, err := url.Parse(c.Template)
	if err != nil || u.Scheme != "ssh" || u.Hostname() == "" || strings.HasPrefix(u.Hostname(), "-") || u.RawQuery != "" || u.Fragment != "" {
		return nil, errors.New("invalid SSH clone URL template")
	}
	if _, ok := u.User.Password(); ok {
		return nil, errors.New("password in SSH template")
	}
	dir, err := filepath.Abs(c.KeyDir)
	if err != nil {
		return nil, err
	}
	if err = os.MkdirAll(dir, 0700); err != nil {
		return nil, err
	}
	temp, err := os.MkdirTemp(dir, ".build-agent-key-")
	if err != nil {
		return nil, err
	}
	defer os.RemoveAll(temp)
	key := filepath.Join(temp, "id")
	if err = exec.CommandContext(ctx, "ssh-keygen", "-q", "-t", "ecdsa", "-b", "521", "-N", "", "-C", "", "-f", key).Run(); err != nil {
		return nil, err
	}
	pub, err := os.ReadFile(key + ".pub")
	if err != nil {
		return nil, err
	}
	dst := filepath.Join(dir, "artemis-build-agent-ecdsa-p521")
	if err = os.Rename(key, dst); err != nil {
		return nil, err
	}
	return &sshIdentity{cfg: c, private: dst, public: string(pub), template: u}, nil
}

func (s *sshIdentity) fingerprints(ctx context.Context, refresh bool) map[string]bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.cfg.URL.Scheme != "https" || !refresh && time.Since(s.refreshed) < 5*time.Minute || time.Since(s.failed) < 30*time.Second {
		return s.keys
	}
	var reply struct {
		HostKeys []struct{ Fingerprint string }
	}
	err := getPublic(ctx, s.cfg.URL.JoinPath("api/localvc/public/ssh-fingerprints"), &reply)
	if err != nil || len(reply.HostKeys) == 0 {
		if ctx.Err() == nil {
			s.failed = time.Now()
		}
		return s.keys
	}
	s.keys = make(map[string]bool)
	for _, k := range reply.HostKeys {
		s.keys[k.Fingerprint] = true
	}
	s.refreshed = time.Now()
	return s.keys
}

// Only keys observed from the configured SSH endpoint and matching a
// published fingerprint are written to this job's private known_hosts file.
func (s *sshIdentity) verify(ctx context.Context, scan string) (string, error) {
	for _, refresh := range []bool{false, true} {
		keys := s.fingerprints(ctx, refresh)
		if ctx.Err() != nil {
			return "", ctx.Err()
		}
		if len(keys) == 0 {
			if s.cfg.Verification == "required" {
				return "", errors.New("no published SSH fingerprints")
			}
			slog.Warn("LocalVC SSH host key could not be compared to published fingerprints")
		}
		var hosts strings.Builder
		for line := range strings.SplitSeq(scan, "\n") {
			f := strings.Fields(line)
			if len(f) != 3 || strings.HasPrefix(f[0], "#") {
				continue
			}
			pub, err := base64.StdEncoding.DecodeString(f[2])
			if err != nil || len(pub) == 0 {
				continue
			}
			sum := sha256.Sum256(pub)
			fp := "SHA256:" + base64.RawStdEncoding.EncodeToString(sum[:])
			if len(keys) == 0 || keys[fp] {
				hosts.WriteString(line + "\n")
			}
		}
		if hosts.Len() != 0 {
			return hosts.String(), nil
		}
	}
	return "", errors.New("LocalVC SSH host key does not match published fingerprints")
}

func (s *sshIdentity) prepare(ctx context.Context, root string, repos []repository) ([]string, error) {
	port := s.template.Port()
	if port == "" {
		port = "22"
	}
	scanCtx, cancel := context.WithTimeout(ctx, s.cfg.Timeout)
	defer cancel()
	scan, err := exec.CommandContext(scanCtx, "ssh-keyscan", "-T", "5", "-p", port, s.template.Hostname()).Output()
	if err != nil {
		return nil, errors.New("could not read LocalVC SSH host keys")
	}
	hosts, err := s.verify(ctx, string(scan))
	if err != nil {
		return nil, err
	}
	known := filepath.Join(root, "known_hosts")
	if err = os.WriteFile(known, []byte(hosts), 0600); err != nil {
		return nil, err
	}
	for i := range repos {
		u := *s.template
		u.Path, u.RawPath = repos[i].uri.Path, ""
		repos[i].uri = &u
	}
	return []string{"AGENT_KEY=" + s.private, "AGENT_HOSTS=" + known, "GIT_SSH_VARIANT=ssh",
		`GIT_SSH_COMMAND=ssh -F /dev/null -i "$AGENT_KEY" -o BatchMode=yes -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o GlobalKnownHostsFile=/dev/null -o UserKnownHostsFile="$AGENT_HOSTS"`}, nil
}

func getPublic(ctx context.Context, u *url.URL, target any) error {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u.String(), nil)
	if err != nil {
		return err
	}
	client := http.Client{CheckRedirect: func(next *http.Request, via []*http.Request) error {
		// Accept a LocalVC HTTP-to-HTTPS upgrade, never a downgrade
		// or a redirect to another host for the trusted fingerprints.
		if len(via) >= 5 || next.URL.User != nil || next.URL.Scheme != "https" || !strings.EqualFold(next.URL.Hostname(), u.Hostname()) {
			return http.ErrUseLastResponse
		}
		return nil
	}}
	res, err := client.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return errors.New("LocalVC endpoint unavailable")
	}
	return json.NewDecoder(io.LimitReader(res.Body, 1<<20)).Decode(target)
}
