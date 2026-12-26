package main

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"runtime/debug"
	"slices"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"nekovpn.org/nekowin/internal/engine"
	"nekovpn.org/nekowin/internal/neko"
)

// version is set by scripts/build.sh.
var version = "dev"

const (
	off        = "off"
	connecting = "connecting"
	on         = "on"
	recovering = "recovering"
	stopping   = "stopping"
)

var (
	errNoServer  = errors.New("Hãy thêm và chọn một máy chủ trước.")
	errNoAnswer  = errors.New("Máy chủ không trả lời.")
	errUnread    = errors.New("Không đọc được link này.")
	errKnown     = errors.New("Các máy chủ này đã có sẵn.")
	errKnownSub  = errors.New("Link đăng ký này đã có sẵn.")
	errNotHTTPS  = errors.New("Link đăng ký phải bắt đầu bằng https://")
	errNoPicture = errors.New("Link này không phải là ảnh.")
	errAddress   = errors.New("Địa chỉ hoặc cổng không hợp lệ.")
	errNewPlace  = errors.New("Hãy nhập đúng tên miền hoặc IP, không kèm https:// và cổng.")
	errTogether  = errors.New("Hãy chọn ít nhất 2 máy chủ.")
	errUpdate    = errors.New("Chưa tải được bản mới. Bạn có thể tải ở trang phát hành.")
	errStart     = errors.New("Không bật được VPN. Xem Nhật ký để biết lý do.")
)

// App is the part of the program below the window. The window calls its methods through Call and
// learns of changes through emit.
type App struct {
	folder string
	emit   func(event string, data any)
	// tun is false where the app runs without its network adapter, for work on the interface.
	tun bool

	// work lets one change of the tunnel happen at a time. mu guards the fields below it.
	work    sync.Mutex
	mu      sync.Mutex
	data    *neko.Data
	status  string
	message string
	delays  map[string]int64
	running string
	since   time.Time
	release *neko.Release
	engine  engine.Engine
	stop    context.CancelFunc
	// portal lets one sign-in, sign-out or sync happen at a time.
	portal       sync.Mutex
	accountError string
	asked        time.Time
	// hidden is true while the window is only in the notification area; shown wakes watch.
	hidden atomic.Bool
	shown  chan struct{}
}

func NewApp(folder string, tun bool, emit func(string, any)) *App {
	a := &App{folder: folder, emit: emit, tun: tun, status: off, delays: map[string]int64{}, shown: make(chan struct{}, 1)}
	data, err := neko.Load(a.file("neko.json"))
	if err != nil {
		a.message = err.Error()
	}
	a.data = data
	engine.KeepErrors(a.file("errors.log"))
	return a
}

func (a *App) file(name string) string { return filepath.Join(a.folder, name) }

// serverView is what the window shows of a server.
type serverView struct {
	neko.Server
	Summary string `json:"summary"`
	Decoy   string `json:"decoy"`
	// Plain is set when neither TLS nor another encryption protects the traffic to the server.
	Plain bool   `json:"plain"`
	Delay *int64 `json:"delay"`
}

type state struct {
	Servers       []serverView        `json:"servers"`
	Subscriptions []neko.Subscription `json:"subscriptions"`
	Selected      string              `json:"selected"`
	Settings      neko.Settings       `json:"settings"`
	Status        string              `json:"status"`
	Message       string              `json:"message"`
	Autostart     bool                `json:"autostart"`
	Version       string              `json:"version"`
	Core          string              `json:"core"`
	LAN           string              `json:"lanAddress"`
	Account       *accountView        `json:"account"`
	// Since is when the tunnel started, in milliseconds since 1970.
	Since  int64         `json:"since"`
	Update *neko.Release `json:"update"`
}

func (a *App) state() state {
	autostart, lan := autostartOn(), lanAddress()
	a.mu.Lock()
	defer a.mu.Unlock()
	s := state{Servers: []serverView{}, Subscriptions: append([]neko.Subscription{}, a.data.Subscriptions...), Selected: a.data.Selected, Settings: a.data.Settings,
		Status: a.status, Message: a.message, Autostart: autostart, Version: version, Core: engine.Version(), LAN: lan, Account: a.accountView(), Since: a.since.UnixMilli(), Update: a.release}
	for _, server := range a.data.Servers {
		view := serverView{Server: server, Summary: server.Summary(), Decoy: neko.SpoofName(&server, a.data.Settings.AutoSpoof), Plain: server.Plain()}
		if ms, ok := a.delays[server.ID]; ok {
			view.Delay = &ms
		}
		s.Servers = append(s.Servers, view)
	}
	return s
}

