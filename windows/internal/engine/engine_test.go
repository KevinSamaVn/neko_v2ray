package engine

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"fmt"
	"math/big"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync"
	"testing"
	"time"

	"nekovpn.org/nekowin/internal/neko"
)

const id = "12345678-1234-1234-1234-1234567890ab"

// lab runs a server in this process and returns its link.
func lab(t *testing.T, network, path string) (link string, stop func()) {
	t.Helper()
	key, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	template := &x509.Certificate{SerialNumber: big.NewInt(1), DNSNames: []string{"lab.example.com"}, NotAfter: time.Now().Add(time.Hour)}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	private, _ := x509.MarshalPKCS8PrivateKey(key)
	text := func(kind string, der []byte) []string {
		return strings.Split(strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: kind, Bytes: der}))), "\n")
	}
	l, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := l.Addr().(*net.TCPAddr).Port
	l.Close()
	config, _ := json.Marshal(map[string]any{
		"log": map[string]any{"loglevel": "warning"},
		"inbounds": []any{map[string]any{"listen": "127.0.0.1", "port": port, "protocol": "vless",
			"settings": map[string]any{"clients": []any{map[string]any{"id": id}}, "decryption": "none"},
			"streamSettings": map[string]any{"network": network, "security": "tls", network + "Settings": map[string]any{"path": path},
				"tlsSettings": map[string]any{"certificates": []any{map[string]any{"certificate": text("CERTIFICATE", der), "key": text("PRIVATE KEY", private)}}}}}},
		"outbounds": []any{map[string]any{"protocol": "freedom", "settings": map[string]any{"finalRules": []any{map[string]any{"action": "allow"}}}}},
	})
	inst, err := load(context.Background(), string(config))
	if err != nil {
		t.Fatal(err)
	}
	if err := inst.Start(); err != nil {
		t.Fatal(err)
	}
	pin := sha256.Sum256(der)
	return fmt.Sprintf("vless://%s@127.0.0.1:%d?type=%s&security=tls&sni=lab.example.com&path=%s&pcs=%s#lab", id, port, network, url.QueryEscape(path), hex.EncodeToString(pin[:])), func() { inst.Close() }
}

func TestAccepted(t *testing.T) {
	links := []string{
		"vless://" + id + "@a.example.com:443?type=ws&security=tls&sni=s.example.com&spoof=m.example.org&spoofTTL=7&path=/x",
		"vless://" + id + "@a.example.com:443?type=xhttp&security=tls&sni=s.example.com&spoof=m.example.org&mode=packet-up&extra=%7B%22noGRPCHeader%22%3Atrue%7D",
		"vless://" + id + "@a.example.com:443?type=grpc&security=tls&serviceName=s&mode=multi",
		"vless://" + id + "@a.example.com:443?type=tcp&security=reality&flow=xtls-rprx-vision&pbk=Z84J2IelR9ch3k8VtlVhhs5ycBUlXA7wHBWcBrjqnAw&sid=6ba85179e30d4fc2&sni=www.example.com",
		"vless://" + id + "@192.168.1.9:80?type=httpupgrade&host=h.example.com",
		"vless://" + id + "@192.168.1.9:80?type=tcp&headerType=http&host=h.example.com",
		"vless://" + id + "@www.speedtest.net:443?type=ws&security=tls&sni=s.example.com&path=/x",
		"trojan://p@a.example.com:443?type=ws&alpn=http/1.1",
		"ss://" + "YWVzLTEyOC1nY206cGFzcw" + "@1.2.3.4:8388",
		"ss://2022-blake3-aes-128-gcm:MTIzNDU2Nzg5MDEyMzQ1Ng%3D%3D@1.2.3.4:8388",
	}
	servers := neko.ParseLinks(strings.Join(links, "\n"))
	if len(servers) != len(links) {
		t.Fatal(len(servers))
	}
	all := neko.DefaultSettings()
	all.BlockQUIC, all.Fragment, all.AutoSpoof, all.LAN, all.DirectApps = true, true, true, true, []string{"zalo.exe"}
	for _, s := range servers {
		for _, set := range []neko.Settings{neko.DefaultSettings(), all, {}} {
			for _, mux := range []bool{false, true} {
				if set.Mux = nil; mux {
					set.Mux = []string{s.ID}
				}
				config, err := neko.TunnelConfig([]neko.Server{s}, set, true)
				if err == nil {
					_, err = load(context.Background(), config)
				}
				if err != nil {
					t.Errorf("%s: %v", s.Link(), err)
				}
			}
		}
	}
}

