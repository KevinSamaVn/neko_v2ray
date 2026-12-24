package neko

import (
	"encoding/json"
	"errors"
	"slices"
	"strconv"
	"strings"
)

// The texts are the keys of the translations in ui/en.js.
var (
	ErrTransport = errors.New("Kiểu truyền này chưa được hỗ trợ.")
	ErrPlugin    = errors.New("Shadowsocks có plugin chưa được hỗ trợ.")
	ErrInsecure  = errors.New("Link này yêu cầu bỏ qua kiểm tra chứng chỉ, Xray không còn cho phép. Hãy xin link có mã chứng chỉ (pcs).")
	ErrPlain     = errors.New("Xray không còn cho kết nối tới máy chủ không mã hoá (thiếu TLS). Hãy xin link có TLS hoặc REALITY.")
	ErrSpoof     = errors.New("Không dùng được Spoof SNI với máy chủ này. Tên miền mồi phải khác SNI, và máy chủ phải dùng TLS qua TCP.")
)

const (
	// PresetDomain as the address gives a server a decoy without being asked: this very domain, with
	// PresetTTL. SpoofOff as its spoofMethod switches that off.
	PresetDomain = "www.speedtest.net"
	PresetTTL    = 1
	SpoofOff     = "off"
	// ProxyTag is the outbound to the server. Servers used together are proxy-1, proxy-2…
	ProxyTag = "proxy"
	// LANPort is where other devices reach the shared proxy.
	LANPort = 10808
	// TunName is also the name Windows shows for the network adapter.
	TunName    = "Neko v2ray"
	TunAddress = "172.19.0.1"
	tunDNS     = "172.19.0.2"
)

// Settings are the user's choices. Defaults are in DefaultSettings.
type Settings struct {
	RemoteDNS   string   `json:"remoteDNS"`
	AutoRecover bool     `json:"autoRecover"`
	KeepAlive   bool     `json:"keepAlive"`
	Boost       bool     `json:"boost"`
	BlockQUIC   bool     `json:"blockQUIC"`
	Fragment    bool     `json:"fragment"`
	AutoSpoof   bool     `json:"autoSpoof"`
	LAN         bool     `json:"lan"`
	DirectApps  []string `json:"directApps"`
	AutoConnect bool     `json:"autoConnect"`
	Sounds      bool     `json:"sounds"`
	// Veil is how much, in percent, the page colour covers the background picture.
	Veil    int    `json:"veil"`
	TestURL string `json:"testURL"`
	// Mux lists the servers for which mux was measured to be faster.
	Mux []string `json:"mux"`
	// Together lists the servers that share the connections while one of them is selected.
	Together []string `json:"together"`
	// Tour lists the parts of the guide that have been shown.
	Tour []string `json:"tour"`
}

func DefaultSettings() Settings {
	return Settings{RemoteDNS: "1.1.1.1", AutoRecover: true, KeepAlive: true, Boost: true, Sounds: true, Veil: 55,
		TestURL: "https://www.gstatic.com/generate_204"}
}

// MuxIsBetter: mux has to win clearly, because one slow download can hold up everything that shares
// its connection.
func MuxIsBetter(plain, mux int64) bool { return mux >= 0 && (plain < 0 || mux*100 < plain*85) }

// TunnelKey changes when a running tunnel has to be built again. Other settings only concern the
// way to the server, which can be replaced while the tunnel stays up.
func (s Settings) TunnelKey() string {
	key, _ := json.Marshal([]any{s.RemoteDNS, s.KeepAlive, s.Boost, s.BlockQUIC, s.LAN, s.DirectApps})
	return string(key)
}

type object = map[string]any

