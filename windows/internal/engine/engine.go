// Package engine runs Xray-core inside the app.
package engine

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/xtls/xray-core/app/log"
	xlog "github.com/xtls/xray-core/common/log"
	xnet "github.com/xtls/xray-core/common/net"
	"github.com/xtls/xray-core/core"
	"github.com/xtls/xray-core/infra/conf/serial"
	_ "github.com/xtls/xray-core/main/distro/all"
	"github.com/xtls/xray-core/transport/internet"

	"nekovpn.org/nekowin/internal/neko"
)

const logLines = 500

var lines = &logBuffer{}

func init() {
	log.HandlerCreators[log.LogType_Console] = func(log.LogType, log.HandlerCreatorOptions) (xlog.Handler, error) { return lines, nil }
}

// Engine is one tunnel that can be started, stopped and given another server while it runs.
type Engine struct {
	mu       sync.Mutex
	instance *core.Instance
	// proxies are the tags of the outbounds to the servers.
	proxies []string
	// probes are requests of Answers that still use the instance; stopProbes ends them.
	probes     sync.WaitGroup
	probeCtx   context.Context
	stopProbes context.CancelFunc
}

func (e *Engine) Start(config string) error {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.instance != nil {
		return errors.New("already running")
	}
	parsed, err := parse(config)
	if err != nil {
		return err
	}
	inst, err := core.NewWithContext(context.Background(), parsed)
	if err != nil {
		return err
	}
	if err := inst.Start(); err != nil {
		inst.Close()
		unbind()
		return err
	}
	e.instance, e.proxies = inst, proxies(parsed)
	e.probeCtx, e.stopProbes = context.WithCancel(context.Background())
	return nil
}

func (e *Engine) Stop() {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.instance == nil {
		return
	}
	e.stopProbes()
	e.probes.Wait()
	e.instance.Close()
	e.instance = nil
	unbind()
}

// unbind undoes what the tun inbound leaves behind: it binds every connection of this process to the
// network interface of that moment, which may be gone when the user measures a server later.
func unbind() {
	internet.ControllersLock.Lock()
	internet.Controllers = nil
	internet.ControllersLock.Unlock()
}

func proxies(config *core.Config) []string {
	var tags []string
	for _, out := range config.Outbound {
		if out.Tag == neko.ProxyTag || strings.HasPrefix(out.Tag, neko.ProxyTag+"-") {
			tags = append(tags, out.Tag)
		}
	}
	return tags
}

// Replace gives a running tunnel other ways to its servers. Their number has to stay the same.
// The network adapter stays, so nothing leaves the computer around the VPN meanwhile.
func (e *Engine) Replace(config string) error {
	parsed, err := parse(config)
	if err != nil {
		return err
	}
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.instance == nil {
		return errors.New("not running")
	}
	if !slices.Equal(proxies(parsed), e.proxies) {
		return errors.New("other outbounds expected")
	}
	for _, out := range parsed.Outbound {
		if err := e.instance.Outbound.RemoveHandler(context.Background(), out.Tag); err != nil {
			lines.add("replace: " + err.Error())
		}
		if err := core.AddOutboundHandler(e.instance, out); err != nil {
			return err
		}
	}
	return nil
}

// Traffic is the number of bytes to and from the servers since the tunnel started.
func (e *Engine) Traffic() (sent, received int64) {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.instance == nil || e.instance.Stats == nil {
		return 0, 0
	}
	count := func(direction string) (sum int64) {
		for _, tag := range e.proxies {
			if c := e.instance.Stats.GetCounter("outbound>>>" + tag + ">>>traffic>>>" + direction); c != nil {
				sum += c.Value()
			}
		}
		return sum
	}
	return count("uplink"), count("downlink")
}

// Answers reports whether a request to url gets through the running tunnel in time. With several
// servers there is a request for each, and one answer is enough.
func (e *Engine) Answers(url string, timeout time.Duration) bool {
	e.mu.Lock()
	inst := e.instance
	if inst == nil {
		e.mu.Unlock()
		return false
	}
	ctx, cancel := context.WithTimeout(e.probeCtx, timeout)
	defer cancel()
	e.probes.Add(1)
	defer e.probes.Done()
	count := len(e.proxies)
	e.mu.Unlock()
	results := make(chan error, count)
	for range count {
		go func() { _, err := request(ctx, inst, url); results <- err }()
	}
	answered := false
	for range count {
		if err := <-results; err == nil {
			answered = true
			cancel()
		} else if !answered {
			lines.add("probe: " + err.Error())
		}
	}
	return answered
}

// Measure returns the median time in milliseconds of new requests through config, or -1. One request
// before them warms up what the configuration itself shares.
func Measure(ctx context.Context, config, url string, requests int) int64 {
	ctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	inst, err := load(ctx, config)
	if err == nil {
		defer inst.Close()
		err = inst.Start()
	}
	var took []int64
	failures := 0
	for i := 0; err == nil && failures < 2 && i <= requests; i++ {
		one, end := context.WithTimeout(ctx, 6*time.Second)
		ms, failure := request(one, inst, url)
		end()
		if failure != nil {
			failures++
			lines.add("measure: " + failure.Error())
		} else if i > 0 {
			took = append(took, ms)
		}
	}
	if err != nil {
		lines.add("measure: " + err.Error())
	}
	if len(took) == 0 || failures > 1 {
		return -1
	}
	slices.Sort(took)
	return took[len(took)/2]
}

func Version() string { return core.Version() }

func Logs() string { return lines.String() }

func parse(config string) (*core.Config, error) {
	parsed, err := serial.LoadJSONConfig(strings.NewReader(config))
	if err != nil && strings.Contains(err.Error(), "without TLS") {
		return nil, neko.ErrPlain
	}
	return parsed, err
}

// Check tells what is wrong with a configuration without running it.
func Check(config string) error {
	_, err := parse(config)
	return err
}

func load(ctx context.Context, config string) (*core.Instance, error) {
	parsed, err := parse(config)
	if err != nil {
		return nil, err
	}
	return core.NewWithContext(ctx, parsed)
}

func request(ctx context.Context, inst *core.Instance, url string) (int64, error) {
	transport := &http.Transport{
		DisableKeepAlives: true,
		DialContext: func(_ context.Context, network, address string) (net.Conn, error) {
			to, err := xnet.ParseDestination(network + ":" + address)
			if err != nil {
				return nil, err
			}
			return core.Dial(ctx, inst, to)
		},
	}
	defer transport.CloseIdleConnections()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return -1, err
	}
	start := time.Now()
	resp, err := (&http.Client{Transport: transport}).Do(req)
	if err != nil {
		return -1, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK && resp.StatusCode != http.StatusNoContent {
		return -1, fmt.Errorf("status %s", resp.Status)
	}
	_, err = io.Copy(io.Discard, io.LimitReader(resp.Body, 1<<20))
	return time.Since(start).Milliseconds(), err
}

type logBuffer struct {
	mu    sync.Mutex
	lines []string
}

func (b *logBuffer) Handle(m xlog.Message) { b.add(m.String()) }

func (b *logBuffer) add(text string) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if len(b.lines) >= logLines {
		b.lines = slices.Delete(b.lines, 0, len(b.lines)-logLines+1)
	}
	b.lines = append(b.lines, time.Now().Format("15:04:05 ")+text)
}

func (b *logBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return strings.Join(b.lines, "\n")
}

// Note writes an error of the app into the log of the core.
func Note(err error) { lines.add("neko: " + err.Error()) }
