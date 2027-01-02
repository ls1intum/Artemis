package runner

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"os"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"
)

// This file starts small test containers. They show whether Docker works, and that build
// containers cannot reach the data store and other protected services. The result of the
// second check is only written to the log. An administrator has to react.

// CheckDocker starts a test container in the default network. It returns nil only if that
// worked. Without the test image it cannot decide whether Docker is broken, for example because
// the registry does not answer, and returns errInconclusive.
//
// Never use a setting of the job here. Otherwise an exercise with a broken network would
// stop all agents.
func (runner *Runner) CheckDocker(ctx context.Context) error {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	err := runner.ensureProbeImage(ctx)
	if err == nil {
		var id string
		id, err = runner.startProbe(ctx, runner.config.Docker.DefaultNetwork, "true")
		if id != "" {
			runner.remove(id)
		}
	}
	// A Docker that does not answer in time is broken as well.
	if err == nil || dockerFault(err) || errors.Is(err, context.DeadlineExceeded) {
		return err
	}
	return fmt.Errorf("%w: %w", errInconclusive, err)
}

// ensureProbeImage pulls the image of the test containers if it is missing.
func (runner *Runner) ensureProbeImage(ctx context.Context) error {
	settings := runner.config.Docker
	inspect, cancel := context.WithTimeout(ctx, 45*time.Second)
	_, err := runner.docker.ImageInspect(inspect, settings.ProbeImage)
	cancel()
	if errdefs.IsNotFound(err) {
		ctx, cancel := context.WithTimeout(ctx, time.Minute)
		defer cancel()
		if err = runner.pullImage(ctx, settings.ProbeImage, settings.Architecture); err != nil {
			// Keep only the text, because a registry also causes internal errors.
			return fmt.Errorf("could not pull the image of the test containers: %v", err)
		}
	}
	return err
}

// checkIsolation starts small containers in each configured build network and tries to
// connect to each protected service.
//
// Check only the configured protected services from the configured build
// networks. The agent and the build container may use different DNS servers.
func (runner *Runner) checkIsolation(ctx context.Context) error {
	settings := runner.config.Docker
	if err := runner.ensureProbeImage(ctx); err != nil {
		return err
	}
	type target struct{ host, port string }
	var targets []target
	for _, entry := range append(slices.Clone(settings.ProbeTargets), runner.config.Redis.Address) {
		host, port, err := net.SplitHostPort(entry)
		portNumber, parseErr := strconv.Atoi(port)
		if err != nil || parseErr != nil || portNumber < 1 || portNumber > 65535 || host == "" || strings.HasPrefix(host, "-") {
			return fmt.Errorf("invalid isolation target %q", entry)
		}
		targets = append(targets, target{host, port})
	}
	networks := append([]string{settings.DefaultNetwork}, settings.AllowedNetworks...)
	slices.Sort(networks)
	for _, network := range slices.Compact(networks) {
		if network == "none" || sharedNetwork(network) {
			continue
		}
		// First check that nc works in this network at all.
		if code := runner.probe(ctx, network, "nc -l -p 18080 -e true & sleep 1; nc -w 3 -z 127.0.0.1 18080"); code != 0 {
			slog.Warn("inconclusive network self-test", "network", network, "exit", code)
			continue
		}
		for _, service := range targets {
			address := net.JoinHostPort(service.host, service.port)
			switch reached, refused := runner.checkTarget(ctx, network, service.host, service.port); {
			case reached:
				slog.Error("build network can reach protected service", "network", network, "target", address)
			case !refused:
				slog.Warn("inconclusive network check", "network", network, "target", address)
			default:
				slog.Info("protected service unreachable from build network", "network", network, "target", address)
			}
		}
	}
	return nil
}

// containerName allows only names that are safe as a part of a shell script.
var containerName = regexp.MustCompile(`^[A-Za-z0-9._-]+$`)

// checkTarget tries every address of a target like BuildContainerIsolationProbe.
// The target counts as refused only if every attempt was a clear refusal.
func (runner *Runner) checkTarget(ctx context.Context, network, host, port string) (reached, refused bool) {
	const connect = `for address in $addresses; do nc -w 3 -z "$address" `
	addresses, _ := net.DefaultResolver.LookupIPAddr(ctx, host)
	refused = len(addresses) > 0
	onHost := false
	for _, address := range addresses {
		if address.IP.IsLoopback() || address.IP.IsUnspecified() {
			onHost = true
			continue
		}
		code := runner.probe(ctx, network, "nc -w 3 -z "+address.String()+" "+port)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1
	}
	if onHost {
		// A container reaches the host of the agent through its gateway. A
		// refusal says nothing about the network of an agent in a container.
		code := runner.probe(ctx, network, `addresses=$(awk '/`+hostName+`/ {print $1}' /etc/hosts); [ -n "$addresses" ] || exit 3; `+connect+port+` && exit 0; done; exit 1`)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1 && !inContainer()
	}
	if net.ParseIP(host) == nil && host != "localhost" && containerName.MatchString(host) {
		// The build network can resolve a name to other addresses. nc alone
		// would try only one of them. If the host has a DNS search domain,
		// nslookup asks for the name itself only with a dot at the end.
		code := runner.probe(ctx, network, `command -v nslookup >/dev/null || exit 5; addresses=$(for name in `+host+` `+host+`.; do nslookup $name; done 2>/dev/null | awk '/^Server:/ {found=0} /^Name:/ {found=1} found && /^Address/ {print $NF}' | sort -u); `+
			connect+port+` && exit 0; done; exit 1`)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1
	}
	return false, refused
}

// hostName is the name of the Docker host inside of a container.
const hostName = "host.docker.internal"

// inContainer tells whether the agent itself runs in a container. Docker and Podman create
// these files in every container.
func inContainer() bool {
	for _, marker := range []string{"/.dockerenv", "/run/.containerenv"} {
		if _, err := os.Stat(marker); err == nil {
			return true
		}
	}
	return false
}

// startProbe starts a test container that runs a script. The caller removes the container,
// also after an error if there is an ID.
func (runner *Runner) startProbe(ctx context.Context, network, script string) (string, error) {
	hostConfig := &container.HostConfig{NetworkMode: container.NetworkMode(network), CapDrop: []string{"ALL"}, SecurityOpt: []string{"no-new-privileges"}}
	if strings.Contains(script, hostName) {
		hostConfig.ExtraHosts = []string{hostName + ":host-gateway"}
	}
	created, err := runner.docker.ContainerCreate(ctx, client.ContainerCreateOptions{
		Config: &container.Config{Image: runner.config.Docker.ProbeImage, Entrypoint: []string{""}, Cmd: []string{"sh", "-c", script}}, HostConfig: hostConfig,
	})
	if err != nil {
		return "", err
	}
	_, err = runner.docker.ContainerStart(ctx, created.ID, client.ContainerStartOptions{})
	return created.ID, err
}

// probe returns the exit code of a script in a container on the network, or -1
// if it did not finish.
func (runner *Runner) probe(ctx context.Context, network, script string) int64 {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	id, err := runner.startProbe(ctx, network, script)
	if id != "" {
		defer runner.remove(id)
	}
	if err == nil {
		waiting := runner.docker.ContainerWait(ctx, id, client.ContainerWaitOptions{})
		select {
		case <-ctx.Done():
			err = ctx.Err()
		case err = <-waiting.Error:
		case status := <-waiting.Result:
			return status.StatusCode
		}
	}
	slog.Warn("network check did not finish", "network", network, "error", err)
	return -1
}