// TunnelConfig is the configuration of the VPN: Xray takes the packets of the whole computer and
// answers DNS through the servers. Several servers take turns, one connection each. tun=false leaves
// the network adapter out, for tests.
func TunnelConfig(servers []Server, s Settings, tun bool) (string, error) {
	outs, err := outbounds(servers, s)
	if err != nil {
		return "", err
	}
	var rules []object
	if len(s.DirectApps) > 0 {
		rules = append(rules, object{"inboundTag": []string{"tun"}, "process": s.DirectApps, "outboundTag": "direct"})
	}
	rules = append(rules, object{"inboundTag": []string{"tun"}, "port": "53", "outboundTag": "dns-out"})
	if s.BlockQUIC {
		rules = append(rules, object{"network": "udp", "port": "443", "outboundTag": "block"})
	}
	// Named even though it is the first outbound: while it is being replaced, nothing may pass elsewhere.
	routing, rest := object{"domainStrategy": "AsIs"}, object{"network": "tcp,udp"}
	if len(servers) > 1 {
		rest["balancerTag"] = "together"
		// The fallback has Xray leave out servers that do not answer, and keeps connections from going
		// around the VPN when none is left.
		routing["balancers"] = []object{{"tag": "together", "selector": []string{ProxyTag + "-"}, "fallbackTag": outs[0]["tag"],
			"strategy": object{"type": "roundRobin"}}}
	} else {
		rest["outboundTag"] = ProxyTag
	}
	routing["rules"] = append(rules, rest)

	idle, buffer := 300, 64
	if s.KeepAlive {
		idle = 1800
	}
	if s.Boost {
		buffer = 512
	}
	inbounds := []object{}
	if tun {
		inbounds = append(inbounds, object{"tag": "tun", "protocol": "tun", "port": 0, "settings": object{
			"name": TunName, "desc": TunName, "mtu": 1500,
			"gateway": []string{TunAddress + "/30", "fdfe:dcba:9876::1/126"}, "dns": []string{tunDNS},
			"autoSystemRoutingTable": []string{"0.0.0.0/0", "::/0"}, "autoOutboundsInterface": "auto",
			"autoSystemWfpBlockLeak": []string{"dns", "misconfigtun"},
		}})
	}
	if s.LAN {
		inbounds = append(inbounds, object{"tag": "lan", "protocol": "mixed", "listen": "0.0.0.0", "port": LANPort, "settings": object{"udp": true}})
	}
	dns := strings.TrimSpace(s.RemoteDNS)
	if dns == "" {
		dns = DefaultSettings().RemoteDNS
	}
	config := object{
		"log":   object{"loglevel": "warning"},
		"stats": object{},
		"policy": object{
			"levels": object{"0": object{"connIdle": idle, "bufferSize": buffer}},
			"system": object{"statsOutboundUplink": true, "statsOutboundDownlink": true},
		},
		"dns":       object{"servers": []string{dns}, "tag": "dns-module", "queryStrategy": "UseIPv4", "serveStale": s.Boost},
		"inbounds":  inbounds,
		"outbounds": append(outs, object{"tag": "dns-out", "protocol": "dns"}, object{"tag": "direct", "protocol": "freedom"}, object{"tag": "block", "protocol": "blackhole"}),
		"routing":   routing,
	}
	if len(servers) > 1 {
		config["observatory"] = object{"subjectSelector": []string{ProxyTag + "-"}, "probeURL": s.TestURL, "probeInterval": "30s", "enableConcurrency": true}
	}
	return encode(config)
}

// ServersConfig only has the ways to the servers, to replace them in a running tunnel.
func ServersConfig(servers []Server, s Settings) (string, error) {
	outs, err := outbounds(servers, s)
	if err != nil {
		return "", err
	}
	return encode(object{"log": object{"loglevel": "warning"}, "outbounds": outs})
}

func outbounds(servers []Server, s Settings) ([]object, error) {
	var outs []object
	for i := range servers {
		out, err := outbound(&servers[i], s, slices.Contains(s.Mux, servers[i].ID))
		if err != nil {
			return nil, err
		}
		if len(servers) > 1 {
			out["tag"] = ProxyTag + "-" + strconv.Itoa(i+1)
		}
		outs = append(outs, out)
	}
	return outs, nil
}

// ProxyConfig only has the way to one server, for measuring it.
func ProxyConfig(server *Server, s Settings, mux bool) (string, error) {
	out, err := outbound(server, s, mux)
	if err != nil {
		return "", err
	}
	return encode(object{"log": object{"loglevel": "warning"}, "outbounds": []object{out}})
}

func encode(o object) (string, error) {
	data, err := json.Marshal(o)
	return string(data), err
}

func outbound(s *Server, set Settings, mux bool) (object, error) {
	if s.Options["plugin"] != "" {
		return nil, ErrPlugin
	}
	to := object{"address": s.Address, "port": s.Port}
	switch s.Proto {
	case VLESS:
		to["id"], to["encryption"] = s.Secret, s.Method
		if flow := s.Options["flow"]; flow != "" {
			to["flow"] = flow
		}
	case VMess:
		to["id"], to["security"] = s.Secret, s.Method
	case Trojan:
		to["password"] = s.Secret
	case Shadowsocks:
		to["password"], to["method"] = s.Secret, s.Method
	}
	if mux && s.SupportsMux() {
		to["multiplex"] = object{"maxInnerConns": 8, "xudpMaxInnerConns": 8, "xudpProxyUDP443": "reject"}
	}
	stream, err := stream(s, set)
	return object{"tag": ProxyTag, "protocol": s.Proto, "settings": to, "streamSettings": stream}, err
}

