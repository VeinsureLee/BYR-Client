package platform

/*
#include <jni.h>
*/
import "C"

import (
	"context"
	"errors"
	"io"
	"os"
	"sync"
	"sync/atomic"
	"time"

	"gioui.org/app"
	"gioui.org/io/event"
	"git.wow.st/gmp/jni"
)

const mediaClass = "org.byrclient.android.MediaBridge"

type Media struct {
	mu   sync.Mutex
	view jni.Object
}

func (m *Media) Listen(e event.Event) {
	view, ok := e.(app.AndroidViewEvent)
	if !ok {
		return
	}
	m.mu.Lock()
	defer m.mu.Unlock()
	_ = jni.Do(jni.JVMFor(app.JavaVM()), func(env jni.Env) error {
		if m.view != 0 {
			jni.DeleteGlobalRef(env, m.view)
			m.view = 0
		}
		if view.Valid() {
			m.view = jni.NewGlobalRef(env, jni.Object(view.View))
		}
		return nil
	})
}

func withMediaBridge(f func(jni.Env, jni.Class, jni.Value) error) error {
	if app.JavaVM() == 0 || app.AppContext() == 0 {
		return ErrMediaUnavailable
	}
	return jni.Do(jni.JVMFor(app.JavaVM()), func(env jni.Env) error {
		ctx := jni.Object(app.AppContext())
		cls, err := jni.LoadClass(env, jni.ClassLoaderFor(env, ctx), mediaClass)
		if err != nil {
			return ErrMediaUnavailable
		}
		return f(env, cls, jni.Value(ctx))
	})
}

func stageAndroidMedia(ctx context.Context, fill func(io.Writer) error) (string, error) {
	var dir string
	err := withMediaBridge(func(env jni.Env, cls jni.Class, appCtx jni.Value) error {
		method := jni.GetStaticMethodID(env, cls, "cacheDir", "(Landroid/content/Context;)[B")
		result, err := jni.CallStaticObjectMethod(env, cls, method, appCtx)
		if err != nil || result == 0 {
			return ErrMediaUnavailable
		}
		dir = string(jni.GetByteArrayElements(env, jni.ByteArray(result)))
		return nil
	})
	if err != nil {
		return "", err
	}
	return stageMedia(ctx, dir, fill)
}

func (m *Media) SaveDocument(ctx context.Context, name, mime string, fill func(io.Writer) error) error {
	path, err := stageAndroidMedia(ctx, fill)
	if err != nil {
		return err
	}
	defer os.Remove(path)
	// The system picker allows human interaction; the deadline also prevents
	// a stalled provider or lost activity callback from wedging the UI.
	ctx, cancel := context.WithTimeout(ctx, 5*time.Minute)
	defer cancel()
	return waitForMedia(ctx, func(id int32) error {
		m.mu.Lock()
		defer m.mu.Unlock()
		if m.view == 0 {
			return ErrMediaUnavailable
		}
		return withMediaBridge(func(env jni.Env, cls jni.Class, _ jni.Value) error {
			method := jni.GetStaticMethodID(env, cls, "startExport", "(Landroid/view/View;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V")
			return jni.CallStaticVoidMethod(env, cls, method, jni.Value(m.view), jni.Value(id),
				jni.Value(jni.JavaString(env, path)), jni.Value(jni.JavaString(env, name)), jni.Value(jni.JavaString(env, mime)))
		})
	})
}

var mediaRequests sync.Map // int32 -> *mediaRequest
var mediaID atomic.Int32

type mediaRequest struct {
	ctx    context.Context
	result chan error
}

func waitForMedia(ctx context.Context, start func(int32) error) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	id := mediaID.Add(1)
	req := &mediaRequest{ctx: ctx, result: make(chan error, 1)}
	mediaRequests.Store(id, req)
	defer mediaRequests.Delete(id)
	if err := start(id); err != nil {
		return err
	}
	select {
	case err := <-req.result:
		return err
	case <-ctx.Done():
		if _, removed := mediaRequests.LoadAndDelete(id); removed {
			return ctx.Err()
		}
		// The native callback already claimed the result.
		return <-req.result
	}
}

//export Java_org_byrclient_android_MediaBridge_isCancelled
func Java_org_byrclient_android_MediaBridge_isCancelled(env *C.JNIEnv, _ C.jclass, id C.jint) C.jboolean {
	if req, ok := mediaRequests.Load(int32(id)); ok && req.(*mediaRequest).ctx.Err() == nil {
		return C.JNI_FALSE
	}
	return C.JNI_TRUE
}

//export Java_org_byrclient_android_MediaBridge_complete
func Java_org_byrclient_android_MediaBridge_complete(env *C.JNIEnv, _ C.jclass, id, status C.jint) C.jboolean {
	value, ok := mediaRequests.LoadAndDelete(int32(id))
	if !ok {
		return C.JNI_FALSE
	}
	req := value.(*mediaRequest)
	err := req.ctx.Err()
	accepted := err == nil
	if accepted {
		switch status {
		case 0:
		case 1:
			err = context.Canceled
		case 2:
			err = ErrMediaUnavailable
		default:
			err = errors.New("系统未能写入文件")
		}
	}
	req.result <- err
	if accepted {
		return C.JNI_TRUE
	}
	return C.JNI_FALSE
}
