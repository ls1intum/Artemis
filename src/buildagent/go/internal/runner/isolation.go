package runner

import (
	"context"
	"fmt"
	"log/slog"
	"net"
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
	networks := append([]string{cfg.DefaultNetwork}, cfg.AllowedNetworks...)
	slices.Sort(networks)
	targets := append(slices.Clone(cfg.ProbeTargets), r.c.Redis.Address)
	for _, network := range slices.Compact(networks) {
		if network == "none" || sharedNetwork(network) {
			continue
		}
		code, err := r.probe(ctx, network, "sh", "-c", "nc -l -p 18080 -e true & sleep 1; nc -w 3 -z 127.0.0.1 18080")
		if err != nil || code != 0 {
			slog.Warn("inconclusive network self-test", "network", network, "exit", code, "error", err)
			continue
		}
		for _, target := range targets {
			host, port, err := net.SplitHostPort(target)
			n, parseErr := strconv.Atoi(port)
			if err != nil || parseErr != nil || n < 1 || n > 65535 || host == "" || strings.HasPrefix(host, "-") {
				return fmt.Errorf("invalid isolation target %q", target)
			}
			ips, _ := net.DefaultResolver.LookupIPAddr(ctx, host)
			addresses := []string{host}
			for _, ip := range ips {
				if ip.IP.IsLoopback() || ip.IP.IsUnspecified() {
					addresses = []string{"host.docker.internal"}
					break
				}
				if !slices.Contains(addresses, ip.String()) {
					addresses = append(addresses, ip.String())
				}
			}
			reached, checked := false, false
			for _, address := range addresses {
				code, err = r.probe(ctx, network, "nc", "-w", "3", "-z", address, port)
				if err != nil {
					return err
				}
				if code == 0 {
					reached = true
					break
				}
				if code == 1 && net.ParseIP(address) != nil {
					checked = true
				}
			}
			switch {
			case reached:
				slog.Error("build network can reach protected service", "network", network, "target", target)
			case !checked:
				slog.Warn("inconclusive network check", "network", network, "target", target)
			default:
				slog.Info("protected service unreachable from build network", "network", network, "target", target)
			}
		}
	}
	return nil
}

func (r *Runner) probe(ctx context.Context, network string, cmd ...string) (int64, error) {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	host := &container.HostConfig{NetworkMode: container.NetworkMode(network), CapDrop: []string{"ALL"}, SecurityOpt: []string{"no-new-privileges"}}
	if slices.Contains(cmd, "host.docker.internal") {
		host.ExtraHosts = []string{"host.docker.internal:host-gateway"}
	}
	c, err := r.docker.ContainerCreate(ctx, client.ContainerCreateOptions{
		Config: &container.Config{Image: r.c.Docker.ProbeImage, Entrypoint: []string{""}, Cmd: cmd}, HostConfig: host,
	})
	if err != nil {
		return -1, err
	}
	defer r.remove(c.ID)
	if _, err = r.docker.ContainerStart(ctx, c.ID, client.ContainerStartOptions{}); err != nil {
		return -1, err
	}
	wait := r.docker.ContainerWait(ctx, c.ID, client.ContainerWaitOptions{})
	select {
	case <-ctx.Done():
		return -1, ctx.Err()
	case err = <-wait.Error:
		return -1, err
	case status := <-wait.Result:
		return status.StatusCode, nil
	}
}
