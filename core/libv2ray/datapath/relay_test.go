package datapath

import (
	"bytes"
	"io"
	"net"
	"testing"
	"time"
)

func tcpPair(t *testing.T) (a, b *net.TCPConn) {
	t.Helper()
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	dialed, err := net.Dial("tcp", listener.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	accepted, err := listener.Accept()
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { dialed.Close(); accepted.Close() })
	return dialed.(*net.TCPConn), accepted.(*net.TCPConn)
}

// A client that has finished sending still gets the whole answer.
func TestRelayPassesHalfClose(t *testing.T) {
	client, clientEnd := tcpPair(t)
	upstreamEnd, server := tcpPair(t)
	ended := make(chan struct{})
	go func() { relay(clientEnd, upstreamEnd); close(ended) }()

	answer := bytes.Repeat([]byte("neko"), 1<<19)
	go func() {
		question, _ := io.ReadAll(server)
		time.Sleep(50 * time.Millisecond)
		if string(question) == "question" {
			server.Write(answer)
		}
		server.Close()
	}()
	client.Write([]byte("question"))
	client.CloseWrite()
	client.SetReadDeadline(time.Now().Add(10 * time.Second))
	got, err := io.ReadAll(client)
	if err != nil || !bytes.Equal(got, answer) {
		t.Fatalf("got %d of %d bytes, %v", len(got), len(answer), err)
	}
	select {
	case <-ended:
	case <-time.After(5 * time.Second):
		t.Fatal("relay goes on after both sides ended")
	}
}

func TestFlowsEndWithTheirNetwork(t *testing.T) {
	network := uint64(1)
	flows := newTCPFlows(func() uint64 { return network })
	a, b := tcpPair(t)
	aborted := false
	if !flows.add(&tcpFlow{upstream: a, abortClient: func() { aborted = true }}, 1) {
		t.Fatal("refused")
	}
	network = 2
	flows.resetAll()
	b.SetReadDeadline(time.Now().Add(5 * time.Second))
	if _, err := b.Read(make([]byte, 1)); err != io.EOF || !aborted {
		t.Fatal("still open", err, aborted)
	}
	if flows.add(&tcpFlow{}, 1) {
		t.Fatal("took a flow of the network before")
	}
}