func (a *App) changed() { a.emit("state", a.state()) }

func (a *App) setStatus(status string, problem error) {
	a.mu.Lock()
	a.status, a.message = status, ""
	if problem != nil {
		a.message = problem.Error()
	}
	a.mu.Unlock()
	a.changed()
}

// edit changes the stored data and writes it.
func (a *App) edit(change func(*neko.Data) error) error {
	a.mu.Lock()
	err := change(a.data)
	if err == nil {
		err = a.data.Save(a.file("neko.json"))
	}
	a.mu.Unlock()
	a.changed()
	return err
}

func (a *App) current() (neko.Server, neko.Settings, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if s := a.data.Server(a.data.Selected); s != nil {
		return *s, a.data.Settings, nil
	}
	return neko.Server{}, a.data.Settings, errNoServer
}

// inUse is what the tunnel has to use: one server, or several together.
func (a *App) inUse() ([]neko.Server, neko.Settings, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	servers := a.data.InUse()
	if len(servers) == 0 {
		return nil, a.data.Settings, errNoServer
	}
	return servers, a.data.Settings, nil
}

// tunnelKey changes when a running tunnel has to be built again.
func tunnelKey(servers []neko.Server, settings neko.Settings) string {
	return strconv.Itoa(len(servers)) + settings.TunnelKey()
}

func (a *App) isOn() bool {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.status == on || a.status == recovering
}

func (a *App) Connect() error {
	a.work.Lock()
	defer a.work.Unlock()
	if a.isOn() {
		return nil
	}
	return a.start()
}

// start builds the tunnel. The caller holds work.
func (a *App) start() error {
	servers, settings, err := a.inUse()
	if err != nil {
		a.setStatus(off, err)
		return err
	}
	a.setStatus(connecting, nil)
	config, err := neko.TunnelConfig(servers, settings, a.tun)
	if err != nil {
		a.setStatus(off, err)
		return err
	}
	if err := a.engine.Start(config); err != nil {
		engine.Note(err)
		a.setStatus(off, errStart)
		return errStart
	}
	ctx, cancel := context.WithCancel(context.Background())
	a.mu.Lock()
	a.running, a.stop, a.since = tunnelKey(servers, settings), cancel, time.Now()
	a.mu.Unlock()
	if err := a.engine.Answers(settings.TestURL, 10*time.Second); err == nil {
		a.setStatus(on, nil)
	} else {
		engine.Note(err)
		a.setStatus(on, errNoAnswer)
	}
	go a.watch(ctx)
	return nil
}

func (a *App) Disconnect() {
	a.work.Lock()
	defer a.work.Unlock()
	if !a.isOn() {
		return
	}
	a.setStatus(stopping, nil)
	a.halt()
	a.setStatus(off, nil)
}

func (a *App) halt() {
	a.mu.Lock()
	stop := a.stop
	a.mu.Unlock()
	if stop != nil {
		stop()
	}
	a.engine.Stop()
}

// apply has a running tunnel use the chosen servers and the settings.
func (a *App) apply() error {
	a.work.Lock()
	defer a.work.Unlock()
	if !a.isOn() {
		return nil
	}
	servers, settings, err := a.inUse()
	if err != nil {
		a.halt()
		a.setStatus(off, err)
		return err
	}
	a.mu.Lock()
	same := a.running == tunnelKey(servers, settings)
	a.mu.Unlock()
	if !same {
		a.halt()
		return a.start()
	}
	if err := a.replace(servers, settings); err != nil {
		a.halt()
		a.setStatus(off, err)
		return err
	}
	if failure := a.engine.Answers(settings.TestURL, 10*time.Second); failure != nil {
		engine.Note(failure)
		err = errNoAnswer
	}
	a.setStatus(on, err)
	return nil
}

func (a *App) replace(servers []neko.Server, settings neko.Settings) error {
	config, err := neko.ServersConfig(servers, settings)
	if err == nil {
		err = a.engine.Replace(config)
	}
	return err
}

// watch reports the traffic and restores the connection when nothing comes back any more.
// setHidden tells whether the window is only in the notification area.
func (a *App) setHidden(hidden bool) {
	a.hidden.Store(hidden)
	if hidden {
		go debug.FreeOSMemory()
		return
	}
	select {
	case a.shown <- struct{}{}:
	default:
	}
}

