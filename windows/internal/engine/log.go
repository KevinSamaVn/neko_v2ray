package engine

import (
	"os"
	"regexp"
	"slices"
	"strings"
	"sync"
	"time"

	xlog "github.com/xtls/xray-core/common/log"
)

const (
	logLines   = 2000
	errorLines = 400
	errorFile  = 256 << 10
)

var trouble = regexp.MustCompile(`(?i)fail|error|refused|timeout|timed out|reset|denied|rejected|unreachable|EOF|invalid`)

// notice is what the core says about parts that later versions will drop. Nothing is wrong.
var notice = regexp.MustCompile(`(?i)is deprecated|going to be removed|will be removed`)

// cut is the end of a single connection. Sites and programs do that all the time, and the core warns of each.
var cut = regexp.MustCompile(`(?i)connection reset|forcibly closed|broken pipe|unexpected EOF|EOF$|closed pipe|use of closed|connection abort`)

// secret is the key to a plan. People send their log to others.
var secret = regexp.MustCompile(`(?i)\b([0-9a-f]{8})-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b|(/sub/)[\w-]{8,}`)

// logBuffer holds the newest lines. Errors are kept apart and in a file, so that many usual lines do not
// push them out and they can still be explained after a restart.
type logBuffer struct {
	mu     sync.Mutex
	lines  []string
	errors []string
	path   string
}

func (b *logBuffer) Handle(m xlog.Message) {
	text := m.String()
	_, isAccess := m.(*xlog.AccessMessage)
	b.put(text, !isAccess && !cut.MatchString(text) && (strings.HasPrefix(text, "[Error]") || strings.HasPrefix(text, "[Warning]") && trouble.MatchString(text) && !notice.MatchString(text)))
}

func (b *logBuffer) add(text string) { b.put(text, true) }

func (b *logBuffer) put(text string, isError bool) {
	b.mu.Lock()
	defer b.mu.Unlock()
	text = time.Now().Format("2006-01-02 15:04:05 ") + secret.ReplaceAllString(strings.ReplaceAll(text, "\n", " "), "$1$2…")
	if !isError {
		b.lines = keep(append(b.lines, text), logLines)
		return
	}
	b.errors = keep(append(b.errors, text), errorLines)
	if b.path == "" {
		return
	}
	if f, err := os.OpenFile(b.path, os.O_CREATE|os.O_APPEND|os.O_WRONLY, 0o600); err == nil {
		_, _ = f.WriteString(text + "\n")
		f.Close()
	}
}

func keep(lines []string, count int) []string {
	return slices.Delete(lines, 0, max(0, len(lines)-count))
}

// KeepErrors reads the errors of earlier runs from the file and adds the new ones to it.
func KeepErrors(path string) {
	lines.mu.Lock()
	defer lines.mu.Unlock()
	lines.path = path
	raw, err := os.ReadFile(path)
	if err != nil {
		return
	}
	old := keep(strings.Split(strings.TrimSpace(string(raw)), "\n"), errorLines)
	lines.errors = append(old, lines.errors...)
	if len(raw) > errorFile {
		_ = os.WriteFile(path, []byte(strings.Join(old, "\n")+"\n"), 0o600)
	}
}

// Log is what there is to show, oldest first.
type Log struct {
	Errors []string `json:"errors"`
	Usual  []string `json:"usual"`
}

func ReadLog() Log {
	lines.mu.Lock()
	defer lines.mu.Unlock()
	return Log{append([]string{}, lines.errors...), append([]string{}, lines.lines...)}
}

// Logs is everything as one text.
func Logs() string { l := ReadLog(); return strings.Join(append(l.Errors, l.Usual...), "\n") }

func ClearLogs() {
	lines.mu.Lock()
	defer lines.mu.Unlock()
	lines.errors, lines.lines = nil, nil
	if lines.path != "" {
		_ = os.Remove(lines.path)
	}
}

// Note writes an error of the app into the log of the core.
func Note(err error) { lines.add("neko: " + err.Error()) }
