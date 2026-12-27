// bharat-crypto: Static ARM64 SHA-256 & AES-256-GCM encryption CLI for Bharat-OS.
package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"io"
	"os"
)

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: bharat-crypto <sha256-file|sha256-text|encrypt-test> [arg]")
		os.Exit(2)
	}
	switch os.Args[1] {
	case "sha256-text":
		s := ""
		if len(os.Args) > 2 {
			s = os.Args[2]
		}
		sum := sha256.Sum256([]byte(s))
		fmt.Println(hex.EncodeToString(sum[:]))
	case "sha256-file":
		if len(os.Args) < 3 {
			fmt.Fprintln(os.Stderr, "missing file path")
			os.Exit(2)
		}
		f, err := os.Open(os.Args[2])
		if err != nil {
			fmt.Fprintln(os.Stderr, err)
			os.Exit(1)
		}
		defer f.Close()
		h := sha256.New()
		if _, err := io.Copy(h, f); err != nil {
			fmt.Fprintln(os.Stderr, err)
			os.Exit(1)
		}
		fmt.Println(hex.EncodeToString(h.Sum(nil)))
	case "encrypt-test":
		key := make([]byte, 32)
		_, _ = rand.Read(key)
		block, _ := aes.NewCipher(key)
		gcm, _ := cipher.NewGCM(block)
		nonce := make([]byte, gcm.NonceSize())
		_, _ = rand.Read(nonce)
		msg := []byte("bharat-os-arm64-self-test")
		ct := gcm.Seal(nonce, nonce, msg, nil)
		pt, err := gcm.Open(nil, ct[:gcm.NonceSize()], ct[gcm.NonceSize():], nil)
		if err != nil || string(pt) != string(msg) {
			fmt.Fprintln(os.Stderr, "FAIL")
			os.Exit(1)
		}
		fmt.Printf("PASS: AES-256-GCM round-trip verified (%dB ciphertext)\n", len(ct))
	default:
		fmt.Fprintln(os.Stderr, "unknown command:", os.Args[1])
		os.Exit(2)
	}
}
