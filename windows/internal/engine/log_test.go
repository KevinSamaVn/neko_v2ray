package engine

import (
	"path/filepath"
	"strings"
	"testing"

	"github.com/xtls/xray-core/common/errors"
	xlog "github.com/xtls/xray-core/common/log"
)

func TestLog(t *testing.T) {
	path := filepath.Join(t.TempDir(), "errors.log")
	b := &logBuffer{path: path}
	for _, text := range []string{"dial tcp: i/o timeout", "common/errors: The feature X is deprecated", "all fine", "failed to transfer > read: connection reset by peer"} {
		b.Handle(&xlog.GeneralMessage{Severity: xlog.Severity_Warning, Content: errors.New(text)})
	}
	b.Handle(&xlog.AccessMessage{From: "a", To: "error.example.com", Status: xlog.AccessAccepted})
	if len(b.errors) != 1 || len(b.lines) != 4 {
		t.Fatal(b.errors, b.lines)
	}
	before := lines
	defer func() { lines = before }()
	lines = &logBuffer{}
	if KeepErrors(path); len(ReadLog().Errors) != 1 {
		t.Error("forgotten after a restart")
	}
}

func TestLogKeepsNoKeyToAPlan(t *testing.T) {
	b := &logBuffer{}
	b.put("user 7f0c1a52-1111-4222-8333-123456789abc at https://a.vn/sub/AbCdEf_123-x to 1.2.3.4", false)
	if !strings.HasSuffix(b.lines[0], "user 7f0c1a52… at https://a.vn/sub/… to 1.2.3.4") {
		t.Error(b.lines[0])
	}
}
