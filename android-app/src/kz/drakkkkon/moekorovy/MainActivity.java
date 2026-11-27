package kz.drakkkkon.moekorovy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Игра лежит внутри приложения (assets/www) и открывается по адресу своего сайта: поэтому работает без
 * интернета, а общий аккаунт ведёт себя так же, как в браузере.
 */
public class MainActivity extends Activity {
    private static final String HOST = "drakkkkon.github.io";
    private static final String PATH = "/Moe_korovy/";
    private static final String HOME = "https://" + HOST + PATH + "index.html";
    private static final int ASK = 1, PICK = 2, SAVE = 3;
    private WebView web;
    private ValueCallback<Uri[]> picker;
    private byte[] saving;
    private Updater.Release waiting;
    private AlertDialog offer;
    private long lastCheck;
    private int offered;
    private boolean busy;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        FrameLayout root = new FrameLayout(this);
        root.addView(web);
        // не залезаем под строку состояния, кнопки навигации и клавиатуру
        root.setOnApplyWindowInsetsListener((View v, WindowInsets in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "MKApp");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return local(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri url = request.getUrl();
                if (ours(url)) return false;
                String scheme = url.getScheme();
                if ("https".equals(scheme) || "http".equals(scheme) || "mailto".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (ActivityNotFoundException e) {
                        say("Нечем открыть ссылку");
                    }
                }
                return true;
            }
        });
        // загрузка сохранения из файла
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = callback;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK);
                } catch (ActivityNotFoundException e) {
                    picker = null;
                    return false;
                }
                return true;
            }
        });

        Notify.channels(this);
        Notify.scheduleUpdateCheck(this);
        askNotifications();
        web.loadUrl(HOME);
    }

    private static boolean ours(Uri url) {
        return "https".equals(url.getScheme()) && HOST.equals(url.getHost())
                && url.getPath() != null && url.getPath().startsWith(PATH);
    }

    /** Файлы игры отдаём из приложения; всё остальное (аккаунт, облако) идёт в сеть как обычно. */
    private WebResourceResponse local(Uri url) {
        if (!ours(url)) return null;
        String name = url.getPath().substring(PATH.length());
        if (name.isEmpty()) name = "index.html";
        if (!name.matches("[A-Za-z0-9_.-]+")) return null;
        try {
            InputStream data = getAssets().open("www/" + name);
            if (name.equals("index.html")) {
                // подключаем доработки для приложения раньше скриптов игры
                data = new SequenceInputStream(new ByteArrayInputStream(
                        "<!DOCTYPE html><script src=\"mk-app.js\"></script>".getBytes(StandardCharsets.UTF_8)), data);
            }
            String type = name.endsWith(".html") ? "text/html" : name.endsWith(".js") ? "text/javascript"
                    : name.endsWith(".wasm") ? "application/wasm" : name.endsWith(".png") ? "image/png"
                    : "application/octet-stream";
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            return new WebResourceResponse(type, name.endsWith(".html") || name.endsWith(".js") ? "utf-8" : null,
                    200, "OK", headers, data);
        } catch (IOException e) {
            return null;
        }
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, ASK);
        }
    }

    private void say(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private class Bridge {
        @JavascriptInterface
        public void menu() {
            runOnUiThread(MainActivity.this::showMenu);
        }

        @JavascriptInterface
        public void save(String name, String base64) {
            runOnUiThread(() -> {
                try {
                    saving = Base64.decode(base64, Base64.DEFAULT);
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_TITLE, name), SAVE);
                } catch (Exception e) {
                    say("Не получилось сохранить файл");
                }
            });
        }
    }

    private void showMenu() {
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        Switch reminders = new Switch(this);
        reminders.setText("Напоминать о ферме (через 3 часа и через сутки)");
        reminders.setChecked(Notify.remindersOn(this));
        reminders.setOnCheckedChangeListener((v, on) -> Notify.setReminders(this, on));
        box.addView(reminders);

        link(box, pad, "Пробное уведомление", () -> {
            if (Notify.allowed(this)) Notify.test(this);
            else say("Уведомления выключены. Откройте «Настройки уведомлений».");
        });
        link(box, pad, "Настройки уведомлений телефона", () -> startActivity(
                new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        link(box, pad, "Проверить обновление", () -> checkUpdate(true));

        new AlertDialog.Builder(this)
                .setTitle("Мое_коровы " + Updater.installedName(this))
                .setView(box)
                .setPositiveButton("Закрыть", null)
                .show();
    }

    private void link(LinearLayout box, int pad, String text, Runnable action) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTextColor(0xFF8AB4F8);
        t.setPadding(0, pad, 0, 0);
        t.setOnClickListener(v -> action.run());
        box.addView(t);
    }

    private void checkUpdate(boolean asked) {
        if (busy) return;
        busy = true;
        lastCheck = System.currentTimeMillis();
        new Thread(() -> {
            Updater.Release found = null;
            boolean failed = false;
            try {
                found = Updater.check(getApplicationContext());
            } catch (Exception e) {
                failed = true;
            }
            final Updater.Release r = found;
            final boolean error = failed;
            runOnUiThread(() -> {
                busy = false;
                if (error) lastCheck = 0;
                if (isFinishing() || isDestroyed()) return;
                if (r != null && (asked || offered != r.code)) offerUpdate(r);
                else if (asked) say(error ? "Не получилось проверить. Нужен интернет." : "Установлена последняя версия.");
            });
        }).start();
    }

    private void offerUpdate(Updater.Release r) {
        if (offer != null && offer.isShowing()) return;
        offered = r.code;
        String size = r.size > 0 ? "\n\nСкачать: " + (r.size / 1_000_000) + " МБ" : "";
        offer = new AlertDialog.Builder(this)
                .setTitle("Доступна версия " + r.version)
                .setMessage(r.notes + size)
                .setPositiveButton("Обновить", (d, w) -> install(r))
                .setNegativeButton("Позже", null)
                .show();
    }

    private void install(Updater.Release r) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            say("Разрешите установку для «Мое_коровы» и вернитесь назад");
            waiting = r;
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                waiting = null;
                say("Откройте настройки телефона и разрешите установку из этого приложения");
            }
            return;
        }
        if (busy) return;
        busy = true;
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        bar.setPadding(pad, pad, pad, 0);
        AlertDialog wait = new AlertDialog.Builder(this)
                .setTitle("Скачиваю версию " + r.version)
                .setView(bar)
                .setCancelable(false)
                .show();
        new Thread(() -> {
            try {
                File file = Updater.download(getApplicationContext(), r, p -> runOnUiThread(() -> bar.setProgress(p)));
                Updater.install(getApplicationContext(), file);
            } catch (Exception e) {
                runOnUiThread(() -> say("Не получилось обновить: проверьте интернет и свободное место."));
            }
            runOnUiThread(() -> {
                busy = false;
                if (!isDestroyed()) wait.dismiss();
            });
        }).start();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == PICK && picker != null) {
            picker.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picker = null;
        } else if (request == SAVE) {
            if (uri != null && saving != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(saving);
                    say("Файл сохранён");
                } catch (Exception e) {
                    say("Не получилось сохранить файл");
                }
            }
            saving = null;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        Notify.cancelReminders(this);
        web.onResume();
        web.evaluateJavascript("window.mkSound&&mkSound(true)", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (waiting != null) {
            // вернулись из настроек, где разрешают установку
            Updater.Release r = waiting;
            waiting = null;
            if (getPackageManager().canRequestPackageInstalls()) install(r);
        } else if (System.currentTimeMillis() - lastCheck > 3 * 3600_000L) {
            checkUpdate(false);
        }
    }

    @Override
    protected void onStop() {
        web.evaluateJavascript("window.mkSound&&mkSound(false)", null);
        Notify.scheduleReminders(this);
        super.onStop();
    }

    @Override
    public void onBackPressed() {
        // не закрываем игру, а сворачиваем: она не загружается заново
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }
}
