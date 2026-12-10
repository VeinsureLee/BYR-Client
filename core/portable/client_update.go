package portable

import "runtime"

// CheckForClientUpdate runs independently of the active forum account.
func (b *Bridge) CheckForClientUpdate(id, version string) string {
	ctx, finish, err := b.begin(id)
	if err != nil {
		return reply(nil, err, false)
	}
	defer finish()
	update, err := b.app.CheckForClientUpdate(ctx, version, runtime.GOOS, runtime.GOARCH)
	return reply(update, err, false)
}
