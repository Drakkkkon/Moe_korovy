package kz.drakkkkon.moekorovy;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Обновление приложения. Описание новой версии берётся только с нашего сайта, файл — только из нашего
 * репозитория; чужую подпись Android не установит поверх приложения.
 */
final class Updater {
    private static final String INFO = "https://drakkkkon.github.io/maymani/updates/korovy.json";
    private static final String FILES = "https://raw.githubusercontent.com/Drakkkkon/maymani/archives/cows/";

    static final class Release {
        final int code;
        final String version, notes, url, sha256;
        final long size;
        Release(int code, String version, String notes, String url, String sha256, long size) {
            this.code = code;
            this.version = version;
            this.notes = notes;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
        }
    }

    interface Progress {
        void at(int percent);
    }

    @SuppressWarnings("deprecation")
    static int installedCode(Context c) throws Exception {
        return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
    }

    static String installedName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Описание новой версии из облака или null, если стоит свежая. APK не скачивает. Не из главного потока. */
    static Release check(Context c) throws Exception {
        HttpURLConnection h = open(INFO + "?t=" + System.currentTimeMillis());
        JSONObject info;
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > 100_000) throw new Exception("слишком большой файл");
            }
            info = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            h.disconnect();
        }
        int code = info.getInt("versionCode");
        if (code <= installedCode(c)) {
            File[] old = new File(c.getCacheDir(), "update").listFiles();
            if (old != null) for (File f : old) f.delete();
            return null;
        }
        String address = info.getString("url");
        if (!address.startsWith(FILES) || address.contains("..")) throw new Exception("не тот адрес");
        return new Release(code, info.getString("version"), info.optString("notes"), address,
                info.getString("sha256"), info.optLong("size"));
    }

    /** Скачивает APK прямо в файл и сверяет контрольную сумму. Не из главного потока. */
    static synchronized File download(Context c, Release r, Progress progress) throws Exception {
        File dir = new File(c.getCacheDir(), "update");
        File file = new File(dir, r.code + ".apk");
        if (file.exists() && r.sha256.equalsIgnoreCase(sha256(file))) return file;
        dir.mkdirs();
        HttpURLConnection h = open(r.url);
        try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(file)) {
            long total = r.size > 0 ? r.size : h.getContentLength();
            long done = 0;
            int shown = -1;
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                done += n;
                if (done > 200_000_000L) throw new Exception("слишком большой файл");
                int percent = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
                if (percent != shown) progress.at(shown = percent);
            }
        } finally {
            h.disconnect();
        }
        if (!r.sha256.equalsIgnoreCase(sha256(file))) {
            file.delete();
            throw new Exception("файл скачался с ошибкой");
        }
        return file;
    }

    private static HttpURLConnection open(String address) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(address).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setUseCaches(false);
        if (h.getResponseCode() != 200) {
            int status = h.getResponseCode();
            h.disconnect();
            throw new Exception("HTTP " + status);
        }
        return h;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format("%02x", b & 0xff));
        return s.toString();
    }

    /** Передаёт файл установщику Android; тот спросит подтверждение. */
    static void install(Context c, File file) throws Exception {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("app.apk", 0, file.length())) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                session.fsync(out);
            }
            // установщик дописывает в этот вызов результат, поэтому он должен быть изменяемым
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, InstallReceiver.class), flags).getIntentSender());
        } catch (Exception e) {
            installer.abandonSession(id);
            throw e;
        }
    }
}
