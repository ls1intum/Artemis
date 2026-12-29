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

// This file prepares clones over SSH: the key of the agent, and the check that the server
// is the real LocalVC.

// sshIdentity holds the SSH key of the agent and the host keys that the core publishes.
//
// The private key belongs to one agent process. Neither it nor the host
// key file is under a directory copied to a build container.
type sshIdentity struct {
	settings       config.Git
	privateKeyPath string
	publicKey      string // the content of the public key file
	template       *url.URL
	mutex          sync.Mutex      // guards the fields below, which all builds share
	knownKeys      map[string]bool // the published fingerprints
	refreshed      time.Time       // when the fingerprints were read
	failed         time.Time       // when reading them failed the last time
}

// makeIdentity checks the clone address and creates a new key pair. The key only gets its
// final name when it is complete.
func makeIdentity(ctx context.Context, settings config.Git) (*sshIdentity, error) {
	template, err := url.Parse(settings.CloneURLTemplate)
	if err != nil || template.Scheme != "ssh" || template.Hostname() == "" || strings.HasPrefix(template.Hostname(), "-") || template.RawQuery != "" || template.Fragment != "" {
		return nil, errors.New("invalid SSH clone URL template")
	}
	if _, ok := template.User.Password(); ok {
		return nil, errors.New("password in SSH template")
	}
	directory, err := filepath.Abs(settings.KeyDirectory)
	if err != nil {
		return nil, err
	}
	if err = os.MkdirAll(directory, 0700); err != nil {
		return nil, err
	}
	temporary, err := os.MkdirTemp(directory, ".build-agent-key-")
	if err != nil {
		return nil, err
	}
	defer os.RemoveAll(temporary)
	keyPath := filepath.Join(temporary, "id")
	if err = exec.CommandContext(ctx, "ssh-keygen", "-q", "-t", "ecdsa", "-b", "521", "-N", "", "-C", "", "-f", keyPath).Run(); err != nil {
		return nil, err
	}
	publicKey, err := os.ReadFile(keyPath + ".pub")
	if err != nil {
		return nil, err
	}
	destination := filepath.Join(directory, "artemis-build-agent-ecdsa-p521")
	if err = os.Rename(keyPath, destination); err != nil {
		return nil, err
	}
	return &sshIdentity{settings: settings, privateKeyPath: destination, publicKey: string(publicKey), template: template}, nil
}

// fingerprints returns the host key fingerprints that the core publishes. They are read
// again after five minutes, or if refresh is true, but not in the 30 seconds after a failed
// attempt. The result is empty if they were never available. Without HTTPS nobody could
// trust them, so they are not read.
func (identity *sshIdentity) fingerprints(ctx context.Context, refresh bool) map[string]bool {
	identity.mutex.Lock()
	defer identity.mutex.Unlock()
	if identity.settings.URL.Scheme != "https" || !refresh && time.Since(identity.refreshed) < 5*time.Minute || time.Since(identity.failed) < 30*time.Second {
		return identity.knownKeys
	}
	var reply struct {
		HostKeys []struct{ Fingerprint string }
	}
	err := getPublic(ctx, identity.settings.URL.JoinPath("api/localvc/public/ssh-fingerprints"), &reply)
	if err != nil || len(reply.HostKeys) == 0 {
		if ctx.Err() == nil {
			identity.failed = time.Now()
		}
		return identity.knownKeys
	}
	identity.knownKeys = make(map[string]bool)
	for _, hostKey := range reply.HostKeys {
		identity.knownKeys[hostKey.Fingerprint] = true
	}
	identity.refreshed = time.Now()
	return identity.knownKeys
}

