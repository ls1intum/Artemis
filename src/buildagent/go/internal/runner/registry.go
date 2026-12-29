package runner

import (
	"encoding/base64"
	"encoding/json"
	"errors"
	"io/fs"
	"log/slog"
	"os"
	"path/filepath"
	"strings"

	"github.com/distribution/reference"
	"github.com/moby/moby/api/pkg/authconfig"
	"github.com/moby/moby/api/types/registry"
)

// This file finds the credentials for private image registries.

// registryAuth returns the credentials that docker login stored for the
// registry of an image. As in the Java agent they come from the auths of the
// Docker configuration. Credential helpers are not supported.
func registryAuth(image string) string {
	directory := os.Getenv("DOCKER_CONFIG")
	if directory == "" {
		home, err := os.UserHomeDir()
		if err != nil {
			return ""
		}
		directory = filepath.Join(home, ".docker")
	}
	data, err := os.ReadFile(filepath.Join(directory, "config.json"))
	if errors.Is(err, fs.ErrNotExist) {
		return ""
	}
	var file struct {
		Auths map[string]struct{ Auth, IdentityToken string }
	}
	if err == nil {
		err = json.Unmarshal(data, &file)
	}
	if err != nil {
		slog.Warn("cannot read the Docker configuration, pulling without credentials", "error", err)
		return ""
	}
	named, err := reference.ParseNormalizedNamed(image)
	if err != nil {
		return ""
	}
	for address, entry := range file.Auths {
		// Docker Hub is stored as https://index.docker.io/v1/
		_, host, found := strings.Cut(address, "://")
		if !found {
			host = address
		}
		host, _, _ = strings.Cut(host, "/")
		if host == "index.docker.io" {
			host = "docker.io"
		}
		if host != reference.Domain(named) {
			continue
		}
		login, err := base64.StdEncoding.DecodeString(entry.Auth)
		user, password, ok := strings.Cut(string(login), ":")
		if err != nil || !ok {
			slog.Warn("no usable credentials for the registry in the Docker configuration", "registry", host)
			continue
		}
		auth, err := authconfig.Encode(registry.AuthConfig{Username: user, Password: password, IdentityToken: entry.IdentityToken, ServerAddress: address})
		if err != nil {
			slog.Warn("cannot encode the credentials for the registry", "registry", host, "error", err)
			continue
		}
		return auth
	}
	return ""
}
