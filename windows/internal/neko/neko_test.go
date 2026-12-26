package neko

import (
	"encoding/base64"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"
)

const id = "12345678-1234-1234-1234-1234567890ab"

func one(t *testing.T, link string) Server {
	t.Helper()
	found := ParseLinks(link)
	if len(found) != 1 {
		t.Fatalf("%d servers in %s", len(found), link)
	}
	return found[0]
}

func TestLinks(t *testing.T) {
	links := []string{
		"vless://" + id + "@a.example.com:443?type=ws&security=tls&path=%2Fneko%3Fed%3D2048&host=h.example.com&sni=s.example.com&spoof=m.example.org&spoofTTL=7#🇻🇳 Neko 1",
		"vless://" + id + "@[2001:db8::1]:443?type=xhttp&security=reality&pbk=k&sid=1&extra=%7B%22a%22%3A1%7D#v6",
		"trojan://p%40ss%3Aword@a.example.com:443#t",
		"ss://" + base64.RawURLEncoding.EncodeToString([]byte("aes-128-gcm:se:cret")) + "@1.2.3.4:8388#ss",
		"ss://" + base64.StdEncoding.EncodeToString([]byte("aes-128-gcm:se@cret@1.2.3.4:8388")) + "#old",
		"vmess://" + base64.StdEncoding.EncodeToString([]byte(`{"ps":"vm","add":"a.example.com","port":443,"id":"`+id+`","net":"grpc","path":"svc","type":"multi","tls":"tls","spoof":"m.example.org"}`)),
	}
	for _, link := range links {
		s := one(t, link)
		again := one(t, s.Link())
		if !s.Same(&again) {
			t.Errorf("changed by writing and reading:\n%+v\n%+v", s, again)
		}
	}
	if s := one(t, links[0]); s.Name != "🇻🇳 Neko 1" || s.Options["path"] != "/neko?ed=2048" || SpoofName(&s, false) != "m.example.org" {
		t.Errorf("%+v", s)
	}
	if s := one(t, links[4]); s.Secret != "se@cret" || s.Address != "1.2.3.4" {
		t.Errorf("%+v", s)
	}
	if s := one(t, links[5]); s.Options["serviceName"] != "svc" || s.Options["mode"] != "multi" || s.Method != "auto" {
		t.Errorf("%+v", s)
	}
	all := base64.StdEncoding.EncodeToString([]byte(strings.Join(links, "\r\n") + "\nhysteria2://x@y:1\n\n"))
	if n := len(ParseLinks(all)); n != len(links) {
		t.Errorf("%d servers in base64", n)
	}
	for _, bad := range []string{"", "vless://", "vless://x", "vless://x@y", "vless://x@y:0", "vless://x@y:99999", "vmess://e30", "ss://@@:1", "://", "trojan://@h:1"} {
		if found := ParseLinks(bad); len(found) != 0 {
			t.Errorf("%q gave %+v", bad, found)
		}
	}
}

func TestSpoof(t *testing.T) {
	base := "vless://" + id + "@connect.example.com:443?type=ws&security="
	for _, c := range []struct {
		link string
		auto bool
		want string
		fail bool
	}{
		{base + "tls&sni=real.example.net", false, "", false},
		{base + "tls&sni=real.example.net", true, "connect.example.com", false},
		{base + "tls", true, "", false}, // the same name
		{base + "tls&sni=real.example.net&spoof=m.example.org", true, "m.example.org", false},
		{base + "tls&sni=real.example.net&spoof=real.example.net", false, "", true},
		{base + "tls&sni=real.example.net&spoof=nonsense", false, "", true},
		{base + "reality&sni=real.example.net&spoof=m.example.org", false, "", true},
		{base + "tls&sni=real.example.net&spoof=m.example.org&alpn=h3", false, "", true},
	} {
		s := one(t, c.link)
		config, err := ProxyConfig(&s, Settings{AutoSpoof: c.auto, Fragment: true}, false)
		if c.link == base+"reality&sni=real.example.net&spoof=m.example.org" {
			// REALITY sends its own cover name; nothing to spoof and nothing to refuse.
			c.fail = false
		}
		if (err != nil) != c.fail {
			t.Errorf("%s: %v", c.link, err)
			continue
		}
		if has := strings.Contains(config, `"spoof":"`+c.want+`"`); has != (c.want != "") {
			t.Errorf("%s: %s", c.link, config)
		}
		if err == nil && strings.Contains(config, "fragment") != (c.want == "") {
			t.Errorf("fragment and decoy together: %s", config)
		}
	}
}

