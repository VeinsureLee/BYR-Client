package org.byrclient.android;

import android.app.Activity;
import android.app.Fragment;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.view.View;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

@SuppressWarnings("deprecation") // GioActivity is a framework Activity (not AndroidX).
public final class MediaBridge {
    private static final int OK = 0, CANCELLED = 1, UNAVAILABLE = 2, WRITE_ERROR = 3;
    private static final int CREATE_DOCUMENT = 1;

    private static native boolean isCancelled(int id);
    // False when Go no longer owns the request; do not leave a document behind.
    private static native boolean complete(int id, int result);

    public static byte[] cacheDir(Context context) {
        return context.getCacheDir().getAbsolutePath().getBytes(StandardCharsets.UTF_8);
    }

    public static void startExport(View view, int id, String path, String name, String mime) {
        if (!(view.getContext() instanceof Activity)) {
            complete(id, UNAVAILABLE);
            return;
        }
        Activity activity = (Activity) view.getContext();
        activity.runOnUiThread(() -> {
            if (isCancelled(id)) return;
            if (activity.isFinishing() || activity.isDestroyed()) {
                complete(id, UNAVAILABLE);
                return;
            }
            ExportFragment fragment = new ExportFragment();
            // Do not persist a live request or a private path across process death.
            fragment.id = id;
            fragment.path = path;
            try {
                activity.getFragmentManager().beginTransaction().add(fragment, "byr-export-" + id).commitNow();
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(mime);
                intent.putExtra(Intent.EXTRA_TITLE, name);
                fragment.startActivityForResult(intent, CREATE_DOCUMENT);
            } catch (RuntimeException e) {
                fragment.id = 0;
                fragment.remove();
                complete(id, UNAVAILABLE);
            }
        });
    }

    public static final class ExportFragment extends Fragment {
        private int id;
        private String path;

        private void remove() {
            if (isAdded()) getFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
        }

        @Override public void onActivityResult(int request, int result, Intent data) {
            super.onActivityResult(request, result, data);
            if (request != CREATE_DOCUMENT) return;
            int current = id;
            id = 0;
            Uri uri = result == Activity.RESULT_OK && data != null ? data.getData() : null;
            if (uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
                ContentResolver resolver = getActivity().getContentResolver();
                String source = path;
                new Thread(() -> writeDocument(resolver, uri, current, source), "byr-export").start();
            } else if (current != 0) {
                complete(current, result == Activity.RESULT_CANCELED ? CANCELLED : WRITE_ERROR);
            }
            remove();
        }

        @Override public void onDestroy() {
            if (id != 0) complete(id, UNAVAILABLE);
            super.onDestroy();
        }
    }

    private static void writeDocument(ContentResolver resolver, Uri uri, int id, String source) {
        boolean written = false;
        try {
            if (source == null || isCancelled(id)) return;
            try (FileInputStream input = new FileInputStream(source);
                 OutputStream output = resolver.openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("Document provider returned no output stream");
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = input.read(buffer)) != -1; ) {
                    if (isCancelled(id)) return;
                    output.write(buffer, 0, n);
                }
            } // Success requires both streams to close, including provider close.
            written = complete(id, OK);
        } catch (IOException | RuntimeException ignored) {
            // The UI offers a retry. Do not expose provider paths or URIs.
        } finally {
            if (!written) {
                try {
                    DocumentsContract.deleteDocument(resolver, uri);
                } catch (Exception ignored) {
                    // Some providers don't support deletion; cleanup is best effort.
                }
                complete(id, WRITE_ERROR);
            }
        }
    }
}