func (a *App) watch(ctx context.Context) {
	// Once a second only while somebody sees the numbers.
	const beat, hiddenBeat = time.Second, 5 * time.Second
	var stall neko.Stall
	// Reading the configuration and the lists of domains leaves a lot behind.
	time.AfterFunc(5*time.Second, debug.FreeOSMemory)
	timer := time.NewTimer(beat)
	defer timer.Stop()
	last := time.Now().Round(0)
	lastSent, lastReceived := a.engine.Traffic()
	for {
		select {
		case <-ctx.Done():
			return
		case <-a.shown:
		case <-timer.C:
		}
		if a.hidden.Load() {
			timer.Reset(hiddenBeat)
		} else {
			timer.Reset(beat)
		}
		// Without the monotonic clock, which may stand still while the computer sleeps.
		now := time.Now().Round(0)
		slept := now.Sub(last) > 15*time.Second
		seconds := max(now.Sub(last).Seconds(), 1)
		last = now
		sent, received := a.engine.Traffic()
		a.emit("traffic", map[string]int64{"sent": sent, "received": received, "up": int64(float64(sent-lastSent) / seconds), "down": int64(float64(received-lastReceived) / seconds)})
		lastSent, lastReceived = sent, received

		servers, settings, err := a.inUse()
		if err != nil || !settings.AutoRecover || !stall.Step(sent, received, now, slept) {
			continue
		}
		// A second try, so that one lost packet does not cut every connection of every program.
		failure := a.engine.Answers(settings.TestURL, 8*time.Second)
		if failure != nil && ctx.Err() == nil {
			failure = a.engine.Answers(settings.TestURL, 8*time.Second)
		}
		if ctx.Err() != nil {
			return
		}
		if failure != nil {
			engine.Note(failure)
		}
		wasInTrouble := stall.InTrouble()
		if stall.Finished(failure == nil, now) {
			if !a.recover(ctx, servers, settings) {
				return
			}
		} else if wasInTrouble {
			a.finishRecovery(ctx)
		}
	}
}

func (a *App) recover(ctx context.Context, servers []neko.Server, settings neko.Settings) bool {
	a.work.Lock()
	defer a.work.Unlock()
	if ctx.Err() != nil {
		return false
	}
	a.setStatus(recovering, nil)
	if err := a.replace(servers, settings); err != nil {
		engine.Note(err)
	}
	return true
}

func (a *App) finishRecovery(ctx context.Context) {
	a.work.Lock()
	defer a.work.Unlock()
	if ctx.Err() == nil {
		a.setStatus(on, nil)
	}
}

func (a *App) selectServer(id string) error {
	if a.isOn() {
		// A server that cannot be used must not end a tunnel that works.
		a.mu.Lock()
		server, settings := a.data.Server(id), a.data.Settings
		var config string
		err := errNoServer
		if server != nil {
			config, err = neko.ProxyConfig(server, settings, false)
		}
		a.mu.Unlock()
		if err == nil {
			err = engine.Check(config)
		}
		if err != nil {
			return err
		}
	}
	err := a.edit(func(d *neko.Data) error {
		if d.Server(id) == nil {
			return errNoServer
		}
		d.Selected = id
		return nil
	})
	if err != nil {
		return err
	}
	return a.apply()
}

// together has the servers share the connections, and uses them at once. No servers ends that.
func (a *App) together(ids []string) error {
	a.mu.Lock()
	settings := a.data.Settings
	var servers []neko.Server
	for _, s := range a.data.Servers {
		if slices.Contains(ids, s.ID) {
			servers = append(servers, s)
		}
	}
	a.mu.Unlock()
	if len(ids) > 0 && len(servers) < 2 {
		return errTogether
	}
	// One that cannot be used must not end a tunnel that works.
	for i := range servers {
		config, err := neko.ProxyConfig(&servers[i], settings, false)
		if err == nil {
			err = engine.Check(config)
		}
		if err != nil {
			return err
		}
	}
	before, _, _ := a.inUse()
	err := a.edit(func(d *neko.Data) error {
		d.Settings.Together = ids
		if len(ids) > 0 && !slices.Contains(ids, d.Selected) {
			d.Selected = servers[0].ID
		}
		return nil
	})
	if err != nil {
		return err
	}
	return a.applyIfChanged(before)
}

