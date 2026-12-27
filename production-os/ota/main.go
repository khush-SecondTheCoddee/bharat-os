// Bharat-OS Production OTA Manifest Signer & Verifier (bharat-ota)
// Uses pure Go stdlib Ed25519 + SHA-256 for zero-dependency supply-chain integrity.
//
// Commands:
//   bharat-ota keygen  -out <dir>
//   bharat-ota sign    -key <ed25519.priv> -payload <file> -version <ver> -code <int> -device <codename> -channel <stable|beta> -url <https://...> -out <manifest.json>
//   bharat-ota verify  -pub <ed25519.pub> -manifest <manifest.json> [-payload <file>] [-min-code <int>]
package main

import (
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
	"time"
)

type Manifest struct {
	SchemaVersion int    `json:"schema_version"`
	OS            string `json:"os"`
	Device        string `json:"device"`
	Channel       string `json:"channel"`
	VersionName   string `json:"version_name"`
	VersionCode   int64  `json:"version_code"`
	SecurityPatch string `json:"security_patch"`
	TimestampUTC  string `json:"timestamp_utc"`
	PayloadName   string `json:"payload_name"`
	PayloadBytes  int64  `json:"payload_bytes"`
	PayloadSHA256 string `json:"payload_sha256"`
	DownloadURL   string `json:"download_url"`
	SignatureB64  string `json:"signature_ed25519_b64"`
}

func canonicalBytes(m Manifest) ([]byte, error) {
	// Sign every immutable metadata field except the signature itself.
	clone := m
	clone.SignatureB64 = ""
	return json.Marshal(clone)
}

func hashFile(path string) (string, int64, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", 0, err
	}
	defer f.Close()
	h := sha256.New()
	n, err := io.Copy(h, f)
	if err != nil {
		return "", 0, err
	}
	return hex.EncodeToString(h.Sum(nil)), n, nil
}

func generateKeypair(outDir string) error {
	if err := os.MkdirAll(outDir, 0o700); err != nil {
		return err
	}
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		return err
	}
	privPath := filepath.Join(outDir, "ota_ed25519.priv")
	pubPath := filepath.Join(outDir, "ota_ed25519.pub")
	if err := os.WriteFile(privPath, []byte(base64.StdEncoding.EncodeToString(priv)+"\n"), 0o600); err != nil {
		return err
	}
	if err := os.WriteFile(pubPath, []byte(base64.StdEncoding.EncodeToString(pub)+"\n"), 0o644); err != nil {
		return err
	}
	fmt.Printf("Generated Ed25519 OTA keys:\n  private (0600): %s\n  public  (0644): %s\n", privPath, pubPath)
	return nil
}

func loadKey(path string, wantLen int) ([]byte, error) {
	raw, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	b, err := base64.StdEncoding.DecodeString(strings.TrimSpace(string(raw)))
	if err != nil {
		return nil, err
	}
	if len(b) != wantLen {
		return nil, fmt.Errorf("unexpected key length %d (want %d)", len(b), wantLen)
	}
	return b, nil
}

func signManifest(priv ed25519.PrivateKey, m Manifest) (Manifest, error) {
	if !strings.HasPrefix(m.DownloadURL, "https://") {
		return m, errors.New("download_url MUST use https://")
	}
	if m.VersionCode <= 0 {
		return m, errors.New("version_code must be > 0")
	}
	canon, err := canonicalBytes(m)
	if err != nil {
		return m, err
	}
	sig := ed25519.Sign(priv, canon)
	m.SignatureB64 = base64.StdEncoding.EncodeToString(sig)
	return m, nil
}

