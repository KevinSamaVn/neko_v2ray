package libv2ray

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"runtime/debug"
	"slices"
	"strconv"
	"strings"
	"time"

	corenet "github.com/xtls/xray-core/common/net"
	"github.com/xtls/xray-core/common/serial"
	core "github.com/xtls/xray-core/core"
	corestats "github.com/xtls/xray-core/app/stats"
	coreserial "github.com/xtls/xray-core/infra/conf/serial"
)

const delayProbeTimeout = 12 * time.Second

// QueryAllOutboundTrafficStats retrieves and resets all outbound traffic counters.
// Returns a single-line text in format: tag,direction,value;tag,direction,value;
// Returns an empty string if the stats manager is not initialized or no counters exist.
func (x *CoreController) QueryAllOutboundTrafficStats() string {
	x.mu.Lock()
	defer x.mu.Unlock()
	if x.stats == nil {
		return ""
	}

	var b strings.Builder

	x.stats.VisitCounters(func(name string, counter corestats.Counter) bool {
		parts := strings.Split(name, ">>>")
		if len(parts) != 4 || parts[0] != "outbound" || parts[2] != "traffic" {
			return true
		}

		tag := parts[1]
		direct := parts[3]
		value := counter.Set(0)
		if value <= 0 {
			return true
		}

		b.WriteString(tag)
		b.WriteByte(',')
		b.WriteString(direct)
		b.WriteByte(',')
		b.WriteString(strconv.FormatInt(value, 10))
		b.WriteByte(';')
		return true
	})
	return b.String()
}

// MeasureDelay measures network latency to a specified URL through the current core instance
// Uses a 12-second timeout context and returns the round-trip time in milliseconds
// An error is returned if the connection fails or returns an unexpected status
func (x *CoreController) MeasureDelay(url string) (int64, error) {
	x.mu.Lock()
	instance := x.instance
	if instance == nil {
		x.mu.Unlock()
		return -1, errors.New("core instance is nil")
	}
	ctx, cancel := context.WithTimeout(x.probeContext, delayProbeTimeout)
	x.probes.Add(1)
	x.mu.Unlock()
	defer x.probes.Done()
	defer cancel()

	return measureInstDelay(ctx, instance, url)
}

// Reachable reports whether a request to any of the space separated urls gets through the running
// core within timeoutMs. The urls are tried at the same time, so that one blocked site is no outage.
func (x *CoreController) Reachable(urls string, timeoutMs int64) bool {
	x.mu.Lock()
	instance := x.instance
	if instance == nil {
		x.mu.Unlock()
		return false
	}
	ctx, cancel := context.WithTimeout(x.probeContext, time.Duration(timeoutMs)*time.Millisecond)
	x.probes.Add(1)
	x.mu.Unlock()
	defer x.probes.Done()
	defer cancel()

	return anyReachable(strings.Fields(urls), func(url string) bool {
		_, err := measureOnce(ctx, instance, url)
		if err == nil {
			cancel()
		}
		return err == nil
	})
}

// anyReachable waits for every try to end, because a try uses the core instance.
func anyReachable(urls []string, try func(url string) bool) bool {
	results := make(chan bool, len(urls))
	for _, url := range urls {
		go func() { results <- try(url) }()
	}
	ok := false
	for range urls {
		ok = <-results || ok
	}
	return ok
}

// MeasureOutboundDelay measures the outbound delay for a given configuration and URL
func MeasureOutboundDelay(ConfigureFileContent string, url string) (int64, error) {
	ctx, cancel := context.WithTimeout(context.Background(), delayProbeTimeout)
	inst, err := newProbeInstance(ctx, ConfigureFileContent)
	if err != nil {
		cancel()
		return -1, err
	}
	defer func() {
		cancel()
		inst.Close()
	}()
	if err := ctx.Err(); err != nil {
		return -1, err
	}
	if err := inst.Start(); err != nil {
		return -1, fmt.Errorf("startup failed: %w", err)
	}
	return measureInstDelay(ctx, inst, url)
}

// MeasureConnectDelay returns the median time in milliseconds that a new request needs through the
// given configuration when nothing can be kept alive, which is what opening a page or an app feels
// like. One request before the measured ones warms up what the configuration itself reuses.
func MeasureConnectDelay(configContent string, url string, requests int) (int64, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 2*delayProbeTimeout)
	defer cancel()
	inst, err := newProbeInstance(ctx, configContent)
	if err != nil {
		return -1, err
	}
	defer inst.Close()
	if err := inst.Start(); err != nil {
		return -1, fmt.Errorf("startup failed: %w", err)
	}
	return medianDelay(max(requests, 1), func() (int64, error) { return measureOnce(ctx, inst, url) })
}