// add takes share links, or the address of a subscription.
func (a *App) add(text string) error {
	text = strings.TrimSpace(text)
	if !strings.HasPrefix(strings.ToLower(text), "http") {
		found := neko.ParseLinks(text)
		if len(found) == 0 {
			return errUnread
		}
		return a.edit(func(d *neko.Data) error {
			if d.Add(found) == 0 {
				return errKnown
			}
			return nil
		})
	}
	if !strings.HasPrefix(strings.ToLower(text), "https://") {
		return errNotHTTPS
	}
	a.mu.Lock()
	known := slices.ContainsFunc(a.data.Subscriptions, func(s neko.Subscription) bool { return s.URL == text })
	a.mu.Unlock()
	if known {
		return errKnownSub
	}
	name, _, _ := strings.Cut(text[len("https://"):], "/")
	return a.refresh(neko.Subscription{ID: neko.NewID(), Name: name, URL: text})
}

func (a *App) refresh(sub neko.Subscription) error {
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	found, err := neko.Download(ctx, &sub)
	if err != nil {
		return err
	}
	before, _, _ := a.inUse()
	if err := a.edit(func(d *neko.Data) error { d.Replace(sub, found); return nil }); err != nil {
		return err
	}
	return a.applyIfChanged(before)
}

func (a *App) refreshByID(id string) error {
	a.mu.Lock()
	at := slices.IndexFunc(a.data.Subscriptions, func(s neko.Subscription) bool { return s.ID == id })
	var sub neko.Subscription
	if at >= 0 {
		sub = a.data.Subscriptions[at]
	}
	a.mu.Unlock()
	if at < 0 {
		return neko.ErrDownload
	}
	return a.refresh(sub)
}

func (a *App) applyIfChanged(before []neko.Server) error {
	after, _, _ := a.inUse()
	if !slices.EqualFunc(before, after, func(b, c neko.Server) bool { return b.ID == c.ID && b.Same(&c) }) {
		return a.apply()
	}
	return nil
}

func (a *App) editServer(changed neko.Server) error {
	changed.Address, changed.Name = strings.TrimSpace(changed.Address), strings.TrimSpace(changed.Name)
	if changed.Address == "" || changed.Port < 1 || changed.Port > 65535 {
		return errAddress
	}
	if _, err := neko.ProxyConfig(&changed, neko.DefaultSettings(), false); err != nil {
		return err
	}
	before, _, _ := a.inUse()
	err := a.edit(func(d *neko.Data) error {
		s := d.Server(changed.ID)
		if s == nil {
			return errNoServer
		}
		changed.Sub = s.Sub
		*s = changed
		return nil
	})
	if err != nil {
		return err
	}
	return a.applyIfChanged(before)
}

// changeAddress gives several servers another address and tells how many were changed.
func (a *App) changeAddress(ids []string, input string) (int, error) {
	address, ok := neko.ParseAddress(input)
	if !ok {
		return 0, errNewPlace
	}
	before, settings, _ := a.inUse()
	for _, s := range before {
		// One that cannot be used at the new address must not end a tunnel that works.
		if !slices.Contains(ids, s.ID) {
			continue
		}
		s = s.WithAddress(address)
		config, err := neko.ProxyConfig(&s, settings, false)
		if err == nil {
			err = engine.Check(config)
		}
		if err != nil {
			return 0, err
		}
	}
	count := 0
	err := a.edit(func(d *neko.Data) error {
		for i, s := range d.Servers {
			if slices.Contains(ids, s.ID) {
				d.Servers[i] = s.WithAddress(address)
				// Measured on the old address.
				delete(a.delays, s.ID)
				count++
			}
		}
		return nil
	})
	if err != nil {
		return 0, err
	}
	return count, a.applyIfChanged(before)
}

// openSite shows the website a subscription comes from.
func (a *App) openSite(id string) error {
	a.mu.Lock()
	at := slices.IndexFunc(a.data.Subscriptions, func(s neko.Subscription) bool { return s.ID == id })
	address := ""
	if at >= 0 {
		address = a.data.Subscriptions[at].URL
	}
	a.mu.Unlock()
	site, err := url.Parse(address)
	if err != nil || site.Scheme != "https" || site.Hostname() == "" {
		return neko.ErrDownload
	}
	return browse("https://" + site.Host)
}

