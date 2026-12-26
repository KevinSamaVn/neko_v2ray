// Neko v2ray for Windows.
package main

import (
	_ "embed"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"slices"
	"strings"
	"sync/atomic"
	"syscall"
	"unsafe"

	"fyne.io/systray"
	webview2 "github.com/jchv/go-webview2"
	"github.com/jchv/go-webview2/webviewloader"
	"golang.org/x/sys/windows"
)

const (
	title  = "Neko v2ray"
	iconID = 1 // in the resources, see scripts/build.sh

	wmClose      = 0x0010
	wmEndSession = 0x0016
	swHide       = 0
	swRestore    = 9
)

//go:embed ui/icon.ico
var icon []byte

var (
	user32           = windows.NewLazySystemDLL("user32.dll")
	comctl32         = windows.NewLazySystemDLL("comctl32.dll")
	showWindow       = user32.NewProc("ShowWindow")
	setForeground    = user32.NewProc("SetForegroundWindow")
	setWindowSub     = comctl32.NewProc("SetWindowSubclass")
	defSubclass      = comctl32.NewProc("DefSubclassProc")
	getUserLanguages = windows.NewLazySystemDLL("kernel32.dll").NewProc("GetUserDefaultUILanguage")
)

func init() { runtime.LockOSThread() }

func main() {
	hidden := slices.Contains(os.Args[1:], "-hidden")
	quitOther := slices.Contains(os.Args[1:], "-quit")
	english := getsEnglish()

	// The first program creates the events; another one only uses them to reach it.
	show, first := event("Show")
	quit, _ := event("Quit")
	if !first {
		if quitOther {
			windows.SetEvent(quit)
			waitForExit()
		} else {
			windows.SetEvent(show)
		}
		return
	}
	if quitOther {
		return
	}
	holdMutex()

	if v, err := webviewloader.GetInstalledVersion(); err != nil || v == "" {
		text := "Máy này thiếu Microsoft Edge WebView2. Bấm OK để mở trang tải của Microsoft, cài xong hãy mở lại Neko v2ray."
		if english {
			text = "This computer has no Microsoft Edge WebView2. Press OK to open Microsoft's download page, then start Neko v2ray again."
		}
		if messageBox(text, windows.MB_OKCANCEL|windows.MB_ICONINFORMATION) == 1 {
			_ = browse("https://go.microsoft.com/fwlink/p/?LinkId=2124703")
		}
		return
	}

	base, err := os.UserConfigDir()
	if err != nil {
		messageBox(err.Error(), windows.MB_ICONERROR)
		return
	}
	cache, err := os.UserCacheDir()
	if err != nil {
		cache = base
	}

	view := webview2.NewWithOptions(webview2.WebViewOptions{
		DataPath: filepath.Join(cache, title, "WebView2"), AutoFocus: true,
		WindowOptions: webview2.WindowOptions{Title: title, Width: 1040, Height: 740, IconId: iconID, Center: true},
	})
	if view == nil {
		messageBox("WebView2", windows.MB_ICONERROR)
		return
	}
	view.SetSize(720, 560, webview2.HintMin)
	window := uintptr(view.Window())

	var tray tray
	app := NewApp(filepath.Join(base, title), true, nil)
	nap := &sleeper{view: view, hidden: app.setHidden}
	app.emit = func(name string, data any) {
		if s, ok := data.(state); ok {
			tray.show(s)
		}
		raw, err := json.Marshal(data)
		if err != nil {
			return
		}
		key := name
		if item, ok := data.(map[string]any); ok {
			key += quote(fmt.Sprint(item["id"]))
		}
		nap.event(key, "neko.event("+quote(name)+","+string(raw)+")")
	}
	// Bound functions run on the window's thread, so the work happens elsewhere and answers later.
	_ = view.Bind("nekoCall", func(id int, method, argument string) {
		go func() {
			result, err := app.Call(method, argument)
			answer := map[string]any{"id": id, "result": result}
			if err != nil {
				answer["error"] = err.Error()
			}
			raw, err := json.Marshal(answer)
			if err != nil {
				return
			}
			nap.answer("neko.answer(" + string(raw) + ")")
		}()
	})

	var leaving atomic.Bool
	leave := func() {
		if leaving.CompareAndSwap(false, true) {
			go func() {
				app.Disconnect()
				view.Dispatch(view.Terminate)
			}()
		}
	}
	reveal := func() {
		view.Dispatch(func() {
			nap.wake()
			showWindow.Call(window, swRestore)
			setForeground.Call(window)
		})
	}
	// Closing the window keeps the VPN: the program stays in the notification area.
	setWindowSub.Call(window, syscall.NewCallback(func(wnd, message, w, l, _, _ uintptr) uintptr {
		switch {
		case message == wmClose:
			showWindow.Call(wnd, swHide)
			nap.hide()
			return 0
		case message == wmEndSession && w != 0:
			app.Disconnect()
		}
		result, _, _ := defSubclass.Call(wnd, message, w, l)
		return result
	}), 1, 0)
	if hidden {
		showWindow.Call(window, swHide)
		nap.hide()
	}

	go func() {
		for {
			switch n, _ := windows.WaitForMultipleObjects([]windows.Handle{show, quit}, false, windows.INFINITE); n {
			case windows.WAIT_OBJECT_0:
				reveal()
			case windows.WAIT_OBJECT_0 + 1:
				leave()
				return
			default:
				return
			}
		}
	}()
	tray.start(english, reveal, leave, func() {
		if app.isOn() {
			app.Disconnect()
		} else {
			_ = app.Connect()
		}
	})

	lang := "vi"
	if english {
		lang = "en"
	}
	view.SetHtml(page(lang))
	go app.keepInStep()
	go app.watchReleases()
	if app.data.Settings.AutoConnect && app.data.Selected != "" {
		go app.Connect()
	}
	view.Run()
	systray.Quit()
}

