package neko

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"time"
)

var (
	ErrEmpty    = errors.New("Link không có máy chủ nào app đọc được.")
	ErrTooLarge = errors.New("Nội dung link quá lớn.")
	ErrDownload = errors.New("Không tải được link này.")
)

func NewID() string {
	id := make([]byte, 8)
	rand.Read(id)
	return hex.EncodeToString(id)
}

type Subscription struct {
	ID      string    `json:"id"`
	Name    string    `json:"name"`
	URL     string    `json:"url"`
	Updated time.Time `json:"updated"`
	Used    int64     `json:"used"`
	// Total is 0 without a limit. Expires is a Unix time, 0 while the plan is not activated. Both are -1
	// when the panel does not tell.
	Total   int64 `json:"total"`
	Expires int64 `json:"expires"`
	// Plan is the plan of the account this belongs to, empty when the user added it.
	Plan string `json:"plan,omitempty"`
	// Own is set when the user had added it before the account was known, so it stays when the plan or the account goes.
	Own bool `json:"own,omitempty"`
}

// Data is everything the app keeps.
type Data struct {
	Servers       []Server       `json:"servers"`
	Subscriptions []Subscription `json:"subscriptions"`
	Selected      string         `json:"selected"`
	Settings      Settings       `json:"settings"`
	Account       *Account       `json:"account,omitempty"`
}

// Load reads the file. A setting that an older version did not write keeps its default.
func Load(path string) (*Data, error) {
	d := &Data{Settings: DefaultSettings()}
	raw, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return d, nil
	}
	if err == nil {
		err = json.Unmarshal(raw, d)
	}
	if err != nil {
		// Kept aside, so that a damaged file is not overwritten.
		_ = os.Rename(path, path+".damaged")
		return &Data{Settings: DefaultSettings()}, err
	}
	return d, nil
}

func (d *Data) Save(path string) error {
	raw, err := json.MarshalIndent(d, "", " ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	if err := os.WriteFile(path+".new", raw, 0o600); err != nil {
		return err
	}
	return os.Rename(path+".new", path)
}

func (d *Data) Server(id string) *Server {
	if i := slices.IndexFunc(d.Servers, func(s Server) bool { return s.ID == id }); i >= 0 {
		return &d.Servers[i]
	}
	return nil
}

// InUse is the selected server, or all that work together with it.
func (d *Data) InUse() []Server {
	var together []Server
	for _, s := range d.Servers {
		if slices.Contains(d.Settings.Together, s.ID) {
			together = append(together, s)
		}
	}
	if len(together) > 1 && slices.Contains(d.Settings.Together, d.Selected) {
		return together
	}
	if s := d.Server(d.Selected); s != nil {
		return []Server{*s}
	}
	return nil
}

// tidy forgets what is kept about servers that are gone.
func (d *Data) tidy() {
	gone := func(id string) bool { return d.Server(id) == nil }
	d.Settings.Mux = slices.DeleteFunc(slices.Clone(d.Settings.Mux), gone)
	d.Settings.Together = slices.DeleteFunc(slices.Clone(d.Settings.Together), gone)
}

func (d *Data) fixSelection(name string) {
	if d.Server(d.Selected) != nil {
		return
	}
	d.Selected = ""
	for _, s := range d.Servers {
		if s.Name == name || d.Selected == "" {
			d.Selected = s.ID
			if s.Name == name {
				return
			}
		}
	}
}

// Add keeps the servers that are not there yet and tells how many that were.
func (d *Data) Add(found []Server) int {
	added := 0
	for _, s := range found {
		if !slices.ContainsFunc(d.Servers, func(o Server) bool { return s.Same(&o) }) {
			d.Servers = append(d.Servers, s)
			added++
		}
	}
	d.fixSelection("")
	return added
}

func (d *Data) Delete(id string) {
	d.Servers = slices.DeleteFunc(d.Servers, func(s Server) bool { return s.ID == id })
	d.tidy()
	d.fixSelection("")
}

func (d *Data) DeleteSubscription(id string) {
	d.Servers = slices.DeleteFunc(d.Servers, func(s Server) bool { return s.Sub == id })
	d.Subscriptions = slices.DeleteFunc(d.Subscriptions, func(s Subscription) bool { return s.ID == id })
	d.tidy()
	d.fixSelection("")
}