func TestPlain(t *testing.T) {
	s := neko.ParseLinks("vless://" + id + "@a.example.com:80?type=ws")[0]
	config, _ := neko.TunnelConfig([]neko.Server{s}, neko.DefaultSettings(), false)
	if err := new(Engine).Start(config); err != neko.ErrPlain {
		t.Error(err)
	}
}

func TestReplace(t *testing.T) {
	site := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(204) }))
	defer site.Close()
	first, stopFirst := lab(t, "ws", "/a")
	second, stopSecond := lab(t, "xhttp", "/b")
	defer stopSecond()
	servers := neko.ParseLinks(first + "\n" + second)
	set := neko.DefaultSettings()
	config, err := neko.TunnelConfig(servers[:1], set, false)
	if err != nil {
		t.Fatal(err)
	}
	var e Engine
	if err := e.Start(config); err != nil {
		t.Fatal(err)
	}
	defer e.Stop()
	if !e.Answers(site.URL, 5*time.Second) {
		t.Fatal("no answer\n" + Logs())
	}
	sent, received := e.Traffic()
	if sent == 0 || received == 0 {
		t.Error("nothing counted")
	}
	stopFirst()
	if e.Answers(site.URL, 3*time.Second) {
		t.Error("answered without its server")
	}
	config, _ = neko.ServersConfig(servers[1:2], set)
	if err := e.Replace(config); err != nil {
		t.Fatal(err)
	}
	if !e.Answers(site.URL, 5*time.Second) {
		t.Fatal("no answer after the change\n" + Logs())
	}
	if again, _ := e.Traffic(); again <= sent {
		t.Error("the counter started over")
	}
	if ms := Measure(context.Background(), config, site.URL, 2); ms < 0 {
		t.Error("not measured\n" + Logs())
	}
}

func TestTogether(t *testing.T) {
	var mu sync.Mutex
	hits := 0
	site := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		mu.Lock()
		hits++
		mu.Unlock()
		w.WriteHeader(204)
	}))
	defer site.Close()
	var links []string
	var stops []func()
	for _, network := range []string{"ws", "xhttp", "ws"} {
		link, stop := lab(t, network, "/x")
		links, stops = append(links, link), append(stops, stop)
	}
	servers := neko.ParseLinks(strings.Join(links, "\n"))
	set := neko.DefaultSettings()
	set.TestURL = site.URL
	config, err := neko.TunnelConfig(servers, set, false)
	if err != nil {
		t.Fatal(err)
	}
	config = strings.Replace(config, `"30s"`, `"1s"`, 1)
	stops[1]() // dead from the start
	var e Engine
	if err := e.Start(config); err != nil {
		t.Fatal(err)
	}
	defer e.Stop()
	if !e.Answers(site.URL, 5*time.Second) {
		t.Fatal("one dead server of three stops everything\n" + Logs())
	}
	time.Sleep(1500 * time.Millisecond)
	each := func() (n []int64) {
		for _, tag := range e.proxies {
			n = append(n, e.instance.Stats.GetCounter("outbound>>>"+tag+">>>traffic>>>downlink").Value())
		}
		return n
	}
	before := each()
	for i := range 8 {
		if _, err := request(context.Background(), e.instance, site.URL); err != nil {
			t.Errorf("request %d after the dead server was found: %v", i, err)
		}
	}
	after := each()
	if after[0] == before[0] || after[2] == before[2] {
		t.Errorf("not shared: %v %v", before, after)
	}
	if _, received := e.Traffic(); received < after[0]+after[2] {
		t.Error("not all servers are counted")
	}
	// Every server dead: nothing may go around them.
	stops[0]()
	stops[2]()
	time.Sleep(1500 * time.Millisecond)
	mu.Lock()
	hits = 0
	mu.Unlock()
	if e.Answers(site.URL, 2*time.Second) || hits != 0 {
		t.Errorf("%d connections went around the VPN", hits)
	}
	// Other servers take their places while the tunnel runs.
	link, stop := lab(t, "ws", "/new")
	defer stop()
	servers[0] = neko.ParseLinks(link)[0]
	config, _ = neko.ServersConfig(servers, set)
	if err := e.Replace(config); err != nil {
		t.Fatal(err)
	}
	if !e.Answers(site.URL, 5*time.Second) {
		t.Error("no answer from the new server\n" + Logs())
	}
	config, _ = neko.ServersConfig(servers[:1], set)
	if e.Replace(config) == nil {
		t.Error("another number of servers needs a new tunnel")
	}
}
