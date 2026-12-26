package neko

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"time"
)

// Portal is the website the account belongs to.
var Portal = "https://you.nekovpn.org"

var (
	ErrPortal    = errors.New("Không kết nối được tới you.nekovpn.org.")
	ErrSignedOut = errors.New("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại.")
	ErrBusy      = errors.New("Neko chưa xem được các gói lúc này, app sẽ thử lại sau.")
)

// Account is the customer account whose plans are kept in step. Token is sealed by the system.
type Account struct {
	User   string    `json:"user"`
	Name   string    `json:"name"`
	Token  string    `json:"token"`
	Synced time.Time `json:"synced"`
	Avatar
	Unusable []Ended `json:"unusable"`
}

// Avatar is what the website shows for the account: the pixel cat of Seed, or the picture named by Image, which
// lies at Link. Cat is the seed everyone starts with.
type Avatar struct {
	Seed  string `json:"seed"`
	Image string `json:"image"`
	Link  string `json:"link"`
	Cat   string `json:"cat"`
}

// Ended is a plan the app cannot use. Why is expired, disabled, gone or empty (the order holds no UUID).
type Ended struct {
	Name string `json:"name"`
	Why  string `json:"why"`
}

// Plan is one plan of the account that still runs. Its ID stays when the UUID is replaced.
type Plan struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	URL     string `json:"url"`
	Expires int64  `json:"expires"`
	Used    int64  `json:"used"`
	Quota   int64  `json:"quota"`
	// Groups is nil on a website that is not yet updated.
	Groups []Group `json:"groups"`
}

// Group is the servers of one mobile plan (tiktok, vnpt, viettel) with a subscription link of their own.
type Group struct {
	Key string `json:"key"`
	URL string `json:"url"`
}

// PortalAnswer is what the portal says. Plans is nil while it cannot tell, which is not "no plans".
type PortalAnswer struct {
	Token string `json:"token"`
	User  struct {
		Username string `json:"username"`
		Name     string `json:"name"`
		Avatar   Avatar `json:"avatar"`
	} `json:"user"`
	Plans *[]Plan `json:"plans"`
	// Orders and Order are for the window, which shows them as they come.
	Orders  json.RawMessage `json:"orders"`
	More    bool            `json:"more"`
	Order   json.RawMessage `json:"order"`
	Ended   []Ended         `json:"ended"`
	NeedOTP bool            `json:"need_otp"`
	Login   bool            `json:"login"`
	Error   string          `json:"error"`
}

// AskPortal calls the portal. The answer is there too when the portal refused with a reason.
func AskPortal(ctx context.Context, path, token string, body any) (*PortalAnswer, error) {
	method, content := http.MethodGet, io.Reader(nil)
	if body != nil {
		raw, _ := json.Marshal(body)
		method, content = http.MethodPost, bytes.NewReader(raw)
	}
	resp, err := callPortal(ctx, method, path, token, content)
	if err != nil {
		return nil, ErrPortal
	}
	defer resp.Body.Close()
	answer := &PortalAnswer{}
	if json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(answer) != nil {
		return nil, ErrPortal
	}
	switch {
	case resp.StatusCode == http.StatusOK:
		return answer, nil
	case answer.Login:
		return answer, ErrSignedOut
	case answer.Error != "":
		return answer, errors.New(answer.Error)
	}
	return answer, ErrPortal
}

// PortalPicture is the picture the user chose on the website.
func PortalPicture(ctx context.Context, token string) ([]byte, error) {
	resp, err := callPortal(ctx, http.MethodGet, "avatar", token, nil)
	if err != nil {
		return nil, ErrPortal
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 5<<20))
	if err != nil || resp.StatusCode != http.StatusOK || !strings.HasPrefix(http.DetectContentType(raw), "image/") {
		return nil, ErrPortal
	}
	return raw, nil
}

func callPortal(ctx context.Context, method, path, token string, content io.Reader) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, method, Portal+"/api/app/"+path, content)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Requested-With", "neko-portal")
	req.Header.Set("User-Agent", "NekoV2ray-Windows")
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	// A redirect could carry the password or the token elsewhere.
	client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	return client.Do(req)
}

func bareURL(url string) string { url, _, _ = strings.Cut(url, "#"); return url }

