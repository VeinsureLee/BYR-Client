package platform

// #include <android/api-level.h>
import "C"

import "image/color"

// NavigationBarColor keeps the system's white navigation buttons legible on
// API 24–25, which cannot switch to dark icons on light surfaces.
func NavigationBarColor(surface color.NRGBA) color.NRGBA {
	if level := C.android_get_device_api_level(); level >= 26 {
		return surface
	}
	return color.NRGBA{A: 0xFF}
}
