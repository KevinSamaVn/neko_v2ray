package neko

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"slices"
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

// Avatar is what the website shows for the account: the pixel cat of Seed, or the picture named by Image.
type Avatar struct {
	Seed  string `json:"seed"`
	Image string `json:"image"`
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
}

// PortalAnswer is what the portal says. Plans is nil while it cannot tell, which is not "no plans".
type PortalAnswer struct {
	Token string `json:"token"`
	User  struct {
		Username string `json:"username"`
		Name     string `json:"name"`
		Avatar   Avatar `json:"avatar"`
	} `json:"user"`
	Plans   *[]Plan `json:"plans"`
	Ended   []Ended `json:"ended"`
	NeedOTP bool    `json:"need_otp"`
	Login   bool    `json:"login"`
	Error   string  `json:"error"`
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

// Match brings the subscriptions of the account in step with its plans. A subscription with the address
// of a plan is that plan, whoever added it; what the user added stays when the plan ends. It returns
// those whose servers have to be downloaded, and how many are gone.
func (d *Data) Match(plans []Plan) (download []Subscription, gone int) {
	known := func(id string) bool { return slices.ContainsFunc(plans, func(p Plan) bool { return p.ID == id }) }
	for _, p := range plans {
		if !p.Usable() {
			continue
		}
		at := slices.IndexFunc(d.Subscriptions, func(s Subscription) bool { return s.Plan == p.ID })
		if at < 0 {
			at = slices.IndexFunc(d.Subscriptions, func(s Subscription) bool { return bareURL(s.URL) == bareURL(p.URL) && !known(s.Plan) })
		}
		if at < 0 {
			download = append(download, Subscription{ID: NewID(), Name: p.Name, URL: p.URL, Plan: p.ID, Used: p.Used, Total: p.Quota, Expires: p.Expires})
			continue
		}
		s := &d.Subscriptions[at]
		s.Own = s.Own || s.Plan == ""
		s.Plan, s.Used, s.Total, s.Expires = p.ID, p.Used, p.Quota, p.Expires
		if bareURL(s.URL) != bareURL(p.URL) {
			// The old address stays until the new one has brought its servers, so a failure is tried again.
			fresh := *s
			fresh.URL = p.URL
			download = append(download, fresh)
		}
	}
	for _, s := range slices.Clone(d.Subscriptions) {
		switch {
		case s.Plan == "" || known(s.Plan):
		case s.Own:
			at := slices.IndexFunc(d.Subscriptions, func(o Subscription) bool { return o.ID == s.ID })
			d.Subscriptions[at].Plan, d.Subscriptions[at].Own = "", false
		default:
			d.DeleteSubscription(s.ID)
			gone++
		}
	}
	return download, gone
}

// Usable tells whether the app can take the plan in.
func (p Plan) Usable() bool { return p.ID != "" && strings.HasPrefix(p.URL, "https://") }

// SignOut forgets the account and the plans that came from it.
func (d *Data) SignOut() {
	d.Match(nil)
	d.Account = nil
}
