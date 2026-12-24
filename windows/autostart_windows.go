package main

import (
	"encoding/xml"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"unicode/utf16"

	"golang.org/x/sys/windows"
)

const taskName = "Neko v2ray"

func schtasks(arguments ...string) error {
	system, err := windows.GetSystemDirectory()
	if err != nil {
		return err
	}
	command := exec.Command(filepath.Join(system, "schtasks.exe"), arguments...)
	command.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: windows.CREATE_NO_WINDOW}
	return command.Run()
}

func autostartOn() bool {
	system, err := windows.GetSystemDirectory()
	if err != nil {
		return false
	}
	_, err = os.Stat(filepath.Join(system, "Tasks", taskName))
	return err == nil
}

// The program needs administrator rights, which Windows does not give to what the Run key starts. A
// task can have them without a question at every logon. Written as XML, because schtasks would
// otherwise not start it on battery and end it after three days.
const task = `<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
<Triggers><LogonTrigger><UserId>USER</UserId></LogonTrigger></Triggers>
<Principals><Principal id="Author"><UserId>USER</UserId><LogonType>InteractiveToken</LogonType><RunLevel>HighestAvailable</RunLevel></Principal></Principals>
<Settings><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries><StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
<ExecutionTimeLimit>PT0S</ExecutionTimeLimit><Priority>5</Priority></Settings>
<Actions Context="Author"><Exec><Command>PROGRAM</Command><Arguments>-hidden</Arguments></Exec></Actions>
</Task>`

func setAutostart(on bool) error {
	if !on {
		return schtasks("/delete", "/tn", taskName, "/f")
	}
	program, err := os.Executable()
	if err != nil {
		return err
	}
	token := windows.GetCurrentProcessToken()
	user, err := token.GetTokenUser()
	if err != nil {
		return err
	}
	escaped := func(text string) string {
		var b strings.Builder
		_ = xml.EscapeText(&b, []byte(text))
		return b.String()
	}
	text := strings.NewReplacer("USER", user.User.Sid.String(), "PROGRAM", escaped(`"`+program+`"`)).Replace(task)
	raw := []byte{0xff, 0xfe}
	for _, unit := range utf16.Encode([]rune(text)) {
		raw = append(raw, byte(unit), byte(unit>>8))
	}
	file, err := os.CreateTemp("", "neko-*.xml")
	if err != nil {
		return err
	}
	defer os.Remove(file.Name())
	if _, err = file.Write(raw); err == nil {
		err = file.Close()
	}
	if err != nil {
		return err
	}
	return schtasks("/create", "/tn", taskName, "/xml", file.Name(), "/f")
}
