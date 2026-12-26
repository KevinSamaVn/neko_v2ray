package main

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"nekovpn.org/nekowin/internal/engine"
	"nekovpn.org/nekowin/internal/neko"
)

const laterFor = 24 * time.Hour

// watchReleases looks for a newer version at the start and every few hours.
func (a *App) watchReleases() {
	_ = os.Remove(setupFile())
	for {
		wait := 6 * time.Hour
		ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		raw, _, err := neko.Fetch(ctx, neko.ReleaseAPI, 1<<20)
		cancel()
		if err != nil {
			wait = 10 * time.Minute
		} else if r := neko.ParseRelease(raw); r != nil && neko.Newer(r.Version, version) && !a.putOff(r.Version) {
			a.mu.Lock()
			a.release = r
			a.mu.Unlock()
			a.changed()
		}
		time.Sleep(wait)
	}
}

func (a *App) putOff(version string) bool {
	raw, _ := os.ReadFile(a.file("later.txt"))
	name, until, _ := strings.Cut(string(raw), " ")
	at, _ := strconv.ParseInt(until, 10, 64)
	return name == version && time.Until(time.Unix(at, 0)) > 0
}

func (a *App) later() {
	a.mu.Lock()
	r := a.release
	a.release = nil
	a.mu.Unlock()
	if r != nil {
		_ = os.WriteFile(a.file("later.txt"), []byte(r.Version+" "+strconv.FormatInt(time.Now().Add(laterFor).Unix(), 10)), 0o600)
	}
	a.changed()
}

// setupFile lies beside the program, where only an administrator can write: what is there runs as one.
func setupFile() string {
	program, _ := os.Executable()
	return filepath.Join(filepath.Dir(program), "update.exe")
}

// installUpdate downloads the installer and starts it; it ends this program itself. A copy that was only
// unpacked has no installer, so the page with the files opens.
func (a *App) installUpdate() error {
	a.mu.Lock()
	r := a.release
	a.mu.Unlock()
	if r == nil {
		return nil
	}
	if _, err := os.Stat(filepath.Join(filepath.Dir(setupFile()), "Uninstall.exe")); err != nil || r.Setup == "" {
		return browse(neko.ReleasePage)
	}
	if err := a.downloadSetup(r); err != nil {
		engine.Note(err)
		_ = os.Remove(setupFile())
		return errUpdate
	}
	return run(setupFile())
}

func (a *App) downloadSetup(r *neko.Release) error {
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Minute)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, r.Setup, nil)
	if err != nil {
		return err
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return errUpdate
	}
	file, err := os.OpenFile(setupFile(), os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o700)
	if err != nil {
		return err
	}
	defer file.Close()
	sum, done, told := sha256.New(), int64(0), int64(-1)
	for {
		n, err := io.CopyN(io.MultiWriter(file, sum), resp.Body, 256<<10)
		done += n
		if share := done * 100 / max(r.Size, 1); share != told {
			told = share
			a.emit("download", share)
		}
		if err == io.EOF {
			break
		}
		if err != nil || done > r.Size {
			return errUpdate
		}
	}
	if hex.EncodeToString(sum.Sum(nil)) != r.SHA256 {
		return errUpdate
	}
	return file.Close()
}

// saveLog writes the text into the folder for downloads, with the mark that has every editor of Windows read it as UTF-8.
func (a *App) saveLog(text string) (string, error) {
	return a.saveDownload("NekoV2ray_log_", ".txt", []byte("\ufeff"+strings.ReplaceAll(text, "\n", "\r\n")))
}

// saveDownload writes a file into the folder for downloads and shows it there.
func (a *App) saveDownload(name, ending string, raw []byte) (string, error) {
	home, err := os.UserHomeDir()
	if err != nil {
		return "", err
	}
	folder := filepath.Join(home, "Downloads")
	if _, err := os.Stat(folder); err != nil {
		folder = a.folder
	}
	path := filepath.Join(folder, name+time.Now().Format("2006-01-02_15-04-05")+ending)
	if err := os.WriteFile(path, raw, 0o600); err != nil {
		return "", err
	}
	return path, reveal(path)
}
