package main

import (
	"reflect"
	"sync"
	"time"
	"unsafe"

	webview2 "github.com/jchv/go-webview2"
	"github.com/jchv/go-webview2/pkg/edge"
	"golang.org/x/sys/windows"
)

// sleepAfter leaves the page time to load and to finish its answers.
const sleepAfter = 5 * time.Second

// sleeper suspends the page while the window is in the notification area. Most of the memory and all of
// the drawing of this program belong to the page, and the VPN does not need it.
type sleeper struct {
	view   webview2.WebView
	hidden func(bool)

	mu     sync.Mutex
	asleep bool
	timer  *time.Timer
	queue  []string
	latest map[string]string
}

// event runs a script that replaces the one of the same name before it.
func (s *sleeper) event(name, script string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.asleep {
		s.latest[name] = script
		return
	}
	s.view.Dispatch(func() { s.view.Eval(script) })
}

// answer runs a script that must not get lost.
func (s *sleeper) answer(script string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.asleep {
		s.queue = append(s.queue, script)
		return
	}
	s.view.Dispatch(func() { s.view.Eval(script) })
}

func (s *sleeper) hide() {
	s.hidden(true)
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.timer != nil {
		s.timer.Stop()
	}
	var timer *time.Timer
	timer = time.AfterFunc(sleepAfter, func() {
		s.view.Dispatch(func() {
			s.mu.Lock()
			current := s.timer == timer
			if current {
				s.asleep, s.latest = true, map[string]string{}
			}
			s.mu.Unlock()
			if current {
				suspend(s.view)
			}
		})
	})
	s.timer = timer
}

// wake runs on the thread of the window, before the window shows.
func (s *sleeper) wake() {
	s.hidden(false)
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.timer != nil {
		s.timer.Stop()
		s.timer = nil
	}
	if !s.asleep {
		return
	}
	s.asleep = false
	if page := chromium(s.view); page != nil {
		_ = page.Show() // also resumes it
		keepLittle(page, false)
	}
	for _, script := range s.latest {
		s.view.Eval(script)
	}
	for _, script := range s.queue {
		s.view.Eval(script)
	}
	s.latest, s.queue = nil, nil
}

// chromium is what the library keeps to itself.
func chromium(view webview2.WebView) *edge.Chromium {
	field := reflect.Indirect(reflect.ValueOf(view)).FieldByName("browser")
	if !field.IsValid() || field.Kind() != reflect.Interface || field.Elem().Type() != reflect.TypeFor[*edge.Chromium]() {
		return nil
	}
	return (*edge.Chromium)(field.Elem().UnsafePointer())
}

// suspend is only a wish: WebView2 refuses it for a page that plays sound or is being debugged.
func suspend(view webview2.WebView) {
	page := chromium(view)
	if page == nil {
		return
	}
	_ = page.Hide()
	keepLittle(page, true)
	web := page.GetICoreWebView2_3()
	if web == nil {
		return
	}
	table, _ := reflect.TypeFor[edge.ICoreWebView2_3]().FieldByName("vtbl")
	method, found := table.Type.Elem().FieldByName("TrySuspend")
	if !found {
		return
	}
	functions := *(*unsafe.Pointer)(unsafe.Pointer(web))
	try := *(*edge.ComProc)(unsafe.Add(functions, method.Offset))
	_, _, _ = try.Call(uintptr(unsafe.Pointer(web)), uintptr(unsafe.Pointer(&ignored)))
}

// keepLittle asks the processes of the page to move what they do not need right now out of memory.
func keepLittle(page *edge.Chromium, little bool) {
	web := (*unsafe.Pointer)(unsafe.Pointer(page.GetICoreWebView2_3()))
	if web == nil {
		return
	}
	// ICoreWebView2_19, which the library does not know. An older WebView2 does not have it.
	id := edge.NewGUID("{6921F954-79B0-437F-A997-C85811897C68}")
	var newer *unsafe.Pointer
	call := func(object *unsafe.Pointer, method int, arguments ...uintptr) uintptr {
		function := *(*edge.ComProc)(unsafe.Add(*object, uintptr(method)*unsafe.Sizeof(uintptr(0))))
		result, _, _ := function.Call(append([]uintptr{uintptr(unsafe.Pointer(object))}, arguments...)...)
		return result
	}
	const queryInterface, release, putMemoryUsageTargetLevel = 0, 2, 120
	if call(web, queryInterface, uintptr(unsafe.Pointer(id)), uintptr(unsafe.Pointer(&newer))) != 0 || newer == nil {
		return
	}
	level := uintptr(0)
	if little {
		level = 1
	}
	call(newer, putMemoryUsageTargetLevel, level)
	call(newer, release)
}

// ignored is a COM object that takes the result of TrySuspend. It lives as long as the program.
var ignored = struct{ table *[4]uintptr }{&[4]uintptr{
	windows.NewCallback(func(this, id, out uintptr) uintptr {
		*(*uintptr)(unsafe.Pointer(out)) = this
		return 0
	}),
	windows.NewCallback(func(uintptr) uintptr { return 1 }),
	windows.NewCallback(func(uintptr) uintptr { return 1 }),
	windows.NewCallback(func(_, _, _ uintptr) uintptr { return 0 }),
}}