func getsEnglish() bool {
	const vietnamese = 0x2a
	id, _, _ := getUserLanguages.Call()
	return id&0x3ff != vietnamese
}

func quote(text string) string {
	raw, _ := json.Marshal(text)
	return string(raw)
}

func event(name string) (handle windows.Handle, first bool) {
	text, _ := windows.UTF16PtrFromString(`Local\NekoV2ray` + name)
	handle, err := windows.CreateEvent(nil, 0, 0, text)
	return handle, err == nil
}

var mutexName, _ = windows.UTF16PtrFromString(`Local\NekoV2rayRunning`)

// holdMutex is held as long as the program runs, so that -quit can wait for its end.
func holdMutex() { _, _ = windows.CreateMutex(nil, true, mutexName) }

func waitForExit() {
	if m, err := windows.OpenMutex(windows.SYNCHRONIZE, false, mutexName); err == nil {
		_, _ = windows.WaitForSingleObject(m, 15000)
		windows.CloseHandle(m)
	}
}

func messageBox(text string, flags uint32) int32 {
	body, _ := windows.UTF16PtrFromString(text)
	head, _ := windows.UTF16PtrFromString(title)
	pressed, _ := windows.MessageBox(0, body, head, flags)
	return pressed
}

// browse goes through Explorer, so that the browser does not run as administrator like this program.
func browse(url string) error { return explorer(`"` + url + `"`) }

// reveal shows the file in its folder.
func reveal(path string) error { return explorer(`/select,"` + path + `"`) }

// run starts a program, as administrator like this one.
func run(path string) error {
	verb, _ := windows.UTF16PtrFromString("open")
	file, err := windows.UTF16PtrFromString(path)
	if err != nil {
		return err
	}
	return windows.ShellExecute(0, verb, file, nil, nil, windows.SW_SHOWNORMAL)
}

func explorer(what string) error {
	root, err := windows.GetWindowsDirectory()
	if err != nil {
		return err
	}
	verb, _ := windows.UTF16PtrFromString("open")
	file, _ := windows.UTF16PtrFromString(filepath.Join(root, "explorer.exe"))
	argument, _ := windows.UTF16PtrFromString(what)
	return windows.ShellExecute(0, verb, file, argument, nil, windows.SW_SHOWNORMAL)
}

