//go:build !android

package platform

import (
	"context"
	"io"

	"gioui.org/io/event"
)

type Media struct{}

func (*Media) Listen(event.Event) {}

func (*Media) SaveDocument(context.Context, string, string, func(io.Writer) error) error {
	return ErrMediaUnavailable
}
