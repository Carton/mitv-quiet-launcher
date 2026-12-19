package local.mitv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Checks GitHub Releases, verifies the APK, then hands it to the system installer. */
public final class UpdateActivity extends Activity {
    private static final String TAG = "QuietTVUpdate";
    private static final int STATE_CHECKING = 0, STATE_LATEST = 1, STATE_AVAILABLE = 2,
        STATE_DOWNLOADING = 3, STATE_READY = 4, STATE_FAILED = 5;
    private static final Object DOWNLOAD_LOCK = new Object();

    private final Handler handler = new Handler();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView version, status, detail, primary, secondary;
    private ProgressBar progress;
    private String installedVersion = "?";
    private int installedCode;
    private Signature[] installedSignatures;
    private String latestTag;
    private String failure;
    private boolean retryDownload;
    private int state = -1;
    private int generation;
    private volatile boolean closed;

    private static final class NoReleaseException extends Exception {}

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES);
            installedVersion = info.versionName == null ? "?" : info.versionName;
            installedCode = info.versionCode;
            installedSignatures = info.signatures;
        } catch (PackageManager.NameNotFoundException error) {
            finish();
            return;
        }
        buildLayout();
        startCheck();
    }

    private int dp(int value) { return Ui.dp(this, value); }

    private TextView button(String label, Runnable action, int normal) {
        TextView view = Ui.text(this, label, 16, Color.WHITE);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        Ui.focusable(view, normal, 10);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BACKGROUND);
        root.setPadding(dp(24), dp(10), dp(24), dp(18));
        setContentView(root);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(44)));
        TextView back = button(getString(R.string.reader_back), this::finish, Color.TRANSPARENT);
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(78), dp(36)));
        TextView title = Ui.text(this, getString(R.string.check_for_updates), 22, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(14), 0, 0, 0);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(14), dp(18), dp(14));
        panel.setBackground(Ui.shape(this, 0xff24282d, 0, 12));
        LinearLayout.LayoutParams panelLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        panelLayout.topMargin = dp(4);
        root.addView(panel, panelLayout);

        version = Ui.text(this, "", 15, Ui.MUTED);
        panel.addView(version, new LinearLayout.LayoutParams(-1, dp(24)));
        status = Ui.text(this, "", 24, Color.WHITE);
        status.setPadding(0, dp(10), 0, 0);
        panel.addView(status, new LinearLayout.LayoutParams(-1, -2));
        detail = Ui.text(this, "", 15, 0xffc7cdd6);
        detail.setLineSpacing(dp(4), 1f);
        detail.setGravity(Gravity.TOP);
        detail.setPadding(0, dp(10), 0, 0);
        panel.addView(detail, new LinearLayout.LayoutParams(-1, 0, 1));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        panel.addView(progress, new LinearLayout.LayoutParams(-1, dp(18)));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, dp(12), 0, 0);
        panel.addView(buttons, new LinearLayout.LayoutParams(-1, dp(44)));
        primary = button("", this::onPrimary, 0xff31564e);
        buttons.addView(primary, new LinearLayout.LayoutParams(dp(196), dp(40)));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(dp(10), dp(40));
        View spacer = new View(this);
        buttons.addView(spacer, gap);
        secondary = button(getString(R.string.close), this::finish, 0xff30363d);
        buttons.addView(secondary, new LinearLayout.LayoutParams(dp(104), dp(40)));
    }

    private void onPrimary() {
        if (state == STATE_LATEST) startCheck();
        else if (state == STATE_AVAILABLE) startDownload();
        else if (state == STATE_FAILED) {
            if (retryDownload && latestTag != null) startDownload();
            else startCheck();
        } else if (state == STATE_READY) launchInstaller();
    }

    private void render() {
        version.setText(getString(R.string.update_current_version, installedVersion));
        secondary.setVisibility(View.VISIBLE);
        switch (state) {
            case STATE_CHECKING:
                status.setText(R.string.update_checking);
                detail.setText("");
                progress.setVisibility(View.GONE);
                primary.setVisibility(View.GONE);
                break;
            case STATE_LATEST:
                status.setText(getString(R.string.update_latest, latestTag));
                detail.setText("");
                progress.setVisibility(View.GONE);
                primary.setText(R.string.update_retry);
                primary.setVisibility(View.VISIBLE);
                primary.requestFocus();
                break;
            case STATE_AVAILABLE:
                status.setText(getString(R.string.update_available, latestTag));
                detail.setText(getString(R.string.update_available_detail, installedVersion));
                progress.setVisibility(View.GONE);
                primary.setText(R.string.update_download_install);
                primary.setVisibility(View.VISIBLE);
                primary.requestFocus();
                break;
            case STATE_DOWNLOADING:
                status.setText(getString(R.string.update_downloading, latestTag, 0));
                detail.setText(R.string.update_download_detail);
                progress.setProgress(0);
                progress.setVisibility(View.VISIBLE);
                primary.setVisibility(View.GONE);
                break;
            case STATE_READY:
                status.setText(getString(R.string.update_ready, latestTag));
                detail.setText(R.string.update_ready_detail);
                progress.setVisibility(View.GONE);
                primary.setText(R.string.update_install_now);
                primary.setVisibility(View.VISIBLE);
                primary.requestFocus();
                break;
            case STATE_FAILED:
                status.setText(R.string.update_failed);
                detail.setText(failure == null ? "" : failure);
                progress.setVisibility(View.GONE);
                primary.setText(retryDownload ? R.string.update_download_install : R.string.update_retry);
                primary.setVisibility(View.VISIBLE);
                primary.requestFocus();
                break;
        }
    }

    private void fail(String message, boolean downloadRetry) {
        failure = message;
        retryDownload = downloadRetry;
        state = STATE_FAILED;
        render();
    }

    private void deliver(int token, Runnable action) {
        if (closed) return;
        handler.post(() -> {
            if (!closed && !isFinishing() && token == generation) action.run();
        });
    }

    private HttpURLConnection open(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)new URL(address).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "QuietTV/Update");
        connection.setRequestProperty("Accept", "text/html,application/octet-stream;q=0.9,*/*;q=0.8");
        if (connection instanceof javax.net.ssl.HttpsURLConnection) {
            LegacyTls.configure((javax.net.ssl.HttpsURLConnection)connection, getResources());
        }
        return connection;
    }

    private void startCheck() {
        final int token = ++generation;
        latestTag = null;
        retryDownload = false;
        failure = null;
        state = STATE_CHECKING;
        render();
        worker.execute(() -> {
            try {
                String tag = latestReleaseTag();
                deliver(token, () -> {
                    latestTag = tag;
                    state = UpdatePolicy.isNewer(tag, installedVersion) ? STATE_AVAILABLE : STATE_LATEST;
                    render();
                });
            } catch (NoReleaseException error) {
                deliver(token, () -> fail(getString(R.string.update_no_release), false));
            } catch (Exception error) {
                Log.w(TAG, "check failed: " + error.getClass().getSimpleName());
                deliver(token, () -> fail(getString(R.string.update_network_failed), false));
            }
        });
    }

    private String latestReleaseTag() throws Exception {
        HttpURLConnection connection = open(UpdatePolicy.LATEST_URL);
        try {
            int code = connection.getResponseCode();
            if (code == 404) throw new NoReleaseException();
            if (code < 300 || code >= 400) throw new IOException("HTTP " + code);
            String tag = UpdatePolicy.tagFromLatestLocation(connection.getHeaderField("Location"));
            if (tag == null) throw new IOException("Unexpected release location");
            return tag;
        } finally {
            connection.disconnect();
        }
    }

    private void startDownload() {
        if (latestTag == null || !UpdatePolicy.validTag(latestTag)) { startCheck(); return; }
        final String tag = latestTag;
        final int token = ++generation;
        retryDownload = false;
        failure = null;
        state = STATE_DOWNLOADING;
        render();
        worker.execute(() -> {
            File target = UpdateFileProvider.file(this);
            File part = null;
            HttpURLConnection connection = null;
            try {
                File directory = target.getParentFile();
                if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) throw new IOException("No update folder");
                part = File.createTempFile("quiet-tv-update-", ".part", directory);
                String address = UpdatePolicy.downloadUrl(tag);
                int redirects = 0;
                while (true) {
                    connection = open(address);
                    int code = connection.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String location = connection.getHeaderField("Location");
                        connection.disconnect();
                        connection = null;
                        if (redirects++ >= UpdatePolicy.MAX_REDIRECTS) throw new IOException("Too many redirects");
                        String next = UpdatePolicy.redirectTarget(location);
                        if (next == null) throw new IOException("Unexpected update redirect");
                        address = next;
                        continue;
                    }
                    if (code != 200) throw new IOException("HTTP " + code);
                    break;
                }
                long declared = connection.getContentLength();
                if (declared > UpdatePolicy.MAX_APK_BYTES) throw new IOException("Update package too large");
                long copied = 0, lastPost = 0;
                int lastPercent = -1, header = 0;
                byte[] buffer = new byte[8192];
                try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(part)) {
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (closed || Thread.currentThread().isInterrupted()) throw new IOException("Download cancelled");
                        copied += count;
                        if (copied > UpdatePolicy.MAX_APK_BYTES) throw new IOException("Update package too large");
                        for (int i = 0; i < count && header < 2; i++) {
                            byte expected = header == 0 ? (byte)'P' : (byte)'K';
                            if (buffer[i] != expected) throw new IOException("Not an APK");
                            header++;
                        }
                        output.write(buffer, 0, count);
                        long now = System.currentTimeMillis();
                        if (declared > 0) {
                            int percent = (int)Math.min(100, copied * 100 / declared);
                            if (percent != lastPercent && (now - lastPost >= 120 || percent == 100)) {
                                lastPercent = percent; lastPost = now;
                                int shown = percent;
                                deliver(token, () -> {
                                    if (state != STATE_DOWNLOADING) return;
                                    status.setText(getString(R.string.update_downloading, tag, shown));
                                    progress.setProgress(shown);
                                });
                            }
                        } else if (now - lastPost >= 250) {
                            lastPost = now;
                            deliver(token, () -> {
                                if (state != STATE_DOWNLOADING) return;
                                status.setText(getString(R.string.update_downloading_unknown, tag));
                            });
                        }
                    }
                    if (header < 2) throw new IOException("Not an APK");
                }
                if (closed || Thread.currentThread().isInterrupted()) throw new IOException("Download cancelled");
                synchronized (DOWNLOAD_LOCK) {
                    if (closed || Thread.currentThread().isInterrupted()) throw new IOException("Download cancelled");
                    deleteQuietly(target);
                    if (!part.renameTo(target)) throw new IOException("Could not store update package");
                }
                deliver(token, () -> verifyDownload(token, target, tag));
            } catch (Exception error) {
                deleteQuietly(part);
                if (!closed) {
                    Log.w(TAG, "download failed: " + error.getClass().getSimpleName());
                    deliver(token, () -> fail(getString(R.string.update_download_failed), true));
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private void verifyDownload(int token, File file, String tag) {
        if (closed || token != generation) return;
        try {
            PackageManager manager = getPackageManager();
            PackageInfo archive = manager.getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_SIGNATURES);
            if (archive == null || !getPackageName().equals(archive.packageName)) {
                throw new VerificationException(R.string.update_invalid_package);
            }
            if (archive.versionName == null || archive.versionCode <= installedCode
                || !UpdatePolicy.isNewerArchive(archive.versionName, installedVersion)) {
                throw new VerificationException(R.string.update_not_newer);
            }
            if (!archive.versionName.equals(tag.substring(1))) {
                throw new VerificationException(R.string.update_tag_mismatch);
            }
            if (!signaturesMatch(installedSignatures, archive.signatures)) {
                throw new VerificationException(R.string.update_signature_mismatch);
            }
            state = STATE_READY;
            render();
            launchInstaller();
        } catch (VerificationException error) {
            deleteQuietly(file);
            fail(getString(error.message), false);
        } catch (Exception error) {
            Log.w(TAG, "verify failed: " + error.getClass().getSimpleName());
            deleteQuietly(file);
            fail(getString(R.string.update_invalid_package), false);
        }
    }

    private static final class VerificationException extends Exception {
        final int message;
        VerificationException(int message) { this.message = message; }
    }

    private static boolean signaturesMatch(Signature[] installed, Signature[] candidate) {
        if (installed == null || candidate == null || installed.length == 0
            || installed.length != candidate.length) return false;
        for (Signature check : candidate) {
            boolean found = false;
            byte[] raw = check.toByteArray();
            for (Signature known : installed) {
                if (MessageDigest.isEqual(raw, known.toByteArray())) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private void launchInstaller() {
        File file = UpdateFileProvider.file(this);
        if (!file.isFile()) { fail(getString(R.string.update_download_failed), true); return; }
        Uri uri = UpdateFileProvider.uri(this);
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, "application/vnd.android.package-archive");
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(view);
            return;
        } catch (Exception first) {
            Log.w(TAG, "Installer view unavailable: " + first.getClass().getSimpleName());
        }
        Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE, uri);
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, getPackageName());
        try {
            startActivity(install);
        } catch (Exception second) {
            Log.w(TAG, "Installer activity unavailable: " + second.getClass().getSimpleName());
            detail.setText(R.string.update_install_unavailable);
            Toast.makeText(this, getString(R.string.update_install_unavailable), Toast.LENGTH_LONG).show();
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Override protected void onDestroy() {
        closed = true;
        generation++;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }
}