func TestPreset(t *testing.T) {
	base := "vless://" + id + "@WWW.speedtest.net:443?type=ws&security="
	for link, want := range map[string]string{
		base + "tls&sni=real.example.net":                                             `"spoof":"www.speedtest.net","spoofMethod":"decoy222","spoofTTL":1`,
		base + "tls&sni=real.example.net&spoofTTL=9":                                  `"spoofTTL":1`,
		base + "tls&sni=real.example.net&spoof=m.example.org&spoofTTL=9":              `"spoof":"m.example.org","spoofMethod":"decoy222","spoofTTL":9`,
		base + "tls&sni=real.example.net&spoofMethod=off":                             "",
		base + "tls&sni=www.speedtest.net":                                            "",
		base + "reality&sni=real.example.net&pbk=x":                                   "",
		"vless://" + id + "@speedtest.net:443?type=ws&security=tls&sni=a.example.net": "",
	} {
		s := one(t, link)
		for _, auto := range []bool{false, true} {
			if auto && s.Address == "speedtest.net" {
				continue // chosen by the setting
			}
			config, err := ProxyConfig(&s, Settings{AutoSpoof: auto}, false)
			if err != nil || !strings.Contains(config, want) || want == "" && strings.Contains(config, "spoof") {
				t.Errorf("%s: %v %s", link, err, config)
			}
		}
	}
}

func TestAddress(t *testing.T) {
	for input, want := range map[string]string{
		" www.speedtest.net. ": "www.speedtest.net", "104.16.1.1": "104.16.1.1", "[2606:4700::1]": "2606:4700::1", "2606:4700::1": "2606:4700::1",
		"": "", "https://a.com": "", "a.com:443": "", "a.com/x": "", "300.1.1.1": "", "1.2.3": "", "a b.com": "", "speedtest": "", "[a.com]": "", "fe80::1%eth0": "",
	} {
		if got, ok := ParseAddress(input); ok != (want != "") || ok && got != want {
			t.Errorf("%q: %q %v", input, got, ok)
		}
	}
	at := func(link string) Server {
		s := one(t, "vless://"+id+"@old.example.org:443?type=ws&security="+link)
		return s.WithAddress("www.speedtest.net")
	}
	if s := at("tls&sni=real.example.net&spoofMethod=off"); s.Address != "www.speedtest.net" || s.ServerName() != "real.example.net" || SpoofName(&s, false) != PresetDomain {
		t.Error(s)
	}
	if s := at("tls"); s.ServerName() != "old.example.org" {
		t.Error(s)
	}
	if s := at("tls&host=h.example.net"); s.ServerName() != "h.example.net" || s.Options["sni"] != "" {
		t.Error(s)
	}
	was := one(t, "vless://"+id+"@old.example.org:443?type=ws&security=tls")
	was.WithAddress("1.2.3.4")
	if was.Address != "old.example.org" || was.Options["sni"] != "" {
		t.Error("the original was changed")
	}
}

func TestInsecure(t *testing.T) {
	s := one(t, "trojan://p@a.example.com:443?insecure=1")
	if _, err := ProxyConfig(&s, DefaultSettings(), false); err != ErrInsecure {
		t.Error(err)
	}
	s.Options["pcs"] = strings.Repeat("ab", 32)
	if _, err := ProxyConfig(&s, DefaultSettings(), false); err != nil {
		t.Error(err)
	}
}

func TestStore(t *testing.T) {
	path := filepath.Join(t.TempDir(), "x", "neko.json")
	d, err := Load(path)
	if err != nil || !d.Settings.AutoRecover {
		t.Fatal(err)
	}
	a, b := "trojan://p@a.example.com:443#A", "trojan://p@b.example.com:443#B"
	sub := Subscription{ID: "s", URL: "https://example.com"}
	d.Replace(sub, ParseLinks(a+"\n"+b))
	d.Selected = d.Servers[1].ID
	kept := d.Selected
	d.Replace(sub, ParseLinks(b+"\n"+a))
	if d.Selected != kept || len(d.Servers) != 2 || len(d.Subscriptions) != 1 {
		t.Errorf("%+v", d)
	}
	// Same name at another address: the selection follows the name.
	d.Replace(sub, ParseLinks(a+"\n"+strings.Replace(b, "b.example", "c.example", 1)))
	if s := d.Server(d.Selected); s == nil || s.Address != "c.example.com" {
		t.Errorf("%+v", s)
	}
	if d.Add(ParseLinks(a)) != 0 {
		t.Error("added twice")
	}
	if err := d.Save(path); err != nil {
		t.Fatal(err)
	}
	if again, err := Load(path); err != nil || len(again.Servers) != 2 || again.Selected != d.Selected {
		t.Errorf("%v %+v", err, again)
	}
	d.DeleteSubscription("s")
	if len(d.Servers) != 0 || d.Selected != "" {
		t.Errorf("%+v", d)
	}
	os.WriteFile(path, []byte("{broken"), 0o600)
	if d, err := Load(path); err == nil || d.Settings.RemoteDNS != "1.1.1.1" {
		t.Error("a damaged file has to be reported and set aside")
	}
	if _, err := os.Stat(path + ".damaged"); err != nil {
		t.Error(err)
	}
}

