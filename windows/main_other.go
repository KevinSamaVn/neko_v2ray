//go:build !windows

// On other systems this serves the interface to a browser of the same computer, without the network
// adapter and the tray. Only for work on the interface.
package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"strings"
	"sync"

	"nekovpn.org/nekowin/internal/neko"
)

var autostart bool

func autostartOn() bool          { return autostart }
func setAutostart(on bool) error { autostart = on; return nil }
func browse(string) error        { return nil }
func pip() error                 { return nil }
func reveal(string) error        { return nil }
func run(string) error           { return nil }

// Only for work on the interface: the token is not protected here.
func seal(text string) (string, error)   { return text, nil }
func unseal(text string) (string, error) { return text, nil }

func main() {
	if portal := os.Getenv("NEKO_PORTAL"); portal != "" {
		neko.Portal = portal
	}
	var mu sync.Mutex
	var events []json.RawMessage
	app := NewApp(os.Getenv("NEKO_FOLDER"), false, func(name string, data any) {
		raw, _ := json.Marshal([]any{name, data})
		mu.Lock()
		events = append(events, raw)
		mu.Unlock()
	})
	go app.keepInStep()
	if os.Getenv("NEKO_VERSION") != "" {
		version = os.Getenv("NEKO_VERSION")
		go app.watchReleases()
	}
	http.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		bridge := `<script>window.nekoCall=(id,m,a)=>fetch('/call?m='+m,{method:'POST',body:a}).then(r=>r.json()).then(r=>neko.answer({id,...r}));
setInterval(()=>fetch('/events').then(r=>r.json()).then(l=>l.forEach(e=>neko.event(...e))),200)</script></head>`
		fmt.Fprint(w, strings.Replace(page(os.Getenv("NEKO_LANGUAGE")), "</head>", bridge, 1))
	})
	http.HandleFunc("/call", func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		result, err := app.Call(r.URL.Query().Get("m"), string(body))
		answer := map[string]any{"result": result}
		if err != nil {
			answer["error"] = err.Error()
		}
		_ = json.NewEncoder(w).Encode(answer)
	})
	http.HandleFunc("/events", func(w http.ResponseWriter, _ *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		if events == nil {
			events = []json.RawMessage{}
		}
		_ = json.NewEncoder(w).Encode(events)
		events = nil
	})
	fmt.Println(http.ListenAndServe("127.0.0.1:8099", nil))
}
