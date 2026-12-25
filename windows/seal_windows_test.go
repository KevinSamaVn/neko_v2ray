package main

import (
	"strings"
	"testing"
)

func TestSeal(t *testing.T) {
	sealed, err := seal("nka1.7.secret")
	if err != nil || strings.Contains(sealed, "secret") {
		t.Fatal(sealed, err)
	}
	if text, err := unseal(sealed); err != nil || text != "nka1.7.secret" {
		t.Fatal(text, err)
	}
	for _, bad := range []string{"", "!", "AAAA", sealed[:len(sealed)-8]} {
		if text, err := unseal(bad); err == nil {
			t.Fatalf("%q gave %q", bad, text)
		}
	}
}
