// Package neko holds what Neko v2ray for Windows knows about servers, links and settings.
package neko

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"maps"
	"net/url"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"unicode/utf8"
)

const (
	VLESS       = "vless"
	VMess       = "vmess"
	Trojan      = "trojan"
	Shadowsocks = "shadowsocks"
)

// Server is one server. Transport and TLS options keep the names share links use (type, security,
// sni, pbk…), so nothing a link says gets lost.
type Server struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Proto   string `json:"proto"`
	Address string `json:"address"`
	Port    int    `json:"port"`
	// Secret is the UUID of VLESS and VMess, otherwise the password.
	Secret string `json:"secret"`
	// Method is VLESS encryption, VMess security or the Shadowsocks cipher.
	Method  string            `json:"method"`
	Options map[string]string `json:"options"`
	Sub     string            `json:"sub,omitempty"`
}

// Plain tells whether neither TLS nor an encryption of its own protects the traffic to the server.
func (s *Server) Plain() bool {
	if security := s.Security(); security != "" && security != "none" {
		return false
	}
	switch s.Proto {
	case "trojan":
		return true
	case "vless":
		return s.Method == "" || s.Method == "none"
	case "vmess":
		return s.Method == "none" || s.Method == "zero"
	case "ss", "shadowsocks":
		return s.Method == "none" || s.Method == "plain"
	}
	return false
}

func (s *Server) Network() string {
	switch t := s.Options["type"]; t {
	case "", "raw":
		return "tcp"
	case "splithttp":
		return "xhttp"
	default:
		return t
	}
}

func (s *Server) Security() string {
	if v := s.Options["security"]; v != "" {
		return v
	}
	return "none"
}

func (s *Server) Summary() string {
	proto := strings.ToUpper(s.Proto)
	if s.Proto == Shadowsocks {
		proto = "SS"
	}
	parts := []string{proto, strings.ToUpper(s.Network())}
	if s.Security() != "none" {
		parts = append(parts, strings.ToUpper(s.Security()))
	}
	return strings.Join(parts, " / ")
}

// Same tells whether both are the same server, as in two downloads of one subscription.
func (s *Server) Same(o *Server) bool {
	return s.Name == o.Name && s.Proto == o.Proto && s.Address == o.Address && s.Port == o.Port &&
		s.Secret == o.Secret && s.Method == o.Method && maps.Equal(s.Options, o.Options)
}

// SupportsMux tells whether many connections can share one through Xray's mux.
func (s *Server) SupportsMux() bool {
	return (s.Proto == VMess || s.Proto == VLESS && s.Options["flow"] == "") &&
		slices.Contains([]string{"tcp", "ws", "httpupgrade", "grpc"}, s.Network())
}

// ServerName is the name TLS asks for.
func (s *Server) ServerName() string {
	if v := s.Options["sni"]; v != "" {
		return v
	}
	if host, _, _ := strings.Cut(s.Options["host"], ","); host != "" {
		return host
	}
	return s.Address
}

// ParseLinks reads every server in a text: links on lines of their own, or all of that in base64.
func ParseLinks(text string) []Server {
	if !strings.Contains(text, "://") {
		if plain, ok := decodeBase64(text); ok {
			text = plain
		}
	}
	var found []Server
	for line := range strings.Lines(text) {
		if s, ok := parseLink(strings.TrimSpace(line)); ok {
			s.ID = NewID()
			maps.DeleteFunc(s.Options, func(_, v string) bool { return v == "" })
			if s.Name = strings.TrimSpace(s.Name); s.Name == "" {
				s.Name = s.Address
			}
			found = append(found, s)
		}
	}
	return found
}

func parseLink(link string) (Server, bool) {
	scheme, rest, ok := strings.Cut(link, "://")
	if !ok {
		return Server{}, false
	}
	switch strings.ToLower(scheme) {
	case "vless":
		return standard(rest, VLESS)
	case "trojan":
		return standard(rest, Trojan)
	case "vmess":
		return vmess(rest)
	case "ss":
		return shadowsocks(rest)
	}
	return Server{}, false
}

// split takes a link apart by hand, because names and paths in real links often contain characters
// net/url refuses.
func split(text string) (s Server, user string, ok bool) {
	text, name, _ := strings.Cut(text, "#")
	text, query, _ := strings.Cut(text, "?")
	s.Name, s.Options = unescape(name), map[string]string{}
	for pair := range strings.SplitSeq(query, "&") {
		if key, value, ok := strings.Cut(pair, "="); ok {
			s.Options[unescape(key)] = unescape(value)
		}
	}
	if at := strings.LastIndex(text, "@"); at >= 0 {
		user, text = unescape(text[:at]), text[at+1:]
	}
	text = strings.TrimRight(text, "/")
	colon := strings.LastIndex(text, ":")
	if colon < 1 {
		return s, "", false
	}
	port, err := strconv.Atoi(text[colon+1:])
	s.Address, s.Port = strings.Trim(text[:colon], "[]"), port
	return s, user, err == nil && validPort(port) && s.Address != ""
}

func validPort(port int) bool { return port > 0 && port < 65536 }

func standard(text, proto string) (Server, bool) {
	s, user, ok := split(text)
	if !ok || user == "" {
		return s, false
	}
	s.Proto, s.Secret, s.Method = proto, user, s.Options["encryption"]
	delete(s.Options, "encryption")
	if s.Method == "" {
		s.Method = "none"
	}
	if proto == Trojan && s.Options["security"] == "" {
		s.Options["security"] = "tls"
	}
	return s, true
}