//go:embed ui/sounds/sfx_talk.wav
var talk []byte

var playSound = windows.NewLazySystemDLL("winmm.dll").NewProc("PlaySoundW")

// pip is the sound of a letter in the guide, for as long as WebView2 keeps the page silent: until the
// first click.
func pip() error {
	const async, noDefault, memory = 0x1, 0x2, 0x4
	playSound.Call(uintptr(unsafe.Pointer(&talk[0])), 0, async|noDefault|memory)
	return nil
}

// seal protects text with the key of this Windows account, so that a copied file is of no use elsewhere.
func seal(text string) (string, error) {
	return protect([]byte(text), base64.StdEncoding.EncodeToString, func(in, out *windows.DataBlob) error {
		return windows.CryptProtectData(in, nil, nil, 0, nil, windows.CRYPTPROTECT_UI_FORBIDDEN, out)
	})
}

func unseal(text string) (string, error) {
	raw, err := base64.StdEncoding.DecodeString(text)
	if err != nil {
		return "", err
	}
	return protect(raw, func(b []byte) string { return string(b) }, func(in, out *windows.DataBlob) error {
		return windows.CryptUnprotectData(in, nil, nil, 0, nil, windows.CRYPTPROTECT_UI_FORBIDDEN, out)
	})
}

func protect(data []byte, read func([]byte) string, change func(in, out *windows.DataBlob) error) (string, error) {
	if len(data) == 0 {
		return "", windows.ERROR_INVALID_DATA
	}
	var out windows.DataBlob
	if err := change(&windows.DataBlob{Size: uint32(len(data)), Data: &data[0]}, &out); err != nil {
		return "", err
	}
	defer windows.LocalFree(windows.Handle(unsafe.Pointer(out.Data)))
	return read(unsafe.Slice(out.Data, out.Size)), nil
}

// tray is the icon in the notification area.
type tray struct {
	ready   atomic.Bool
	english bool
	toggle  *systray.MenuItem
	last    atomic.Pointer[state]
}

func (t *tray) start(english bool, reveal, leave, toggle func()) {
	t.english = english
	text := func(vi, en string) string {
		if english {
			return en
		}
		return vi
	}
	go func() {
		runtime.LockOSThread()
		systray.SetOnTapped(reveal)
		systray.Run(func() {
			systray.SetIcon(icon)
			open := systray.AddMenuItem(text("Mở Neko v2ray", "Open Neko v2ray"), "")
			t.toggle = systray.AddMenuItem(text("Kết nối", "Connect"), "")
			systray.AddSeparator()
			exit := systray.AddMenuItem(text("Thoát", "Quit"), "")
			t.ready.Store(true)
			if s := t.last.Load(); s != nil {
				t.show(*s)
			} else {
				systray.SetTooltip(title)
			}
			go func() {
				for {
					select {
					case <-open.ClickedCh:
						reveal()
					case <-t.toggle.ClickedCh:
						go toggle()
					case <-exit.ClickedCh:
						leave()
					}
				}
			}()
		}, nil)
	}()
}

func (t *tray) show(s state) {
	t.last.Store(&s)
	if !t.ready.Load() {
		return
	}
	connected := s.Status == on || s.Status == recovering
	name, action := "Chưa kết nối", "Kết nối"
	if t.english {
		name, action = "Not connected", "Connect"
	}
	if connected {
		action = "Ngắt"
		if t.english {
			action = "Disconnect"
		}
		if i := slices.IndexFunc(s.Servers, func(v serverView) bool { return v.ID == s.Selected }); i >= 0 {
			name = s.Servers[i].Name
		}
	}
	// Windows cuts longer texts off.
	if runes := []rune(name); len(runes) > 60 {
		name = string(runes[:60])
	}
	systray.SetTooltip(title + "\n" + strings.TrimSpace(name))
	t.toggle.SetTitle(action)
}