// measure times new connections to the servers, a few servers at a time.
func (a *App) measure(ids []string) error {
	a.mu.Lock()
	settings := a.data.Settings
	var servers []neko.Server
	for _, id := range ids {
		if s := a.data.Server(id); s != nil {
			servers = append(servers, *s)
		}
	}
	a.mu.Unlock()
	places := make(chan struct{}, 6)
	var all sync.WaitGroup
	for _, server := range servers {
		all.Go(func() {
			places <- struct{}{}
			defer func() { <-places }()
			ms := int64(-1)
			if config, err := neko.ProxyConfig(&server, settings, slices.Contains(settings.Mux, server.ID)); err == nil {
				ms = engine.Measure(context.Background(), config, settings.TestURL, 1)
			} else {
				engine.Note(err)
			}
			a.mu.Lock()
			a.delays[server.ID] = ms
			a.mu.Unlock()
			a.emit("delay", map[string]any{"id": server.ID, "delay": ms})
		})
	}
	all.Wait()
	return nil
}

type tuning struct {
	Plain int64 `json:"plain"`
	Mux   int64 `json:"mux"`
	UseIt bool  `json:"useIt"`
	// Possible is false for servers that cannot use mux.
	Possible bool `json:"possible"`
}

// tune measures the selected server without and with mux and keeps the faster way.
func (a *App) tune() (tuning, error) {
	server, settings, err := a.current()
	if err != nil {
		return tuning{}, err
	}
	if !server.SupportsMux() {
		return tuning{}, nil
	}
	result := tuning{Possible: true}
	for _, mux := range []bool{false, true} {
		config, err := neko.ProxyConfig(&server, settings, mux)
		if err != nil {
			return tuning{}, err
		}
		ms := engine.Measure(context.Background(), config, settings.TestURL, 3)
		if mux {
			result.Mux = ms
		} else {
			result.Plain = ms
		}
	}
	if result.Plain < 0 && result.Mux < 0 {
		return result, errNoAnswer
	}
	result.UseIt = neko.MuxIsBetter(result.Plain, result.Mux)
	was := slices.Contains(settings.Mux, server.ID)
	err = a.edit(func(d *neko.Data) error {
		d.Settings.Mux = slices.DeleteFunc(slices.Clone(d.Settings.Mux), func(id string) bool { return id == server.ID })
		if result.UseIt {
			d.Settings.Mux = append(d.Settings.Mux, server.ID)
		}
		return nil
	})
	if err == nil && was != result.UseIt {
		err = a.apply()
	}
	return result, err
}

func (a *App) saveSettings(changed neko.Settings) error {
	a.mu.Lock()
	before := a.data.Settings
	a.mu.Unlock()
	changed.Mux, changed.Together = before.Mux, before.Together
	changed.DirectApps = slices.DeleteFunc(changed.DirectApps, func(name string) bool { return strings.TrimSpace(name) == "" })
	if changed.TestURL == "" {
		changed.TestURL = neko.DefaultSettings().TestURL
	}
	if err := a.edit(func(d *neko.Data) error { d.Settings = changed; return nil }); err != nil {
		return err
	}
	if changed.TunnelKey() != before.TunnelKey() || changed.Fragment != before.Fragment || changed.AutoSpoof != before.AutoSpoof {
		return a.apply()
	}
	return nil
}

const pictureLimit = 20 << 20

// picture returns the background as a data URL, or "".
func (a *App) picture() string {
	raw, err := os.ReadFile(a.file("background.jpg"))
	if err != nil {
		return ""
	}
	return dataURL(raw)
}

func dataURL(raw []byte) string {
	return "data:" + http.DetectContentType(raw) + ";base64," + base64.StdEncoding.EncodeToString(raw)
}

// savePicture stores what the window made of the chosen picture; "" removes it.
func (a *App) savePicture(url string) error {
	if url == "" {
		if err := os.Remove(a.file("background.jpg")); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
		return nil
	}
	raw, err := base64.StdEncoding.DecodeString(strings.TrimPrefix(url, "data:image/jpeg;base64,"))
	if err != nil || http.DetectContentType(raw) != "image/jpeg" {
		return errNoPicture
	}
	if err := os.MkdirAll(a.folder, 0o700); err != nil {
		return err
	}
	return os.WriteFile(a.file("background.jpg"), raw, 0o600)
}