func shadowsocks(text string) (Server, bool) {
	if !strings.Contains(text, "@") {
		// The older form has everything before the name in base64.
		body, name, _ := strings.Cut(text, "#")
		plain, ok := decodeBase64(body)
		at := strings.LastIndex(plain, "@")
		if !ok || at < 0 {
			return Server{}, false
		}
		text = escape(plain[:at]) + plain[at:] + "#" + name
	}
	s, user, ok := split(text)
	if !strings.Contains(user, ":") {
		user, _ = decodeBase64(user)
	}
	method, secret, found := strings.Cut(user, ":")
	s.Proto, s.Method, s.Secret = Shadowsocks, method, secret
	return s, ok && found
}

// vmessKeys pairs the names in the JSON of a VMess link with the ones of the other links.
var vmessKeys = map[string]string{
	"net": "type", "host": "host", "path": "path", "sni": "sni", "alpn": "alpn", "fp": "fp", "tls": "security",
	"spoof": "spoof", "spoofMethod": "spoofMethod", "spoofTTL": "spoofTTL", "pcs": "pcs", "vcn": "vcn",
}

func vmess(text string) (Server, bool) {
	plain, ok := decodeBase64(text)
	var object map[string]any
	if !ok || json.Unmarshal([]byte(plain), &object) != nil {
		// Some panels write VMess the way VLESS links look.
		s, ok := standard(text, VMess)
		if s.Method == "none" {
			s.Method = "auto"
		}
		return s, ok
	}
	value := func(key string) string {
		switch v := object[key].(type) {
		case string:
			return v
		case float64:
			return strconv.FormatFloat(v, 'f', -1, 64)
		}
		return ""
	}
	port, _ := strconv.Atoi(value("port"))
	s := Server{Name: value("ps"), Proto: VMess, Address: value("add"), Port: port, Secret: value("id"), Method: value("scy"), Options: map[string]string{}}
	if s.Method == "" {
		s.Method = "auto"
	}
	for from, to := range vmessKeys {
		s.Options[to] = value(from)
	}
	switch s.Network() {
	case "grpc":
		s.Options["serviceName"], s.Options["authority"], s.Options["mode"] = value("path"), value("host"), value("type")
		s.Options["path"], s.Options["host"] = "", ""
	case "xhttp":
		s.Options["mode"] = value("type")
	default:
		s.Options["headerType"] = value("type")
	}
	return s, validPort(port) && s.Address != "" && s.Secret != ""
}

// Link writes the share link of a server.
func (s *Server) Link() string {
	options := maps.Clone(s.Options)
	if options == nil {
		options = map[string]string{}
	}
	scheme, user := s.Proto, escape(s.Secret)
	switch s.Proto {
	case VLESS:
		options["encryption"] = s.Method
	case Shadowsocks:
		scheme, user = "ss", base64.RawURLEncoding.EncodeToString([]byte(s.Method+":"+s.Secret))
	case VMess:
		return s.vmessLink()
	}
	host := s.Address
	if strings.Contains(host, ":") {
		host = "[" + host + "]"
	}
	var query []string
	for _, key := range slices.Sorted(maps.Keys(options)) {
		if options[key] != "" {
			query = append(query, key+"="+escape(options[key]))
		}
	}
	link := fmt.Sprintf("%s://%s@%s:%d", scheme, user, host, s.Port)
	if len(query) > 0 {
		link += "?" + strings.Join(query, "&")
	}
	return link + "#" + escape(s.Name)
}

func (s *Server) vmessLink() string {
	object := map[string]string{"v": "2", "ps": s.Name, "add": s.Address, "port": strconv.Itoa(s.Port), "id": s.Secret, "aid": "0", "scy": s.Method}
	for to, from := range vmessKeys {
		if v := s.Options[from]; v != "" {
			object[to] = v
		}
	}
	object["net"], object["type"] = s.Network(), s.Options["headerType"]
	switch s.Network() {
	case "grpc":
		object["path"], object["host"], object["type"] = s.Options["serviceName"], s.Options["authority"], s.Options["mode"]
	case "xhttp":
		object["type"] = s.Options["mode"]
	}
	data, _ := json.Marshal(object)
	return "vmess://" + base64.StdEncoding.EncodeToString(data)
}

// decodeBase64 takes standard and URL-safe base64, with or without padding and line breaks.
func decodeBase64(text string) (string, bool) {
	clean := strings.NewReplacer("\n", "", "\r", "", " ", "", "\t", "", "=", "", "-", "+", "_", "/").Replace(text)
	data, err := base64.RawStdEncoding.DecodeString(clean)
	return string(data), err == nil && len(data) > 0 && utf8.Valid(data)
}

func escape(text string) string { return strings.ReplaceAll(url.QueryEscape(text), "+", "%20") }

func unescape(text string) string {
	if plain, err := url.PathUnescape(text); err == nil {
		return plain
	}
	return text
}

var domain = regexp.MustCompile(`(?i)^([a-z0-9_]([a-z0-9_-]*[a-z0-9_])?\.)+[a-z]([a-z0-9-]*[a-z0-9])?$`)

func isDomain(name string) bool { return len(name) <= 253 && domain.MatchString(name) }