// verify returns the lines of a host key scan that may be trusted, or an error if there is
// none. It asks for new fingerprints before it gives up, because the key can have changed.
//
// Only keys observed from the configured SSH endpoint and matching a
// published fingerprint are written to this job's private known_hosts file.
// If no fingerprints are known, the mode required refuses the clone, and the
// mode if-available accepts all scanned keys with a warning.
func (identity *sshIdentity) verify(ctx context.Context, scan string) (string, error) {
	for _, refresh := range []bool{false, true} {
		keys := identity.fingerprints(ctx, refresh)
		if ctx.Err() != nil {
			return "", ctx.Err()
		}
		if len(keys) == 0 {
			if identity.settings.HostKeyVerification == "required" {
				return "", errors.New("no published SSH fingerprints")
			}
			slog.Warn("LocalVC SSH host key could not be compared to published fingerprints")
		}
		var hosts strings.Builder
		for line := range strings.SplitSeq(scan, "\n") {
			fields := strings.Fields(line)
			if len(fields) != 3 || strings.HasPrefix(fields[0], "#") {
				continue
			}
			hostKey, err := base64.StdEncoding.DecodeString(fields[2])
			if err != nil || len(hostKey) == 0 {
				continue
			}
			hash := sha256.Sum256(hostKey)
			fingerprint := "SHA256:" + base64.RawStdEncoding.EncodeToString(hash[:])
			if len(keys) == 0 || keys[fingerprint] {
				hosts.WriteString(line + "\n")
			}
		}
		if hosts.Len() != 0 {
			return hosts.String(), nil
		}
	}
	return "", errors.New("LocalVC SSH host key does not match published fingerprints")
}

// prepare writes the known_hosts file of a job and changes the addresses of its
// repositories to SSH. It returns the environment variables that make Git use the key of
// the agent.
func (identity *sshIdentity) prepare(ctx context.Context, root string, repos []repository) ([]string, error) {
	port := identity.template.Port()
	if port == "" {
		port = "22"
	}
	scanCtx, cancel := context.WithTimeout(ctx, identity.settings.Timeout)
	defer cancel()
	scan, err := exec.CommandContext(scanCtx, "ssh-keyscan", "-T", "5", "-p", port, identity.template.Hostname()).Output()
	if err != nil {
		return nil, errors.New("could not read LocalVC SSH host keys")
	}
	hosts, err := identity.verify(ctx, string(scan))
	if err != nil {
		return nil, err
	}
	knownHosts := filepath.Join(root, "known_hosts")
	if err = os.WriteFile(knownHosts, []byte(hosts), 0600); err != nil {
		return nil, err
	}
	for i := range repos {
		address := *identity.template
		address.Path, address.RawPath = repos[i].uri.Path, ""
		repos[i].uri = &address
	}
	return []string{"AGENT_KEY=" + identity.privateKeyPath, "AGENT_HOSTS=" + knownHosts, "GIT_SSH_VARIANT=ssh",
		`GIT_SSH_COMMAND=ssh -F /dev/null -i "$AGENT_KEY" -o BatchMode=yes -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o GlobalKnownHostsFile=/dev/null -o UserKnownHostsFile="$AGENT_HOSTS"`}, nil
}

// getPublic reads a JSON answer of a public endpoint of the core into target. An answer is
// limited to 1 MB.
func getPublic(ctx context.Context, address *url.URL, target any) error {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, address.String(), nil)
	if err != nil {
		return err
	}
	client := http.Client{CheckRedirect: func(next *http.Request, via []*http.Request) error {
		// Accept a LocalVC HTTP-to-HTTPS upgrade, never a downgrade
		// or a redirect to another host for the trusted fingerprints.
		if len(via) >= 5 || next.URL.User != nil || next.URL.Scheme != "https" || !strings.EqualFold(next.URL.Hostname(), address.Hostname()) {
			return http.ErrUseLastResponse
		}
		return nil
	}}
	response, err := client.Do(request)
	if err != nil {
		return err
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return errors.New("LocalVC endpoint unavailable")
	}
	return json.NewDecoder(io.LimitReader(response.Body, 1<<20)).Decode(target)
}