func stream(s *Server, set Settings) (object, error) {
	o := func(key string) string { return s.Options[key] }
	stream := object{"network": s.Network(), "security": s.Security()}
	path := o("path")
	if path == "" {
		path = "/"
	}
	switch s.Network() {
	case "tcp":
		if o("headerType") == "http" {
			stream["tcpSettings"] = object{"header": object{"type": "http", "request": object{
				"path": strings.Split(path, ","), "headers": object{"Host": strings.Split(o("host"), ",")}}}}
		}
	case "ws":
		ws := object{"path": path, "host": o("host")}
		if set.KeepAlive {
			ws["heartbeatPeriod"] = 30
		}
		stream["wsSettings"] = ws
	case "httpupgrade":
		stream["httpupgradeSettings"] = object{"path": path, "host": o("host")}
	case "xhttp":
		xhttp := object{"path": path, "host": o("host")}
		if o("mode") != "" {
			xhttp["mode"] = o("mode")
		}
		if json.Valid([]byte(o("extra"))) {
			xhttp["extra"] = json.RawMessage(o("extra"))
		}
		stream["xhttpSettings"] = xhttp
	case "grpc":
		stream["grpcSettings"] = object{"serviceName": o("serviceName"), "authority": o("authority"), "multiMode": o("mode") == "multi",
			"idle_timeout": 60, "health_check_timeout": 20}
	default:
		return nil, ErrTransport
	}

	fingerprint := o("fp")
	if fingerprint == "" {
		fingerprint = "chrome"
	}
	spoofed := false
	switch s.Security() {
	case "tls":
		insecure := o("insecure")
		if insecure == "" {
			insecure = o("allowInsecure")
		}
		if (insecure == "1" || insecure == "true") && o("pcs") == "" && o("vcn") == "" {
			return nil, ErrInsecure
		}
		tls := object{"serverName": s.ServerName(), "fingerprint": fingerprint}
		if o("alpn") != "" {
			tls["alpn"] = strings.Split(o("alpn"), ",")
		}
		for key, from := range map[string]string{"pinnedPeerCertSha256": "pcs", "verifyPeerCertByName": "vcn", "echConfigList": "ech"} {
			if o(from) != "" {
				tls[key] = o(from)
			}
		}
		decoy, err := decoyName(s, set.AutoSpoof)
		if err != nil {
			return nil, err
		}
		if spoofed = decoy != ""; spoofed {
			tls["spoof"], tls["spoofMethod"] = decoy, "decoy222"
			if strings.TrimSpace(o("spoof")) == "" && hasPresetAddress(s) {
				tls["spoofTTL"] = PresetTTL
			} else if ttl, err := strconv.Atoi(o("spoofTTL")); err == nil && ttl > 0 && ttl < 256 && o("spoof") != "" {
				tls["spoofTTL"] = ttl
			}
		}
		stream["tlsSettings"] = tls
	case "reality":
		reality := object{"serverName": s.ServerName(), "fingerprint": fingerprint, "publicKey": o("pbk"), "shortId": o("sid"), "spiderX": o("spx")}
		if o("pqv") != "" {
			reality["mldsa65Verify"] = o("pqv")
		}
		stream["realitySettings"] = reality
	}

	if set.KeepAlive {
		stream["sockopt"] = object{"tcpKeepAliveIdle": 30, "tcpKeepAliveInterval": 10}
	}
	switch {
	case o("fm") != "" && json.Valid([]byte(o("fm"))):
		stream["finalmask"] = json.RawMessage(o("fm"))
	case set.Fragment && s.Security() != "none" && !spoofed:
		// REALITY has no plain ClientHello to look for, so its first packets are cut instead.
		packets := "tlshello"
		if s.Security() == "reality" {
			packets = "1-3"
		}
		stream["finalmask"] = object{"tcp": []object{{"type": "fragment", "settings": object{
			"packets": packets, "length": "50-100", "delay": "10-20", "maxSplit": "10"}}}}
	}
	return stream, nil
}

// SpoofName is the decoy domain a server would use, or "" for none.
func SpoofName(s *Server, auto bool) string {
	name, _ := decoyName(s, auto)
	return name
}

func plainAddress(s *Server) string {
	return strings.ToLower(strings.TrimSuffix(strings.TrimSpace(s.Address), "."))
}

func hasPresetAddress(s *Server) bool { return plainAddress(s) == PresetDomain }

// decoyName picks the domain that Spoof SNI shows to the network. A server that names one must get
// it; the automatic choice, the domain connected to, is only taken where it can work. PresetDomain
// is chosen with auto off too.
func decoyName(s *Server, auto bool) (string, error) {
	own := strings.TrimSpace(s.Options["spoof"])
	name := own
	if name == "" && s.Options["spoofMethod"] != SpoofOff && (auto || hasPresetAddress(s)) {
		name = plainAddress(s)
	}
	if name == "" {
		return "", nil
	}
	var mask struct {
		TCP []any `json:"tcp"`
	}
	_ = json.Unmarshal([]byte(s.Options["fm"]), &mask)
	if s.Security() == "tls" && isDomain(name) && isDomain(s.ServerName()) && !strings.EqualFold(name, s.ServerName()) &&
		s.Options["alpn"] != "h3" && len(mask.TCP) == 0 {
		return name, nil
	}
	if own != "" {
		return "", ErrSpoof
	}
	return "", nil
}
