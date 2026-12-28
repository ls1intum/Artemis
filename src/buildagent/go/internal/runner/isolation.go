package runner

import (
	"context"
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

// Check only the configured protected services from the configured build
// networks. The agent and the build container may use different DNS servers.
func (r *Runner) checkIsolation(ctx context.Context) error {
	cfg := r.c.Docker
	if _, err := r.docker.ImageInspect(ctx, cfg.ProbeImage); errdefs.IsNotFound(err) {
		pullCtx, cancel := context.WithTimeout(ctx, time.Minute)
		defer cancel()
		if err = r.pullImage(pullCtx, cfg.ProbeImage, cfg.Architecture); err != nil {
			return err
		}
	} else if err != nil {
		return err
	}
	type target struct{ host, port string }
	var targets []target
	for _, entry := range append(slices.Clone(cfg.ProbeTargets), r.c.Redis.Address) {
		host, port, err := net.SplitHostPort(entry)
		n, parseErr := strconv.Atoi(port)
		if err != nil || parseErr != nil || n < 1 || n > 65535 || host == "" || strings.HasPrefix(host, "-") {
			return fmt.Errorf("invalid isolation target %q", entry)
		}
		targets = append(targets, target{host, port})
	}
	networks := append([]string{cfg.DefaultNetwork}, cfg.AllowedNetworks...)
	slices.Sort(networks)
	for _, network := range slices.Compact(networks) {
		if network == "none" || sharedNetwork(network) {
			continue
		}
		if code := r.probe(ctx, network, "nc -l -p 18080 -e true & sleep 1; nc -w 3 -z 127.0.0.1 18080"); code != 0 {
			slog.Warn("inconclusive network self-test", "network", network, "exit", code)
			continue
		}
		for _, t := range targets {
			address := net.JoinHostPort(t.host, t.port)
			switch reached, refused := r.checkTarget(ctx, network, t.host, t.port); {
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

var containerName = regexp.MustCompile(`^[A-Za-z0-9._-]+$`)

// checkTarget tries every address of a target like BuildContainerIsolationProbe.
// The target counts as refused only if every attempt was a clear refusal.
func (r *Runner) checkTarget(ctx context.Context, network, host, port string) (reached, refused bool) {
	const connect = `for address in $addresses; do nc -w 3 -z "$address" `
	ips, _ := net.DefaultResolver.LookupIPAddr(ctx, host)
	refused = len(ips) > 0
	onHost := false
	for _, ip := range ips {
		if ip.IP.IsLoopback() || ip.IP.IsUnspecified() {
			onHost = true
			continue
		}
		code := r.probe(ctx, network, "nc -w 3 -z "+ip.String()+" "+port)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1
	}
	if onHost {
		// A container reaches the host of the agent through its gateway. A
		// refusal says nothing about the network of an agent in a container.
		code := r.probe(ctx, network, `addresses=$(awk '/`+hostName+`/ {print $1}' /etc/hosts); [ -n "$addresses" ] || exit 3; `+connect+port+` && exit 0; done; exit 1`)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1 && !inContainer()
	}
	if net.ParseIP(host) == nil && host != "localhost" && containerName.MatchString(host) {
		// The build network can resolve a name to other addresses. nc alone
		// would try only one of them. If the host has a DNS search domain,
		// nslookup asks for the name itself only with a dot at the end.
		code := r.probe(ctx, network, `command -v nslookup >/dev/null || exit 5; addresses=$(for name in `+host+` `+host+`.; do nslookup $name; done 2>/dev/null | awk '/^Server:/ {found=0} /^Name:/ {found=1} found && /^Address/ {print $NF}' | sort -u); `+
			connect+port+` && exit 0; done; exit 1`)
		if code == 0 {
			return true, false
		}
		refused = refused && code == 1
	}
	return false, refused
}

const hostName = "host.docker.internal"

func inContainer() bool {
	for _, marker := range []string{"/.dockerenv", "/run/.containerenv"} {
		if _, err := os.Stat(marker); err == nil {
			return true
		}
	}
	return false
}

// probe returns the exit code of a script in a container on the network, or -1
// if it did not finish.
func (r *Runner) probe(ctx context.Context, network, script string) int64 {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	host := &container.HostConfig{NetworkMode: container.NetworkMode(network), CapDrop: []string{"ALL"}, SecurityOpt: []string{"no-new-privileges"}}
	if strings.Contains(script, hostName) {
		host.ExtraHosts = []string{hostName + ":host-gateway"}
	}
	c, err := r.docker.ContainerCreate(ctx, client.ContainerCreateOptions{
		Config: &container.Config{Image: r.c.Docker.ProbeImage, Entrypoint: []string{""}, Cmd: []string{"sh", "-c", script}}, HostConfig: host,
	})
	if err == nil {
		defer r.remove(c.ID)
		_, err = r.docker.ContainerStart(ctx, c.ID, client.ContainerStartOptions{})
	}
	if err == nil {
		wait := r.docker.ContainerWait(ctx, c.ID, client.ContainerWaitOptions{})
		select {
		case <-ctx.Done():
			err = ctx.Err()
		case err = <-wait.Error:
		case status := <-wait.Result:
			return status.StatusCode
		}
	}
	slog.Warn("network check did not finish", "network", network, "error", err)
	return -1
}
