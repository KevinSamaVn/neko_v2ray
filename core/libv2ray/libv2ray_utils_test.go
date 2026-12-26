package libv2ray

import (
	"errors"
	"strings"
	"testing"

	coreserial "github.com/xtls/xray-core/infra/conf/serial"
)

func TestMedianDelay(t *testing.T) {
	feed := func(values ...int64) func() (int64, error) {
		return func() (int64, error) {
			v := values[0]
			values = values[1:]
			if v < 0 {
				return -1, errors.New("no answer")
			}
			return v, nil
		}
	}
	if got, err := medianDelay(3, feed(900, 30, 50, 40)); err != nil || got != 40 {
		t.Fatalf("the first request must not count: %d %v", got, err)
	}
	if got, err := medianDelay(3, feed(900, -1, 50, 40)); err != nil || got != 50 {
		t.Fatalf("one failure is forgiven: %d %v", got, err)
	}
	if _, err := medianDelay(3, feed(900, -1, 50, -1)); err == nil {
		t.Fatal("two failures are not")
	}
}

func TestAnyReachable(t *testing.T) {
	try := func(url string) bool { return url == "good" }
	if !anyReachable([]string{"bad", "good"}, try) || anyReachable([]string{"bad"}, try) || anyReachable(nil, try) {
		t.Fatal("one reachable url is enough, none is an outage")
	}
}

// patch 0010: plans over plain WebSocket on port 80, which Xray refuses by itself
func TestUnencrypted(t *testing.T) {
	config := `{"outbounds":[{"protocol":"vless","settings":{"address":"example.com","port":80,"id":"b831381d-6324-4d53-ad4f-8cda48b30811","encryption":"none"},"streamSettings":{"network":"ws","wsSettings":{"path":"/a","host":"example.com"}}}]}`
	for _, allow := range []bool{false, true, false} {
		SetAllowUnencrypted(allow)
		if _, err := coreserial.LoadJSONConfig(strings.NewReader(config)); (err == nil) != allow {
			t.Fatalf("allow=%v: %v", allow, err)
		}
	}
}
