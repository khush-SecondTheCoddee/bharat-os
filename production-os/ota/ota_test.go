package main

import (
	"crypto/ed25519"
	"crypto/rand"
	"os"
	"path/filepath"
	"testing"
)

func TestSignVerifyAndAntiRollback(t *testing.T) {
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	dir := t.TempDir()
	payload := filepath.Join(dir, "bharat-os-1.0.0-a53x.zip")
	if err := os.WriteFile(payload, []byte("mock-ota-payload-bytes"), 0o644); err != nil {
		t.Fatal(err)
	}
	sum, size, err := hashFile(payload)
	if err != nil {
		t.Fatal(err)
	}
	m := Manifest{
		SchemaVersion: 1,
		OS:            "Bharat-OS",
		Device:        "a53x",
		Channel:       "stable",
		VersionName:   "1.0.0",
		VersionCode:   100,
		SecurityPatch: "2026-12-01",
		TimestampUTC:  "2026-12-26T00:00:00Z",
		PayloadName:   filepath.Base(payload),
		PayloadBytes:  size,
		PayloadSHA256: sum,
		DownloadURL:   "https://ota.bharatos.org/a53x/bharat-os-1.0.0-a53x.zip",
	}
	signed, err := signManifest(priv, m)
	if err != nil {
		t.Fatalf("signManifest failed: %v", err)
	}

	// 1. Valid manifest + payload must pass
	if err := verifyManifest(pub, signed, payload, 100); err != nil {
		t.Fatalf("expected valid verification, got: %v", err)
	}

	// 2. Anti-rollback must reject older version_code
	if err := verifyManifest(pub, signed, payload, 101); err == nil {
		t.Fatal("expected rollback rejection when minCode > versionCode")
	}

	// 3. Tampered manifest metadata must fail signature check
	tampered := signed
	tampered.DownloadURL = "https://evil.example/payload.zip"
	if err := verifyManifest(pub, tampered, payload, 0); err == nil {
		t.Fatal("expected failure on tampered download_url")
	}

	// 4. Wrong public key must fail verification
	wrongPub, _, _ := ed25519.GenerateKey(rand.Reader)
	if err := verifyManifest(wrongPub, signed, payload, 0); err == nil {
		t.Fatal("expected failure on wrong public key")
	}

	// 5. Tampered payload bytes must fail SHA-256 verification
	if err := os.WriteFile(payload, []byte("corrupted-payload"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := verifyManifest(pub, signed, payload, 0); err == nil {
		t.Fatal("expected failure on tampered payload bytes")
	}

	// 6. Cleartext HTTP URL must be rejected before signing
	insecure := m
	insecure.DownloadURL = "http://ota.bharatos.org/a53x/update.zip"
	if _, err := signManifest(priv, insecure); err == nil {
		t.Fatal("expected rejection of non-HTTPS URL")
	}
}