func TestUsage(t *testing.T) {
	var s Subscription
	s.readUsage("upload=1; download=2.5e3; total=1e12; expire=1800000000; x")
	if s.Used != 2501 || s.Total != 1e12 || s.Expires != 1800000000 {
		t.Errorf("%+v", s)
	}
}

func TestStall(t *testing.T) {
	var d Stall
	now := time.Unix(1000, 0)
	at := func(seconds int) time.Time { return now.Add(time.Duration(seconds) * time.Second) }
	if d.Step(10, 10, at(0), false) || d.Step(20, 10, at(1), false) || d.Step(20, 10, at(9), false) {
		t.Error("too early")
	}
	if !d.Step(20, 10, at(10), false) {
		t.Error("nine silent seconds have to be tested")
	}
	if d.Finished(true, at(10)) || d.InTrouble() {
		t.Error("it answered")
	}
	if !d.Step(20, 10, at(12), true) || !d.Finished(false, at(12)) || !d.InTrouble() {
		t.Error("sleep")
	}
	if d.Step(20, 10, at(15), false) || !d.Step(20, 10, at(20), false) || !d.Finished(false, at(20)) {
		t.Error("pauses")
	}
	if d.Step(30, 90, at(30), false) || !d.Step(30, 90, at(35), false) || d.Finished(true, at(35)) || d.InTrouble() {
		t.Error("recovery")
	}
}

func TestInUse(t *testing.T) {
	a, b, c := "trojan://p@a.example.com:443#A", "trojan://p@b.example.com:443#B", "trojan://p@c.example.com:443#C"
	d := &Data{Settings: DefaultSettings()}
	if d.InUse() != nil {
		t.Error("nothing to use")
	}
	sub := Subscription{ID: "s"}
	d.Replace(sub, ParseLinks(a+"\n"+b+"\n"+c))
	d.Settings.Together = []string{d.Servers[0].ID, d.Servers[1].ID}
	if len(d.InUse()) != 2 {
		t.Errorf("%+v", d.InUse())
	}
	d.Selected = d.Servers[2].ID
	if used := d.InUse(); len(used) != 1 || used[0].Name != "C" {
		t.Errorf("a server outside of the group is used alone: %+v", used)
	}
	d.Selected = d.Servers[0].ID
	d.Replace(sub, ParseLinks(c+"\n"+a+"\n"+strings.Replace(b, "b.example", "new.example", 1)))
	if used := d.InUse(); len(used) != 2 || used[1].Address != "new.example.com" || len(d.Settings.Together) != 2 {
		t.Errorf("%+v", used)
	}
	d.Delete(d.InUse()[1].ID)
	if len(d.InUse()) != 1 || len(d.Settings.Together) != 1 {
		t.Errorf("%+v", d)
	}
}

func TestMatch(t *testing.T) {
	d := &Data{Settings: DefaultSettings()}
	mine := Subscription{ID: "mine", URL: "https://x.example/sub/A#name"}
	d.Replace(mine, ParseLinks("trojan://p@mine.example.com:443#M"))
	plan := func(id, url string) Plan { return Plan{ID: id, Name: id, URL: url, Used: 5, Quota: 9, Expires: 7} }
	get, gone := d.Match([]Plan{plan("1-1", "https://x.example/sub/A#other"), plan("2-1", "https://x.example/sub/B"), plan("3-1", "http://x.example/sub/C")})
	if len(get) != 1 || get[0].Plan != "2-1" || get[0].Total != 9 || len(gone) != 0 {
		t.Fatal(get, gone)
	}
	// What the user had added before is shown as the plan it is, and stays when the plan ends.
	if s := d.Subscriptions[0]; s.Plan != "1-1" || !s.Own || s.Total != 9 {
		t.Fatal(s)
	}
	d.Replace(get[0], ParseLinks("trojan://p@b.example.com:443#B"))
	d.Selected = d.Servers[1].ID
	again, _ := d.Match([]Plan{plan("2-1", "https://x.example/sub/B#x"), plan("9-1", "https://x.example/sub/N")})
	if s := d.Subscriptions[0]; s.ID != "mine" || s.Plan != "" || s.Own {
		t.Fatal(s)
	}
	if len(again) != 1 || again[0].Plan != "9-1" {
		t.Fatal("only the new plan is downloaded")
	}
	// Another UUID for the plan: the same subscription with a new address, and the selection follows by name.
	changed, _ := d.Match([]Plan{plan("2-1", "https://x.example/sub/B2")})
	if len(changed) != 1 || changed[0].ID != get[0].ID || d.Subscriptions[1].URL != "https://x.example/sub/B" {
		t.Fatal(changed, d.Subscriptions)
	}
	d.Replace(changed[0], ParseLinks("trojan://q@b.example.com:443#B"))
	if s := d.Server(d.Selected); s == nil || s.Secret != "q" {
		t.Fatal("selection lost")
	}
	d.Account = &Account{User: "a"}
	d.SignOut()
	if d.Account != nil || len(d.Subscriptions) != 1 || len(d.Servers) != 1 || d.Servers[0].Sub != "mine" {
		t.Fatal(d)
	}
}

