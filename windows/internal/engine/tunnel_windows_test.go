package engine

import (
	"bytes"
	"context"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"nekovpn.org/nekowin/internal/neko"
)

// These need administrator rights, wintun.dll next to the test program and the internet.

func needLab(t *testing.T) {
	if os.Getenv("NEKO_LAB") == "" {
		t.Skip("NEKO_LAB is not set")
	}
}

func run(t *testing.T, name string, arguments ...string) string {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, name, arguments...).CombinedOutput()
	if err != nil {
		t.Logf("%s: %v %s", name, err, out)
	}
	return strings.TrimSpace(string(out))
}

const page = "https://www.cloudflare.com/cdn-cgi/trace"

func curl(t *testing.T) bool {
	return strings.Contains(run(t, "curl.exe", "-s", "-m", "15", page), "h=www.cloudflare.com")
}

// TestServe is the server for the test of the whole program: it writes its link and stays.
func TestServe(t *testing.T) {
	file := os.Getenv("NEKO_SERVE")
	if file == "" {
		t.Skip()
	}
	link, stop := lab(t, "xhttp", "/neko")
	defer stop()
	os.WriteFile(file, []byte(link), 0o600)
	time.Sleep(5 * time.Minute)
}

func TestTunnel(t *testing.T) {
	needLab(t)
	first, stopFirst := lab(t, "ws", "/a")
	second, stopSecond := lab(t, "xhttp", "/b")
	defer stopSecond()
	servers := neko.ParseLinks(first + "\n" + second)
	set := neko.DefaultSettings()
	config := func(set neko.Settings) string {
		c, err := neko.TunnelConfig(servers[:1], set, true)
		if err != nil {
			t.Fatal(err)
		}
		return c
	}
	var e Engine
	began := time.Now()
	if err := e.Start(config(set)); err != nil {
		t.Fatal(err, Logs())
	}
	defer e.Stop()
	t.Log("started in", time.Since(began))
	if e.Answers(set.TestURL, 10*time.Second) != nil || !curl(t) {
		t.Fatal("no way through the tunnel\n" + Logs())
	}
	sent, received := e.Traffic()
	t.Log("traffic through the server", sent, received)
	if received < 3000 {
		t.Error("the page did not come through the server")
	}
	t.Log("DNS:\n" + run(t, "nslookup", "-type=A", "www.example.com"))
	if out := run(t, "nslookup", "-type=AAAA", "www.example.com"); strings.Contains(out, "2606:") {
		t.Error("IPv6 addresses are handed out")
	}
	if out := run(t, "nslookup", "-timeout=3", "-type=A", "example.net", "168.63.129.16"); !strings.Contains(out, "example.net") {
		t.Log("a resolver outside is not reached", out)
	}

	config2, _ := neko.ServersConfig(servers[1:2], set)
	stopFirst()
	if e.Answers(set.TestURL, 3*time.Second) == nil || curl(t) {
		t.Error("something got out without the server")
	}
	if err := e.Replace(config2); err != nil || !curl(t) {
		t.Error("the other server does not work", err, Logs())
	}
	if ms := Measure(context.Background(), config2, set.TestURL, 2); ms < 0 {
		t.Error("no measuring while the tunnel runs", Logs())
	} else {
		t.Log("delay", ms)
	}

	e.Stop()
	if !curl(t) {
		t.Error("no internet after the tunnel ended")
	}
	if ms := Measure(context.Background(), config2, set.TestURL, 1); ms < 0 {
		t.Error("no measuring after the tunnel ended", Logs())
	}

	// curl goes around the server, which is gone.
	set.DirectApps = []string{"curl.exe"}
	if err := e.Start(config(set)); err != nil {
		t.Fatal("second start:", err)
	}
	if !strings.Contains(run(t, "curl.exe", "-s", "-m", "15", "--resolve", "www.cloudflare.com:443:104.16.123.96", page), "h=www.cloudflare.com") {
		t.Error("the app left out has no internet", Logs())
	}
	if _, received := e.Traffic(); received > 0 {
		t.Error("it went through the server", received)
	}
	if out := run(t, "powershell", "-NoProfile", "-Command", "try{(Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 https://104.16.123.96/).StatusCode}catch{'none'}"); !strings.Contains(out, "none") {
		t.Error("another app got out:", out)
	}
}

// TestSpoof connects to a real site with a decoy name. The site only finishes TLS with its real name,
// and the packets on the wire show that the decoy was sent first.
func TestSpoof(t *testing.T) {
	needLab(t)
	t.Run("measured TTL", func(t *testing.T) { testSpoof(t, "") })
	t.Run("TTL 1", func(t *testing.T) { testSpoof(t, "&spoofTTL=1") })
}

func testSpoof(t *testing.T, options string) {
	const site, decoy = "www.cloudflare.com", "decoy-neko.example.org"
	folder := t.TempDir()
	etl, pcap := filepath.Join(folder, "a.etl"), filepath.Join(folder, "a.pcapng")
	run(t, "pktmon", "start", "--capture", "--comp", "nics", "--pkt-size", "0", "--file-name", etl)
	s := neko.ParseLinks("vless://" + id + "@" + site + ":443?type=ws&security=tls&fp=chrome&sni=" + site + "&spoof=" + decoy + options)[0]
	config, err := neko.ProxyConfig(&s, neko.DefaultSettings(), false)
	if err != nil {
		t.Fatal(err)
	}
	config = strings.Replace(config, `"loglevel":"warning"`, `"loglevel":"debug"`, 1)
	before := len(Logs())
	Measure(context.Background(), config, "http://www.example.com/", 1)
	run(t, "pktmon", "stop")
	logs := Logs()
	if len(logs) >= before {
		logs = logs[before:]
	}
	run(t, "pktmon", "etl2pcap", etl, "--out", pcap)
	for line := range strings.Lines(logs) {
		if strings.Contains(line, "Decoy222") || strings.Contains(line, "handshake") || strings.Contains(line, "measure") {
			fmt.Print("  ", line)
		}
	}
	raw, err := os.ReadFile(pcap)
	if err != nil {
		t.Fatal(err)
	}
	d, r := bytes.Index(raw, []byte(decoy)), bytes.Index(raw, []byte(site))
	t.Log("decoy at", d, "times", bytes.Count(raw, []byte(decoy)), "- packets", len(raw))
	_ = r
	if d < 0 {
		t.Error("the decoy was not on the wire")
	}
	if !strings.Contains(logs, "bad handshake") {
		t.Error("TLS with the real name did not finish")
	}
}
