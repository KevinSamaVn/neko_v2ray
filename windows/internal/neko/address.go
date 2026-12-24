package neko

import (
	"maps"
	"net/netip"
	"regexp"
	"strings"
)

var (
	host   = regexp.MustCompile(`(?i)^([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$`)
	digits = regexp.MustCompile(`^[0-9.]+$`)
)

// ParseAddress returns the address to store for what the user typed. ok is false when it is neither a
// domain nor an IP address.
func ParseAddress(input string) (address string, ok bool) {
	text := strings.TrimSuffix(strings.TrimSpace(input), ".")
	bare := text
	if strings.HasPrefix(text, "[") && strings.HasSuffix(text, "]") {
		bare = text[1 : len(text)-1]
	}
	if ip, err := netip.ParseAddr(bare); err == nil && ip.Zone() == "" {
		return bare, true
	}
	// Only digits and dots is a mistyped IPv4 address, not a domain.
	return bare, bare == text && len(bare) <= 253 && host.MatchString(bare) && !digits.MatchString(bare)
}

// WithAddress is the server at another address. It is still asked for the same name.
func (s Server) WithAddress(address string) Server {
	s.Options = maps.Clone(s.Options)
	if s.Options == nil {
		s.Options = map[string]string{}
	}
	// Without a name of its own the old address was sent as the name, which the new one may not answer to.
	if name, _, _ := strings.Cut(s.Options["host"], ","); s.Security() != "none" && s.Options["sni"] == "" && !isDomain(name) && isDomain(s.Address) {
		s.Options["sni"] = s.Address
	}
	if strings.TrimSpace(s.Options["spoof"]) == "" {
		delete(s.Options, "spoofMethod")
	}
	s.Address = address
	return s
}