// Replace puts in what a subscription brought. Servers that did not change keep their identity, and
// with it the selection and what was measured for them. A changed server that works together with
// others is followed by its name.
func (d *Data) Replace(sub Subscription, found []Server) {
	name := ""
	if s := d.Server(d.Selected); s != nil {
		name = s.Name
	}
	for i := range found {
		found[i].Sub = sub.ID
		for _, old := range d.Servers {
			if old.Sub == sub.ID && old.Same(&found[i]) {
				found[i].ID = old.ID
				break
			}
		}
	}
	together := slices.Clone(d.Settings.Together)
	for _, old := range d.Servers {
		if old.Sub != sub.ID || !slices.Contains(together, old.ID) || slices.ContainsFunc(found, func(s Server) bool { return s.ID == old.ID }) {
			continue
		}
		if i := slices.IndexFunc(found, func(s Server) bool { return s.Name == old.Name && !slices.Contains(together, s.ID) }); i >= 0 {
			together = append(together, found[i].ID)
		}
	}
	d.Settings.Together = together
	d.Servers = append(slices.DeleteFunc(d.Servers, func(s Server) bool { return s.Sub == sub.ID }), found...)
	d.tidy()
	if i := slices.IndexFunc(d.Subscriptions, func(s Subscription) bool { return s.ID == sub.ID }); i >= 0 {
		d.Subscriptions[i] = sub
	} else {
		d.Subscriptions = append(d.Subscriptions, sub)
	}
	d.fixSelection(name)
}

// Fetch downloads a page of at most limit bytes.
func Fetch(ctx context.Context, url string, limit int64) ([]byte, http.Header, error) {
	return fetchAs(ctx, agents[0], url, limit)
}

// Panels choose the format by this name. The first gets plain share links from most; the others are
// for panels that refuse it or answer in another app's format.
var agents = []string{"v2rayNG/2.4.8 NekoV2ray-Windows", "v2rayN/7.16", "Shadowrocket/2615"}

func fetchAs(ctx context.Context, agent, url string, limit int64) ([]byte, http.Header, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return nil, nil, ErrDownload
	}
	req.Header.Set("User-Agent", agent)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return nil, nil, ErrDownload
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, nil, fmt.Errorf("%w (%d)", ErrDownload, resp.StatusCode)
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil {
		return nil, nil, ErrDownload
	}
	if int64(len(body)) > limit {
		return nil, nil, ErrTooLarge
	}
	return body, resp.Header, nil
}

// Download gets the servers of a subscription and fills in what the panel says about its use.
func Download(ctx context.Context, sub *Subscription) ([]Server, error) {
	var failure error
	for _, agent := range agents {
		body, header, err := fetchAs(ctx, agent, sub.URL, 10<<20)
		if err == nil {
			if found := ParseLinks(string(body)); len(found) > 0 {
				sub.readUsage(header.Get("Subscription-Userinfo"))
				sub.Updated = time.Now()
				return found, nil
			}
			err = ErrEmpty
		}
		if failure == nil || errors.Is(err, ErrEmpty) {
			failure = err
		}
		// no answer at all: another name changes nothing
		if err == ErrDownload {
			break
		}
	}
	return nil, failure
}

func (sub *Subscription) readUsage(info string) {
	values := map[string]int64{"total": -1, "expire": -1}
	for part := range strings.SplitSeq(info, ";") {
		key, value, _ := strings.Cut(part, "=")
		if n, err := strconv.ParseFloat(strings.TrimSpace(value), 64); err == nil && n >= 0 && n < 4e18 {
			values[strings.ToLower(strings.TrimSpace(key))] = int64(n)
		}
	}
	used, total, expires := values["upload"]+values["download"], values["total"], values["expire"]
	// A busy panel answers nothing or zeros. What it told before is nearer to the truth.
	if used == 0 && total <= 0 && expires <= 0 && (sub.Used > 0 || sub.Total > 0 || sub.Expires > 0) {
		return
	}
	// The account knows its plan better than a silent panel.
	if sub.Plan != "" && total < 0 && expires < 0 {
		return
	}
	sub.Used, sub.Total, sub.Expires = used, total, expires
}
