package portable

import (
	"context"
	"errors"
	"os"
	"path/filepath"
)

// Asset transfers a forum resource to an immediate child of the private
// staging directory. The host owns the destination and its cleanup.
func (b *Bridge) Asset(id, rawURL, destination string) string {
	ctx, finish, err := b.begin(id)
	if err != nil {
		return reply(nil, err, false)
	}
	defer finish()
	if err := ctx.Err(); err != nil {
		return reply(nil, err, false)
	}
	name, err := b.stageName(destination)
	if err != nil {
		return reply(nil, err, false)
	}
	data, err := b.app.FetchAsset(ctx, rawURL)
	if err != nil {
		return reply(nil, err, false)
	}
	if err := b.saveAsset(ctx, name, data); err != nil {
		return reply(nil, err, false)
	}
	return reply(len(data), nil, false)
}

func (b *Bridge) saveAsset(ctx context.Context, name string, data []byte) error {
	if err := os.MkdirAll(b.staging, 0700); err != nil {
		return err
	}
	root, err := os.OpenRoot(b.staging)
	if err != nil {
		return err
	}
	defer root.Close()
	tmp, err := os.CreateTemp(b.staging, ".media-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	_, writeErr := tmp.Write(data)
	closeErr := tmp.Close()
	if err := errors.Join(writeErr, closeErr); err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	return root.Rename(filepath.Base(tmp.Name()), name)
}

func (b *Bridge) upload(ctx context.Context, args arguments) (any, error) {
	name, err := b.stageName(args.Path)
	if err != nil {
		return nil, err
	}
	root, err := os.OpenRoot(b.staging)
	if err != nil {
		return nil, err
	}
	defer root.Close()
	in, err := root.Open(name)
	if err != nil {
		return nil, err
	}
	defer in.Close()
	return b.app.UploadAttachment(ctx, args.Board, args.ID, args.Name, in)
}

func (b *Bridge) stageName(path string) (string, error) {
	if !filepath.IsAbs(path) || filepath.Dir(filepath.Clean(path)) != b.staging {
		return "", errInvalidRequest
	}
	return filepath.Base(path), nil
}