// medianDelay drops the first sample. One failure is forgiven, a second one is not.
func medianDelay(requests int, measure func() (int64, error)) (int64, error) {
	var samples []int64
	failures := 0
	for i := 0; i <= requests; i++ {
		ms, err := measure()
		if err != nil {
			if failures++; failures > 1 {
				return -1, err
			}
			continue
		}
		if i > 0 {
			samples = append(samples, ms)
		}
	}
	if len(samples) == 0 {
		return -1, errors.New("no request succeeded")
	}
	slices.Sort(samples)
	return samples[len(samples)/2], nil
}

func measureOnce(ctx context.Context, inst *core.Instance, url string) (int64, error) {
	ctx, cancel := context.WithTimeout(ctx, delayProbeTimeout/2)
	defer cancel()
	tr := &http.Transport{
		DisableKeepAlives: true,
		DialContext: func(_ context.Context, network, addr string) (net.Conn, error) {
			dest, err := corenet.ParseDestination(network + ":" + addr)
			if err != nil {
				return nil, err
			}
			return core.Dial(ctx, inst, dest)
		},
	}
	defer tr.CloseIdleConnections()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return -1, err
	}
	start := time.Now()
	resp, err := (&http.Client{Transport: tr}).Do(req)
	if err != nil {
		return -1, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK && resp.StatusCode != http.StatusNoContent {
		return -1, fmt.Errorf("invalid status: %s", resp.Status)
	}
	if _, err := io.Copy(io.Discard, resp.Body); err != nil {
		return -1, err
	}
	return time.Since(start).Milliseconds(), nil
}

func newProbeInstance(ctx context.Context, configContent string) (*core.Instance, error) {
	coreInitMu.Lock()
	defer coreInitMu.Unlock()

	if err := ctx.Err(); err != nil {
		return nil, err
	}
	config, err := coreserial.LoadJSONConfig(strings.NewReader(configContent))
	if err != nil {
		return nil, fmt.Errorf("config load error: %w", err)
	}

	config.Inbound = nil
	var essentialApp []*serial.TypedMessage
	for _, app := range config.App {
		if app.Type == "xray.app.proxyman.OutboundConfig" ||
			app.Type == "xray.app.dispatcher.Config" ||
			app.Type == "xray.app.log.Config" {
			essentialApp = append(essentialApp, app)
		}
	}
	config.App = essentialApp

	if err := ctx.Err(); err != nil {
		return nil, err
	}
	inst, err := core.NewWithContext(ctx, config)
	if err != nil {
		return nil, fmt.Errorf("instance creation failed: %w", err)
	}
	return inst, nil
}

// measureInstDelay measures the delay for an instance to a given URL
func measureInstDelay(ctx context.Context, inst *core.Instance, url string) (int64, error) {
	if url == "" {
		url = "https://www.google.com/generate_204"
	}

	tr := &http.Transport{
		TLSHandshakeTimeout: 6 * time.Second,
		DisableKeepAlives:   false,
		DialContext: func(_ context.Context, network, addr string) (net.Conn, error) {
			// Dials can outlive individual HTTP requests. Bind Xray's
			// connection to the shared probe context.
			if err := ctx.Err(); err != nil {
				return nil, err
			}
			dest, err := corenet.ParseDestination(fmt.Sprintf("%s:%s", network, addr))
			if err != nil {
				return nil, err
			}
			return core.Dial(ctx, inst, dest)
		},
	}

	client := &http.Client{Transport: tr}

	var minDuration int64 = -1
	success := false
	var lastErr error

	defer tr.CloseIdleConnections()

	const attempts = 2
	for i := 0; i < attempts; i++ {
		if ctx.Err() != nil {
			break
		}

		req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
		if err != nil {
			return -1, fmt.Errorf("failed to create HTTP request: %w", err)
		}

		start := time.Now()
		resp, err := client.Do(req)
		if err != nil {
			lastErr = err
			continue
		}

		if resp.StatusCode != http.StatusOK && resp.StatusCode != http.StatusNoContent {
			resp.Body.Close()
			lastErr = fmt.Errorf("invalid status: %s", resp.Status)
			continue
		}

		_, err = io.Copy(io.Discard, resp.Body)
		resp.Body.Close()
		if err != nil {
			lastErr = fmt.Errorf("failed to read response body: %w", err)
			continue
		}

		duration := time.Since(start).Milliseconds()
		if !success || duration < minDuration {
			minDuration = duration
		}

		success = true
	}
	if err := ctx.Err(); err != nil && (!success || errors.Is(err, context.Canceled)) {
		return -1, err
	}
	if !success {
		return -1, lastErr
	}
	return minDuration, nil
}

// ReleaseMemory gives memory that is no longer used back to the system. Go keeps it for a while, and
// much is left over after the lists of domains were read or many connections ended. It costs some
// milliseconds of CPU, so call it on occasions and not regularly.
func ReleaseMemory() { debug.FreeOSMemory() }
