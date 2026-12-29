package runner

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/moby/moby/api/pkg/authconfig"
)

// The credentials must only go to the registry of the image.
func TestRegistryAuth(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("DOCKER_CONFIG", dir)
	if registryAuth("private.example/image:1") != "" {
		t.Fatal("credentials without a configuration")
	}
	// hub:one, user:pass:word and an entry of a credential helper
	config := `{"auths":{"https://index.docker.io/v1/":{"auth":"aHViOm9uZQ=="},"private.example:5000":{"auth":"dXNlcjpwYXNzOndvcmQ="},"helper.example":{}},"credsStore":"desktop"}`
	if err := os.WriteFile(filepath.Join(dir, "config.json"), []byte(config), 0600); err != nil {
		t.Fatal(err)
	}
	for image, want := range map[string][2]string{
		"ls1tum/artemis-maven-template:java25": {"hub", "one"},
		"private.example:5000/group/image:1":   {"user", "pass:word"},
	} {
		auth, err := authconfig.Decode(registryAuth(image))
		if err != nil || auth.Username != want[0] || auth.Password != want[1] {
			t.Errorf("wrong credentials for %s: %+v, %v", image, auth, err)
		}
	}
	for _, image := range []string{"private.example/image:1", "helper.example/image:1", "ghcr.io/ls1intum/image", "INVALID"} {
		if registryAuth(image) != "" {
			t.Errorf("unexpected credentials for %s", image)
		}
	}
}
