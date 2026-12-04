//go:build windows

package desktop

import (
	"fmt"
	"syscall"
	"unsafe"

	"github.com/egoist/mygo"
)

var nativeUser32 = syscall.NewLazyDLL("user32.dll")

func nativeSurface(w *mygo.Window) (uintptr, error) {
	class, _ := syscall.UTF16PtrFromString("MyGoSurface")
	child, _, _ := nativeUser32.NewProc("FindWindowExW").Call(w.NativeHandle(), 0, uintptr(unsafe.Pointer(class)), 0)
	if child == 0 {
		return 0, fmt.Errorf("native surface not found")
	}
	return child, nil
}

// Send input only to this test's own native surface. Coordinates are DIPs
// verified against default-window captures, then converted using actual DPI.
func nativeTopNavClick(w *mygo.Window, page string) error {
	// Negative offsets are measured from the right edge of the client area.
	x, known := map[string]float64{
		"home": 67, "top": 162, "timeline": 262, "favorites": 365,
		"search": -333, "contacts": -238, "compose": -143, "self": -60, "settings": -60,
	}[page]
	if !known {
		return fmt.Errorf("no top navigation target for %s", page)
	}
	child, err := nativeSurface(w)
	if err != nil {
		return err
	}
	d, _, _ := nativeUser32.NewProc("GetDpiForWindow").Call(w.NativeHandle())
	scale := float64(d) / 96
	px := int(x * scale)
	if px < 0 {
		var r struct{ Left, Top, Right, Bottom int32 }
		ok, _, _ := nativeUser32.NewProc("GetClientRect").Call(child, uintptr(unsafe.Pointer(&r)))
		if ok == 0 {
			return fmt.Errorf("client size unavailable")
		}
		px += int(r.Right)
	}
	send := nativeUser32.NewProc("SendMessageW")
	point := uintptr(uint16(px)) | uintptr(uint16(25*scale))<<16
	send.Call(child, 0x0200, 0, point) // WM_MOUSEMOVE
	send.Call(child, 0x0201, 1, point) // WM_LBUTTONDOWN
	send.Call(child, 0x0202, 0, point) // WM_LBUTTONUP
	return nil
}

func nativeMeMenuChoose(w *mygo.Window, page string) error {
	child, err := nativeSurface(w)
	if err != nil {
		return err
	}
	key := uintptr(0x24) // VK_HOME: first 我 menu item, 个人中心
	if page == "settings" {
		key = 0x23 // VK_END: last item, 设置
	}
	send := nativeUser32.NewProc("SendMessageW")
	for _, k := range []uintptr{key, 0x0D} { // VK_RETURN chooses the item
		send.Call(child, 0x0100, k, 1)
		send.Call(child, 0x0101, k, 0xC0000001)
	}
	return nil
}
