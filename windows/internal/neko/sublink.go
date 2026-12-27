package neko

import (
	"net/url"
	"regexp"
	"strings"
)

var (
	// invisible characters come along when copying from web pages and chats.
	invisible  = regexp.MustCompile(`[\x{200B}-\x{200F}\x{202A}-\x{202E}\x{2060}\x{2066}-\x{2069}\x{FEFF}]`)
	webLink    = regexp.MustCompile("(?i)https?://[^\\s\"'<>`]+")
	otherApp   = regexp.MustCompile(`(?i)^([a-z][a-z0-9+.-]*)://(.*)$`)
	wrappedURL = regexp.MustCompile(`(?i)[?&](?:url|link|config)=([^&]+)`)
	serverLink = regexp.MustCompile(`(?i)^(vmess|vless|trojan|ssr?|socks[45]?|wireguard|hysteria2?|hy2|tuic|masque|anytls)://`)
)

// FindSubscription finds the address of a subscription in a text: bare, inside a sentence, or wrapped
// for another app, as in clash://install-config?url=. Its name is what follows #, or the site.
func FindSubscription(text string) (link, name string) {
	text = strings.TrimSpace(invisible.ReplaceAllString(text, ""))
	if strings.HasPrefix(text, "{") || strings.HasPrefix(text, "[") {
		return "", ""
	}
	for line := range strings.Lines(text) {
		line = strings.TrimSpace(line)
		if serverLink.MatchString(line) {
			continue
		}
		if at := webLink.FindStringIndex(line); at != nil && at[0] == 0 {
			// a name may have spaces
			link, name, _ = strings.Cut(line, "#")
			link = webLink.FindString(link)
		} else if m := otherApp.FindStringSubmatch(line); m != nil {
			link, name = unwrap(m[2])
		} else {
			link, name, _ = strings.Cut(strings.TrimRight(webLink.FindString(line), ".,;)]"), "#")
		}
		if u, err := url.Parse(link); link != "" && err == nil && u.Hostname() != "" {
			if name = strings.TrimSpace(unescape(name)); name == "" {
				name = u.Host
			}
			return link, name
		}
	}
	return "", ""
}

func unwrap(rest string) (link, name string) {
	rest, name, _ = strings.Cut(rest, "#")
	inner := rest
	if at := wrappedURL.FindStringSubmatchIndex(rest); at != nil {
		// an address written without encoding keeps its own parameters
		if inner = rest[at[2]:]; !webLink.MatchString(inner) {
			inner = rest[at[2]:at[3]]
		}
	}
	for _, plain := range []string{inner, unescape(inner)} {
		if link = webLink.FindString(plain); link != "" {
			break
		}
	}
	if link == "" {
		plain, _ := decodeBase64(inner)
		link = webLink.FindString(plain)
	}
	link, own, _ := strings.Cut(link, "#")
	if own != "" {
		name = own
	}
	return link, name
}
