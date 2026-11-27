//go:build !windows

package desktop

import (
	"errors"

	"github.com/egoist/mygo"
)

func nativeTopNavClick(*mygo.Window, string) error {
	return errors.New("native input regression is Windows-only")
}

func nativeMeMenuChoose(w *mygo.Window, page string) error {
	return nativeTopNavClick(w, page)
}
