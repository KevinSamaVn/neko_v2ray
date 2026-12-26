package main

import (
	"embed"
	"encoding/base64"
	"encoding/json"
	"strings"
)

//go:embed ui
var ui embed.FS

// page is the whole interface in one document, so that the window never loads anything from disk or
// from the network.
func page(language string) string {
	read := func(name string) string {
		raw, err := ui.ReadFile("ui/" + name)
		if err != nil {
			panic(err)
		}
		return string(raw)
	}
	data := func(name, kind string) string {
		return "data:" + kind + ";base64," + base64.StdEncoding.EncodeToString([]byte(read(name)))
	}
	sounds := map[string]string{}
	files, _ := ui.ReadDir("ui/sounds")
	for _, f := range files {
		sounds[strings.TrimSuffix(strings.TrimPrefix(f.Name(), "sfx_"), ".wav")] = data("sounds/"+f.Name(), "audio/wav")
	}
	list, _ := json.Marshal(sounds)
	style := strings.Replace(read("style.css"), "FONT", data("vt323.ttf", "font/ttf"), 1)
	return strings.NewReplacer("/*STYLE*/", style, "/*SCRIPT*/", read("en.js")+"\nconst SOUNDS="+string(list)+";\n"+read("tour.js")+"\nconst ART="+read("neko_tour.json")+";\n"+read("log.js")+"\n"+read("orders.js")+"\n"+read("app.js"),
		"{{LANGUAGE}}", language, "{{LOGO}}", data("logo.png", "image/png")).Replace(read("index.html"))
}
