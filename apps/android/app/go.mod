module github.com/VeinsureLee/BYR-Client/apps/android/app

go 1.25.6

require (
	gioui.org v0.10.3
	gioui.org/x v0.10.3
	git.wow.st/gmp/jni v0.0.0-20210610011705-34026c7e22d0
	github.com/VeinsureLee/BYR-Client/core v0.0.0
	golang.org/x/exp/shiny v0.0.0-20250408133849-7e4ce0ab07d0
)

require (
	gioui.org/cmd v0.10.3 // indirect
	gioui.org/shader v1.0.9 // indirect
	github.com/akavel/rsrc v0.10.1 // indirect
	github.com/go-text/typesetting v0.3.5 // indirect
	github.com/godbus/dbus/v5 v5.2.2 // indirect
	golang.org/x/exp v0.0.0-20250408133849-7e4ce0ab07d0 // indirect
	golang.org/x/image v0.26.0 // indirect
	golang.org/x/mod v0.30.0 // indirect
	golang.org/x/net v0.48.0 // indirect
	golang.org/x/sync v0.19.0 // indirect
	golang.org/x/sys v0.39.0 // indirect
	golang.org/x/text v0.32.0 // indirect
	golang.org/x/tools v0.39.0 // indirect
)

replace github.com/VeinsureLee/BYR-Client/core => ../../../core

tool gioui.org/cmd/gogio