func (a *App) fetchPicture(url string) (string, error) {
	if !strings.HasPrefix(strings.ToLower(url), "https://") {
		return "", errNoPicture
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	raw, _, err := neko.Fetch(ctx, url, pictureLimit)
	if err != nil {
		return "", err
	}
	if !strings.HasPrefix(http.DetectContentType(raw), "image/") {
		return "", errNoPicture
	}
	return dataURL(raw), nil
}

// lanAddress is where other devices of the local network find this computer.
func lanAddress() string {
	addresses, _ := net.InterfaceAddrs()
	for _, address := range addresses {
		if ip, ok := address.(*net.IPNet); ok && ip.IP.To4() != nil && ip.IP.IsPrivate() && ip.IP.String() != neko.TunAddress {
			return ip.IP.String()
		}
	}
	return ""
}

// Call runs a method for the window. It may take long and must not run on the window's thread.
func (a *App) Call(method string, raw string) (any, error) {
	var text string
	if err := json.Unmarshal([]byte(raw), &text); err != nil {
		text = ""
	}
	switch method {
	case "state":
		return a.state(), nil
	case "connect":
		return nil, a.Connect()
	case "disconnect":
		a.Disconnect()
		return nil, nil
	case "select":
		return nil, a.selectServer(text)
	case "add":
		return nil, a.add(text)
	case "delete", "deleteSubscription":
		before, _, _ := a.inUse()
		err := a.edit(func(d *neko.Data) error {
			if method == "delete" {
				d.Delete(text)
			} else {
				d.DeleteSubscription(text)
			}
			return nil
		})
		if err != nil {
			return nil, err
		}
		return nil, a.applyIfChanged(before)
	case "refresh":
		return nil, a.refreshByID(text)
	case "edit":
		var server neko.Server
		if err := json.Unmarshal([]byte(raw), &server); err != nil {
			return nil, err
		}
		return nil, a.editServer(server)
	case "link":
		a.mu.Lock()
		defer a.mu.Unlock()
		if s := a.data.Server(text); s != nil {
			return s.Link(), nil
		}
		return nil, errNoServer
	case "measure":
		var ids []string
		if err := json.Unmarshal([]byte(raw), &ids); err != nil {
			return nil, err
		}
		return nil, a.measure(ids)
	case "together":
		ids := []string{}
		if err := json.Unmarshal([]byte(raw), &ids); err != nil {
			return nil, err
		}
		return nil, a.together(ids)
	case "tune":
		return a.tune()
	case "settings":
		var settings neko.Settings
		if err := json.Unmarshal([]byte(raw), &settings); err != nil {
			return nil, err
		}
		return nil, a.saveSettings(settings)
	case "autostart":
		err := setAutostart(raw == "true")
		a.changed()
		return nil, err
	case "picture":
		return a.picture(), nil
	case "savePicture":
		return nil, a.savePicture(text)
	case "fetchPicture":
		return a.fetchPicture(text)
	case "logs":
		return engine.ReadLog(), nil
	case "clearLogs":
		engine.ClearLogs()
		return nil, nil
	case "saveLog":
		return a.saveLog(text)
	case "website":
		return nil, browse("https://nekovpn.org")
	case "site":
		return nil, a.openSite(text)
	case "address":
		var change struct {
			IDs     []string `json:"ids"`
			Address string   `json:"address"`
		}
		if err := json.Unmarshal([]byte(raw), &change); err != nil {
			return nil, err
		}
		return a.changeAddress(change.IDs, change.Address)
	case "signIn":
		var in struct{ Username, Password, OTP string }
		if err := json.Unmarshal([]byte(raw), &in); err != nil {
			return nil, err
		}
		return a.signIn(in.Username, in.Password, in.OTP)
	case "signOut":
		return nil, a.signOut(text == "all")
	case "sync":
		return a.sync()
	case "orders":
		return a.orders("orders?offset=" + url.QueryEscape(text))
	case "order":
		return a.orders("order?id=" + url.QueryEscape(text))
	case "setAvatar":
		var in struct{ Kind, Val string }
		if err := json.Unmarshal([]byte(raw), &in); err != nil {
			return nil, err
		}
		return nil, a.setAvatar(in.Kind, strings.TrimSpace(in.Val))
	case "saveAvatar":
		return a.saveAvatar(text)
	case "update":
		return nil, a.installUpdate()
	case "later":
		a.later()
		return nil, nil
	case "releases":
		return nil, browse(neko.ReleasePage)
	case "avatar":
		return a.avatar(), nil
	case "syncIfOld":
		return nil, a.syncIfOld()
	case "portal":
		return nil, browse(neko.Portal)
	case "pip":
		return nil, pip()
	}
	return nil, errors.New("unknown method " + method)
}
