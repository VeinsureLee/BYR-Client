//go:build !android

package platform

import "image/color"

func NavigationBarColor(surface color.NRGBA) color.NRGBA { return surface }
