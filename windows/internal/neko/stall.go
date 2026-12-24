package neko

import "time"

// patience is how long apps may send without any answer.
const patience = 9 * time.Second

var pauses = []time.Duration{0, 8 * time.Second, 15 * time.Second, 30 * time.Second, time.Minute, 2 * time.Minute}

// Stall decides when a tunnel that looks connected should be tested. It asks for a test only when
// apps send and nothing comes back, so a quiet tunnel causes no traffic.
type Stall struct {
	sent, received int64
	silentSince    time.Time
	failures       int
	notBefore      time.Time
}

func (d *Stall) InTrouble() bool { return d.failures > 0 }

// Step takes the growing byte counters. suspicious asks for a test now, such as after sleep.
func (d *Stall) Step(sent, received int64, now time.Time, suspicious bool) (probe bool) {
	answered, asked := received > d.received, sent > d.sent
	d.sent, d.received = sent, received
	if d.InTrouble() {
		return !now.Before(d.notBefore)
	}
	if answered {
		d.silentSince = time.Time{}
	} else if asked && d.silentSince.IsZero() {
		d.silentSince = now
	}
	return suspicious || !d.silentSince.IsZero() && now.Sub(d.silentSince) >= patience
}

// Finished takes the result of a test. True means that the way to the server should be built again.
func (d *Stall) Finished(answered bool, now time.Time) (restart bool) {
	d.silentSince = time.Time{}
	if answered {
		d.failures, d.notBefore = 0, time.Time{}
		return false
	}
	d.failures++
	d.notBefore = now.Add(pauses[min(d.failures, len(pauses)-1)])
	return true
}
