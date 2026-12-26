package neko

import (
	"encoding/json"
	"regexp"
	"strconv"
	"strings"
)

const (
	ReleaseAPI  = "https://api.github.com/repos/KevinSamaVn/neko_v2ray/releases/latest"
	ReleasePage = "https://github.com/KevinSamaVn/neko_v2ray/releases/latest"
)

// Release is the newest version on GitHub. Setup is empty when it has no installer.
type Release struct {
	Version string `json:"version"`
	Notes   string `json:"notes"`
	Setup   string `json:"-"`
	Size    int64  `json:"-"`
	SHA256  string `json:"-"`
}

var (
	versionIn = regexp.MustCompile(`\d+(\.\d+)+`)
	heading   = regexp.MustCompile(`(?m)^[ \t]*#+[ \t]*`)
	bullet    = regexp.MustCompile(`(?m)^([ \t]*)[-*+][ \t]+`)
	link      = regexp.MustCompile(`!?\[([^\]]*)\]\([^)]*\)`)
	emphasis  = regexp.MustCompile("\\*\\*|__|`")
	gap       = regexp.MustCompile(`\n{3,}`)
)

// ParseRelease reads the answer of GitHub, nil when it is something else.
func ParseRelease(raw []byte) *Release {
	var answer struct {
		Tag    string `json:"tag_name"`
		Name   string `json:"name"`
		Body   string `json:"body"`
		Assets []struct {
			Name   string `json:"name"`
			Size   int64  `json:"size"`
			Digest string `json:"digest"`
			URL    string `json:"browser_download_url"`
		} `json:"assets"`
	}
	if json.Unmarshal(raw, &answer) != nil {
		return nil
	}
	version := versionIn.FindString(answer.Tag)
	if version == "" {
		version = versionIn.FindString(answer.Name)
	}
	if version == "" {
		return nil
	}
	notes := strings.ReplaceAll(answer.Body, "\r\n", "\n")
	notes = bullet.ReplaceAllString(heading.ReplaceAllString(notes, ""), "$1• ")
	notes = emphasis.ReplaceAllString(link.ReplaceAllString(notes, "$1"), "")
	r := &Release{Version: version, Notes: strings.TrimSpace(gap.ReplaceAllString(notes, "\n\n"))}
	for _, a := range answer.Assets {
		sum, ok := strings.CutPrefix(a.Digest, "sha256:")
		if ok && len(sum) == 64 && strings.HasSuffix(strings.ToLower(a.Name), "_setup.exe") && strings.HasPrefix(a.URL, "https://github.com/") {
			r.Setup, r.Size, r.SHA256 = a.URL, a.Size, sum
		}
	}
	return r
}

// Newer compares version numbers. A build for development is never old.
func Newer(version, than string) bool {
	if versionIn.FindString(than) == "" {
		return false
	}
	a, b := strings.Split(version, "."), strings.Split(than, ".")
	for i := range max(len(a), len(b)) {
		var x, y int
		if i < len(a) {
			x, _ = strconv.Atoi(a[i])
		}
		if i < len(b) {
			y, _ = strconv.Atoi(b[i])
		}
		if x != y {
			return x > y
		}
	}
	return false
}