// byGroup makes a plan of every group, named TIKTOK, VNPT and VIETTEL. A plan without any server at the moment
// keeps what it had.
func (d *Data) byGroup(p Plan) []Plan {
	if p.Groups == nil {
		return []Plan{p}
	}
	var all []Plan
	for _, g := range p.Groups {
		one := p
		one.ID, one.Name, one.URL = p.ID+"/"+g.Key, strings.ToUpper(g.Key), g.URL
		all = append(all, one)
	}
	for _, s := range d.Subscriptions {
		if len(p.Groups) == 0 && strings.HasPrefix(s.Plan, p.ID+"/") {
			one := p
			one.ID, one.URL = s.Plan, s.URL
			all = append(all, one)
		}
	}
	if len(all) == 0 {
		return []Plan{p}
	}
	return all
}

// Match brings the subscriptions of the account in step with its plans. A subscription with the address of a
// plan is that plan, whoever added it, and what the user added stays when the plan ends. It returns those whose
// servers have to be downloaded, and those that are gone, see DropPlans.
func (d *Data) Match(answered []Plan) (download []Subscription, gone []string) {
	var plans []Plan
	for _, p := range answered {
		plans = append(plans, d.byGroup(p)...)
	}
	known := func(id string) bool { return slices.ContainsFunc(plans, func(p Plan) bool { return p.ID == id }) }
	taken := func(name string) bool {
		same := func(s Subscription) bool { return s.Name == name && (s.Own || s.Plan == "" || known(s.Plan)) }
		return slices.ContainsFunc(d.Subscriptions, same) || slices.ContainsFunc(download, same)
	}
	for _, p := range plans {
		if !p.Usable() {
			continue
		}
		at := slices.IndexFunc(d.Subscriptions, func(s Subscription) bool { return s.Plan == p.ID })
		if at < 0 {
			at = slices.IndexFunc(d.Subscriptions, func(s Subscription) bool { return bareURL(s.URL) == bareURL(p.URL) && !known(s.Plan) })
		}
		if at < 0 {
			// Someone with two plans gets "TIKTOK" and "TIKTOK 2".
			name := p.Name
			for n := 2; taken(name); n++ {
				name = p.Name + " " + strconv.Itoa(n)
			}
			download = append(download, Subscription{ID: NewID(), Name: name, URL: p.URL, Plan: p.ID, Used: p.Used, Total: p.Quota, Expires: p.Expires})
			continue
		}
		s := &d.Subscriptions[at]
		s.Own = s.Own || s.Plan == ""
		s.Plan, s.Used, s.Total, s.Expires = p.ID, p.Used, p.Quota, p.Expires
		if bareURL(s.URL) != bareURL(p.URL) {
			// The old address stays until the new one has brought servers.
			fresh := *s
			fresh.URL = p.URL
			download = append(download, fresh)
		}
	}
	for i := range d.Subscriptions {
		switch s := &d.Subscriptions[i]; {
		case s.Plan == "" || known(s.Plan):
		case s.Own:
			s.Plan, s.Own = "", false
		default:
			gone = append(gone, s.ID)
		}
	}
	return download, gone
}

// DropPlans takes subscriptions of the account away. What was chosen in them is followed to the same server in
// another one of the account, or to one of the same name.
func (d *Data) DropPlans(gone []string) {
	heir := func(id string) string {
		old := d.Server(id)
		if old == nil || !slices.Contains(gone, old.Sub) {
			return id
		}
		name := id
		for _, s := range d.Servers {
			at := slices.IndexFunc(d.Subscriptions, func(o Subscription) bool { return o.ID == s.Sub && o.Plan != "" })
			if at < 0 || slices.Contains(gone, s.Sub) {
				continue
			}
			if s.Same(old) {
				return s.ID
			}
			if name == id && s.Name == old.Name {
				name = s.ID
			}
		}
		return name
	}
	d.Selected = heir(d.Selected)
	for _, list := range []*[]string{&d.Settings.Together, &d.Settings.Mux} {
		*list = slices.Clone(*list)
		for i, id := range *list {
			(*list)[i] = heir(id)
		}
	}
	for _, id := range gone {
		d.DeleteSubscription(id)
	}
}

// Usable tells whether the app can take the plan in.
func (p Plan) Usable() bool { return p.ID != "" && strings.HasPrefix(p.URL, "https://") }

// SignOut forgets the account and the plans that came from it.
func (d *Data) SignOut() {
	_, gone := d.Match(nil)
	d.DropPlans(gone)
	d.Account = nil
}
