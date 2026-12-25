package datapath

import (
	"errors"
	"io"
	"net"
	"strconv"
	"sync"
	"sync/atomic"
	"time"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
	"gvisor.dev/gvisor/pkg/waiter"
)

const (
	// maxInFlightTCP bounds half-open connections the forwarder will track.
	// Tethered clients are few; this exists to cap memory under a SYN flood
	// from a misbehaving client, not to shape normal traffic.
	maxInFlightTCP = 512

	// rcvWnd of 0 lets netstack pick its default receive window.
	defaultRcvWnd = 0

	// dialTimeout bounds how long a client waits for an unreachable host.
	dialTimeout = 10 * time.Second

	// udpFlowTimeout closes an idle UDP association. DNS exchanges finish in
	// milliseconds; QUIC keeps its own keepalives well inside this.
	udpFlowTimeout = 60 * time.Second

	// halfOpenTimeout bounds the silence of a connection one side has finished with.
	halfOpenTimeout = 2 * time.Minute

	// clientProbeAfter is how long a client may be silent before it is asked whether it is still there.
	clientProbeAfter = 5 * time.Minute
)

// installForwarders routes inbound flows to userspace handlers.
//
// Without these the stack silently drops every packet: nothing is listening on
// the addresses tethered clients dial, because those addresses belong to hosts
// out on the internet rather than to this stack.
//
// network reports the handle dials are pinned to. What is returned lets
// the session retire flows when that changes.
func installForwarders(netStack *stack.Stack, dialer *net.Dialer, network func() uint64) (*udpMapper, *tcpFlows) {
	flows := newTCPFlows(network)
	tcpForwarder := tcp.NewForwarder(netStack, defaultRcvWnd, maxInFlightTCP,
		func(request *tcp.ForwarderRequest) { forwardTCP(request, dialer, flows) })
	netStack.SetTransportProtocolHandler(tcp.ProtocolNumber, tcpForwarder.HandlePacket)

	mapper := newUDPMapper(dialer, udpFlowTimeout, network)
	udpForwarder := udp.NewForwarder(netStack, mapper.forward)
	netStack.SetTransportProtocolHandler(udp.ProtocolNumber, udpForwarder.HandlePacket)
	return mapper, flows
}

// forwardTCP proxies one client connection to its intended destination.
//
// The upstream socket is dialed before the client endpoint is created, so a
// refused or unreachable destination sends the client a RST rather than
// completing a handshake that then dies.
func forwardTCP(request *tcp.ForwarderRequest, dialer *net.Dialer, flows *tcpFlows) {
	id := request.ID()
	handle := flows.network()

	upstream, err := dialer.Dial("tcp", destinationOf(id))
	if err != nil {
		request.Complete(true)
		return
	}

	var queue waiter.Queue
	endpoint, tcpipErr := request.CreateEndpoint(&queue)
	if tcpipErr != nil {
		upstream.Close()
		request.Complete(true)
		return
	}
	request.Complete(false)

	keepClientChecked(endpoint)

	client := gonet.NewTCPConn(&queue, endpoint)
	flow := &tcpFlow{upstream: upstream, abortClient: endpoint.Abort}
	if !flows.add(flow, handle) {
		// The network changed while dialing; the client tries again on the new one.
		endpoint.Abort()
		upstream.Close()
		return
	}
	go func() {
		defer flows.remove(flow)
		relay(client, upstream)
	}()
}

// keepClientChecked ends connections of clients that left the hotspot without a word.
func keepClientChecked(endpoint tcpip.Endpoint) {
	idle := tcpip.KeepaliveIdleOption(clientProbeAfter)
	interval := tcpip.KeepaliveIntervalOption(30 * time.Second)
	_ = endpoint.SetSockOpt(&idle)
	_ = endpoint.SetSockOpt(&interval)
	_ = endpoint.SetSockOptInt(tcpip.KeepaliveCountOption, 4)
	endpoint.SocketOptions().SetKeepAlive(true)
}

// tcpFlow is one proxied connection.
type tcpFlow struct {
	upstream    net.Conn
	abortClient func()
}

// tcpFlows knows the running connections. A socket stays on the network it was
// opened on, so once the VPN is replaced its connections only hang until some
// timeout. Resetting them makes clients reconnect at once.
type tcpFlows struct {
	network func() uint64

	mu   sync.Mutex
	open map[*tcpFlow]struct{}
}

func newTCPFlows(network func() uint64) *tcpFlows {
	return &tcpFlows{network: network, open: make(map[*tcpFlow]struct{})}
}

// add refuses a flow that was dialed on a network that is no longer the current one.
func (f *tcpFlows) add(flow *tcpFlow, handle uint64) bool {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.network() != handle {
		return false
	}
	f.open[flow] = struct{}{}
	return true
}

func (f *tcpFlows) remove(flow *tcpFlow) {
	f.mu.Lock()
	delete(f.open, flow)
	f.mu.Unlock()
}

func (f *tcpFlows) resetAll() {
	f.mu.Lock()
	open := f.open
	f.open = make(map[*tcpFlow]struct{})
	f.mu.Unlock()
	for flow := range open {
		flow.abortClient()
		flow.upstream.Close()
	}
}

// relay copies bytes both ways. The end of one direction is passed on while the
// other one goes on, because many clients finish sending before they read the
// answer. A direction left alone may stay silent for at most halfOpenTimeout.
func relay(client, upstream net.Conn) {
	defer client.Close()
	defer upstream.Close()

	var isHalfOpen atomic.Bool
	done := make(chan bool, 2)
	go func() { done <- pass(upstream, client, &isHalfOpen) }()
	go func() { done <- pass(client, upstream, &isHalfOpen) }()

	if endedWell := <-done; !endedWell {
		return
	}
	isHalfOpen.Store(true)
	// Wakes the other direction, which then waits with a deadline.
	deadline := time.Now().Add(halfOpenTimeout)
	client.SetReadDeadline(deadline)
	upstream.SetReadDeadline(deadline)
	<-done
}

// pass copies from source to target and tells whether source ended in the
// regular way, in which case target has been told.
func pass(target, source net.Conn, isHalfOpen *atomic.Bool) bool {
	buffer := relayBuffers.Get().(*[]byte)
	defer relayBuffers.Put(buffer)
	for {
		read, err := source.Read(*buffer)
		if read > 0 {
			if _, writeErr := target.Write((*buffer)[:read]); writeErr != nil {
				return false
			}
			if isHalfOpen.Load() {
				source.SetReadDeadline(time.Now().Add(halfOpenTimeout))
			}
		}
		if err != nil {
			half, canHalfClose := target.(interface{ CloseWrite() error })
			return errors.Is(err, io.EOF) && canHalfClose && half.CloseWrite() == nil
		}
	}
}

var relayBuffers = sync.Pool{New: func() any {
	buffer := make([]byte, 64<<10)
	return &buffer
}}

// maxDatagramSize is large enough for any UDP payload a client can send
// through a 1500-byte-MTU link without fragmentation surprises.
const maxDatagramSize = 65535

// destinationOf renders the address a flow was actually addressed to.
//
// LocalAddress is the destination from the stack's perspective: the client
// dialed it, and this stack received it only because the NIC is promiscuous.
func destinationOf(id stack.TransportEndpointID) string {
	return net.JoinHostPort(
		addressString(id.LocalAddress),
		strconv.Itoa(int(id.LocalPort)),
	)
}

func addressString(address tcpip.Address) string {
	return net.IP(address.AsSlice()).String()
}
