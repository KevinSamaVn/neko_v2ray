package neko

import (
	"context"
	"encoding/base64"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestFindSubscription(t *testing.T) {
	const link = "https://a.example/s?token=1&flag=x"
	const encoded = "https%3A%2F%2Fa.example%2Fs%3Ftoken%3D1%26flag%3Dx"
	for text, name := range map[string]string{
		"\u200b " + link + " \r\n":                                   "a.example",
		"Link: " + link + ".":                                        "a.example",
		link + "#Gói [VIP] 50%":                                      "Gói [VIP] 50%",
		"clash://install-config?url=" + encoded + "#My%20plan":       "My plan",
		"v2rayng://install-config?url=" + link:                       "a.example",
		"hiddify://import/" + link + "#VN":                           "VN",
		"sub://" + base64.StdEncoding.EncodeToString([]byte(link)):   "a.example",
		"vless://id@h:443?path=https://x.example/\n" + link + "#Two": "Two",
	} {
		if got, n := FindSubscription(text); got != link || n != name {
			t.Errorf("%q: %q, %q", text, got, n)
		}
	}
	if got, _ := FindSubscription("http://1.2.3.4:2096/sub/x"); got != "http://1.2.3.4:2096/sub/x" {
		t.Error(got)
	}
	for _, text := range []string{"", "hello", "https://", "vless://id@h:443?path=https://x.example/", `{"dns": "https://1.1.1.1/dns-query"}`} {
		if got, _ := FindSubscription(text); got != "" {
			t.Errorf("%q: %q", text, got)
		}
	}
}

func TestDownloadAsksUnderAnotherName(t *testing.T) {
	asked := 0
	site := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if asked++; r.UserAgent() == agents[0] {
			http.Error(w, "unknown app", http.StatusForbidden)
			return
		}
		_, _ = w.Write([]byte("trojan://p@h.example:443#a"))
	}))
	defer site.Close()
	if found, err := Download(context.Background(), &Subscription{URL: site.URL}); err != nil || len(found) != 1 || asked != 2 {
		t.Fatal(found, err, asked)
	}
}