func verifyManifest(pub ed25519.PublicKey, m Manifest, payloadPath string, minCode int64) error {
	if m.SchemaVersion != 1 {
		return fmt.Errorf("unsupported schema_version: %d", m.SchemaVersion)
	}
	if !strings.HasPrefix(m.DownloadURL, "https://") {
		return errors.New("rejected: non-HTTPS download_url")
	}
	if minCode > 0 && m.VersionCode < minCode {
		return fmt.Errorf("rollback rejected: version_code %d < minimum %d", m.VersionCode, minCode)
	}
	sig, err := base64.StdEncoding.DecodeString(m.SignatureB64)
	if err != nil || len(sig) != ed25519.SignatureSize {
		return errors.New("rejected: invalid Ed25519 signature encoding")
	}
	canon, err := canonicalBytes(m)
	if err != nil {
		return err
	}
	if !ed25519.Verify(pub, canon, sig) {
		return errors.New("rejected: Ed25519 signature verification failed")
	}
	if payloadPath != "" {
		sum, size, err := hashFile(payloadPath)
		if err != nil {
			return err
		}
		if size != m.PayloadBytes || !strings.EqualFold(sum, m.PayloadSHA256) {
			return fmt.Errorf("rejected: payload hash/size mismatch (got %s/%d, want %s/%d)",
				sum, size, m.PayloadSHA256, m.PayloadBytes)
		}
	}
	return nil
}

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: bharat-ota <keygen|sign|verify> [flags]")
		os.Exit(2)
	}
	switch os.Args[1] {
	case "keygen":
		fs := flag.NewFlagSet("keygen", flag.ExitOnError)
		out := fs.String("out", ".", "output directory")
		_ = fs.Parse(os.Args[2:])
		if err := generateKeypair(*out); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			os.Exit(1)
		}
	case "sign":
		fs := flag.NewFlagSet("sign", flag.ExitOnError)
		keyPath := fs.String("key", "", "Ed25519 private key file")
		payload := fs.String("payload", "", "OTA payload (.zip/.apk/.img)")
		version := fs.String("version", "1.0.0", "version name")
		code := fs.Int64("code", 1, "monotonic anti-rollback version code")
		device := fs.String("device", "a53x", "device codename")
		channel := fs.String("channel", "stable", "release channel")
		patch := fs.String("patch", time.Now().UTC().Format("2006-01-02"), "security patch level")
		dlURL := fs.String("url", "", "HTTPS payload URL")
		out := fs.String("out", "ota-manifest.json", "output manifest JSON")
		_ = fs.Parse(os.Args[2:])

		privBytes, err := loadKey(*keyPath, ed25519.PrivateKeySize)
		if err != nil {
			fmt.Fprintln(os.Stderr, "key error:", err)
			os.Exit(1)
		}
		sum, size, err := hashFile(*payload)
		if err != nil {
			fmt.Fprintln(os.Stderr, "payload error:", err)
			os.Exit(1)
		}
		m := Manifest{
			SchemaVersion: 1,
			OS:            "Bharat-OS",
			Device:        *device,
			Channel:       *channel,
			VersionName:   *version,
			VersionCode:   *code,
			SecurityPatch: *patch,
			TimestampUTC:  time.Now().UTC().Format(time.RFC3339),
			PayloadName:   filepath.Base(*payload),
			PayloadBytes:  size,
			PayloadSHA256: sum,
			DownloadURL:   *dlURL,
		}
		signed, err := signManifest(ed25519.PrivateKey(privBytes), m)
		if err != nil {
			fmt.Fprintln(os.Stderr, "sign error:", err)
			os.Exit(1)
		}
		pretty, _ := json.MarshalIndent(signed, "", "  ")
		if err := os.WriteFile(*out, append(pretty, '\n'), 0o644); err != nil {
			fmt.Fprintln(os.Stderr, "write error:", err)
			os.Exit(1)
		}
		fmt.Printf("Signed OTA manifest written to %s (sha256=%s, code=%d)\n", *out, sum, *code)
	case "verify":
		fs := flag.NewFlagSet("verify", flag.ExitOnError)
		pubPath := fs.String("pub", "", "Ed25519 public key file")
		manPath := fs.String("manifest", "", "manifest JSON file")
		payload := fs.String("payload", "", "optional payload file to hash-verify")
		minCode := fs.Int64("min-code", 0, "optional minimum version_code (anti-rollback)")
		_ = fs.Parse(os.Args[2:])

		pubBytes, err := loadKey(*pubPath, ed25519.PublicKeySize)
		if err != nil {
			fmt.Fprintln(os.Stderr, "pubkey error:", err)
			os.Exit(1)
		}
		raw, err := os.ReadFile(*manPath)
		if err != nil {
			fmt.Fprintln(os.Stderr, "manifest read error:", err)
			os.Exit(1)
		}
		var m Manifest
		if err := json.Unmarshal(raw, &m); err != nil {
			fmt.Fprintln(os.Stderr, "manifest parse error:", err)
			os.Exit(1)
		}
		if err := verifyManifest(ed25519.PublicKey(pubBytes), m, *payload, *minCode); err != nil {
			fmt.Fprintln(os.Stderr, "VERIFY FAILED:", err)
			os.Exit(1)
		}
		fmt.Printf("VERIFIED: %s %s (device=%s, code=%d, channel=%s)\n", m.OS, m.VersionName, m.Device, m.VersionCode, m.Channel)
	default:
		fmt.Fprintln(os.Stderr, "unknown command:", os.Args[1])
		os.Exit(2)
	}
}
