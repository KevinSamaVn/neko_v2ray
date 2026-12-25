package main

import (
	"context"
	"errors"
	"os"
	"slices"
	"time"

	"nekovpn.org/nekowin/internal/neko"
)

const syncEvery = 30 * time.Minute

// accountView is what the window learns of the account. The token stays here.
type accountView struct {
	User   string    `json:"user"`
	Name   string    `json:"name"`
	Synced time.Time `json:"synced"`
	// Ended is set when the user has to sign in again. The plans stay until then.
	Ended   bool   `json:"ended"`
	Message string `json:"message"`
	neko.Avatar
	Unusable []neko.Ended `json:"unusable"`
}

// synced tells the window what a sync changed.
type synced struct {
	OTP     bool   `json:"otp"`
	Message string `json:"message"`
	Added   int    `json:"added"`
	Gone    int    `json:"gone"`
	Plans   int    `json:"plans"`
}

func (a *App) accountView() *accountView {
	c := a.data.Account
	if c == nil {
		return nil
	}
	return &accountView{User: c.User, Name: c.Name, Synced: c.Synced, Ended: c.Token == "", Message: a.accountError, Avatar: c.Avatar, Unusable: c.Unusable}
}

func (a *App) token() (string, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.data.Account == nil || a.data.Account.Token == "" {
		return "", neko.ErrSignedOut
	}
	token, err := unseal(a.data.Account.Token)
	if err != nil {
		return "", neko.ErrSignedOut
	}
	return token, nil
}

func (a *App) signIn(user, password, otp string) (*synced, error) {
	a.portal.Lock()
	defer a.portal.Unlock()
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	answer, err := neko.AskPortal(ctx, "login", "", map[string]string{"username": user, "password": password, "otp": otp, "device": "Windows"})
	if answer != nil && answer.NeedOTP {
		return &synced{OTP: true, Message: answer.Error}, nil
	}
	if err != nil {
		return nil, err
	}
	sealed, err := seal(answer.Token)
	if err != nil {
		return nil, err
	}
	before, _, _ := a.inUse()
	err = a.edit(func(d *neko.Data) error {
		if d.Account != nil && d.Account.User != answer.User.Username {
			d.SignOut()
		}
		d.Account = &neko.Account{User: answer.User.Username, Name: answer.User.Name, Token: sealed}
		return nil
	})
	if err != nil {
		return nil, err
	}
	result, err := a.follow(answer, before)
	a.mu.Lock()
	a.asked, a.accountError = time.Now(), ""
	if err != nil {
		a.accountError = err.Error()
	}
	a.mu.Unlock()
	a.changed()
	return result, err
}

func (a *App) sync() (*synced, error) {
	a.portal.Lock()
	defer a.portal.Unlock()
	a.mu.Lock()
	a.asked = time.Now()
	a.mu.Unlock()
	result, err := a.syncNow()
	a.mu.Lock()
	a.accountError = ""
	if err != nil && a.data.Account != nil {
		a.accountError = err.Error()
	}
	a.mu.Unlock()
	a.changed()
	return result, err
}

func (a *App) syncNow() (*synced, error) {
	token, err := a.token()
	if err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	answer, err := neko.AskPortal(ctx, "sync", token, nil)
	if errors.Is(err, neko.ErrSignedOut) {
		_ = a.edit(func(d *neko.Data) error { d.Account.Token = ""; return nil })
	}
	if err != nil {
		return nil, err
	}
	before, _, _ := a.inUse()
	return a.follow(answer, before)
}

// follow makes the subscriptions match the answer, then lets a running tunnel follow. Nothing is
// taken away when the portal could not tell the plans.
func (a *App) follow(answer *neko.PortalAnswer, before []neko.Server) (*synced, error) {
	a.followAvatar(answer.User.Avatar)
	if answer.Plans == nil {
		return nil, errors.Join(a.applyIfChanged(before), neko.ErrBusy)
	}
	result := &synced{Plans: len(*answer.Plans)}
	var download []neko.Subscription
	err := a.edit(func(d *neko.Data) error {
		download, result.Gone = d.Match(*answer.Plans)
		d.Account.Unusable = answer.Ended
		return nil
	})
	if err != nil {
		return nil, err
	}
	var failed error
	if slices.ContainsFunc(*answer.Plans, func(p neko.Plan) bool { return !p.Usable() }) {
		failed = neko.ErrBusy
	}
	for _, sub := range download {
		ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
		found, err := neko.Download(ctx, &sub)
		cancel()
		if err != nil {
			failed = err
			continue
		}
		isNew := true
		if err := a.edit(func(d *neko.Data) error {
			isNew = !slices.ContainsFunc(d.Subscriptions, func(s neko.Subscription) bool { return s.ID == sub.ID })
			d.Replace(sub, found)
			return nil
		}); err != nil {
			return nil, err
		}
		if isNew {
			result.Added++
		}
	}
	if failed == nil {
		_ = a.edit(func(d *neko.Data) error { d.Account.Synced = time.Now(); return nil })
	}
	if err := a.applyIfChanged(before); err != nil {
		return result, err
	}
	return result, failed
}

const avatarFile = "avatar"

// followAvatar fetches the picture once. Without it the cat is shown, and the next sync tries again.
func (a *App) followAvatar(now neko.Avatar) {
	a.mu.Lock()
	was := a.data.Account.Avatar
	a.mu.Unlock()
	if now.Seed == "" || now == was {
		return
	}
	keep := now
	if now.Image != "" {
		keep.Image = ""
		if token, err := a.token(); err == nil {
			ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
			defer cancel()
			if raw, err := neko.PortalPicture(ctx, token); err == nil && os.WriteFile(a.file(avatarFile), raw, 0o600) == nil {
				keep.Image = now.Image
			}
		}
	}
	if keep.Image == "" {
		_ = os.Remove(a.file(avatarFile))
	}
	_ = a.edit(func(d *neko.Data) error { d.Account.Avatar = keep; return nil })
}

// avatar returns the picture of the account as a data URL, or "".
func (a *App) avatar() string {
	raw, err := os.ReadFile(a.file(avatarFile))
	if err != nil {
		return ""
	}
	return dataURL(raw)
}

func (a *App) signOut(everywhere bool) error {
	a.portal.Lock()
	defer a.portal.Unlock()
	token, err := a.token()
	path := "logout"
	if everywhere {
		path = "logout-all"
	}
	if err == nil {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		// Signing out here works without the portal, but only the portal can end the other devices.
		if _, err := neko.AskPortal(ctx, path, token, struct{}{}); err != nil && everywhere && !errors.Is(err, neko.ErrSignedOut) {
			return err
		}
	}
	before, _, _ := a.inUse()
	if err := a.edit(func(d *neko.Data) error { d.SignOut(); return nil }); err != nil {
		return err
	}
	_ = os.Remove(a.file(avatarFile))
	a.mu.Lock()
	a.accountError = ""
	a.mu.Unlock()
	return a.applyIfChanged(before)
}

// syncIfOld is called when the window comes to the front.
func (a *App) syncIfOld() error {
	a.mu.Lock()
	due := a.data.Account != nil && a.data.Account.Token != "" && time.Since(a.asked) > 10*time.Minute
	a.mu.Unlock()
	if due {
		_, _ = a.sync()
	}
	return nil
}

// keepInStep syncs at the start and from time to time, sooner after a failure.
func (a *App) keepInStep() {
	for {
		wait := syncEvery
		if _, err := a.token(); err == nil {
			if _, err := a.sync(); err != nil {
				wait = 3 * time.Minute
			}
		}
		time.Sleep(wait)
	}
}