func TestGroups(t *testing.T) {
	d := &Data{Settings: DefaultSettings()}
	link := func(name string) string { return "trojan://p@" + strings.ToLower(name) + ".example.com:443#" + name }
	d.Replace(Subscription{ID: "old", Name: "Plan", Plan: "1-1", URL: "https://x.example/1"}, ParseLinks(link("Tik")+"\n"+link("Vnpt")))
	d.Selected = d.Servers[1].ID
	plan := func(id string, keys ...string) Plan {
		p := Plan{ID: id, Name: "Plan", URL: "https://x.example/" + id, Groups: []Group{}}
		for _, key := range keys {
			p.Groups = append(p.Groups, Group{Key: key, URL: p.URL + "/" + key})
		}
		return p
	}
	get, gone := d.Match([]Plan{plan("1-1", "tiktok", "vnpt"), plan("2-1", "tiktok")})
	if len(get) != 3 || get[0].Name != "TIKTOK" || get[1].Name != "VNPT" || get[2].Name != "TIKTOK 2" || !slices.Equal(gone, []string{"old"}) {
		t.Fatal(get, gone)
	}
	d.Replace(get[0], ParseLinks(link("Tik")))
	d.Replace(get[1], ParseLinks(link("Vnpt")))
	d.Replace(get[2], ParseLinks(link("Tik")))
	if d.DropPlans(gone); len(d.Subscriptions) != 3 || d.Server(d.Selected).Name != "Vnpt" {
		t.Fatal(d)
	}
	// No server at the moment is not the end of the plan; one group that is gone is the end of that group.
	if get, gone := d.Match([]Plan{plan("1-1"), plan("2-1", "tiktok")}); len(get)+len(gone) != 0 {
		t.Fatal(get, gone)
	}
	if get, gone := d.Match([]Plan{plan("1-1", "tiktok"), plan("2-1", "tiktok")}); len(get) != 0 || len(gone) != 1 {
		t.Fatal(get, gone)
	}
}

func TestUsageKept(t *testing.T) {
	for _, c := range []struct {
		before               Subscription
		info                 string
		used, total, expires int64
	}{
		{Subscription{}, "", 0, -1, -1},
		{Subscription{}, "upload=1; download=2; total=0; expire=0", 3, 0, 0},
		{Subscription{}, "upload=1; download=2; total=9", 3, 9, -1},
		{Subscription{Used: 5, Total: 9, Expires: 7}, "upload=0; download=0; total=0; expire=0", 5, 9, 7},
		{Subscription{Plan: "1-1"}, "", 0, 0, 0},
	} {
		s := c.before
		if s.readUsage(c.info); s.Used != c.used || s.Total != c.total || s.Expires != c.expires {
			t.Error(c.info, s)
		}
	}
}

func TestRelease(t *testing.T) {
	sum := strings.Repeat("a", 64)
	raw := `{"tag_name":"Neko_v2ray_1.0.9","body":"# New\r\n- **Fast**","html_url":"https://github.com/x","assets":[
		{"name":"Android_Neko_v2ray_1.0.9_universal.apk","size":1,"digest":"sha256:` + sum + `","browser_download_url":"https://github.com/a"},
		{"name":"Windows_Neko_v2ray_1.0.9_setup.exe","size":2,"digest":"sha256:` + sum + `","browser_download_url":"https://github.com/w"}]}`
	r := ParseRelease([]byte(raw))
	if r == nil || r.Version != "1.0.9" || r.Notes != "New\n• Fast" || r.Setup != "https://github.com/w" || r.Size != 2 || r.SHA256 != sum {
		t.Fatal(r)
	}
	if ParseRelease([]byte(`{"message":"API rate limit exceeded for 1.2.3.4"}`)) != nil {
		t.Error("a refusal is no release")
	}
	if !Newer("1.0.10", "1.0.9") || Newer("1.0.8", "1.0.8") || Newer("1.0", "1.0.1") || Newer("1.0.8", "dev") {
		t.Error("versions")
	}
}
