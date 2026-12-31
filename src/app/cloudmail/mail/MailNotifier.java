package app.cloudmail.mail;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Background new-mail checker: AlarmManager (inexact, no foreground service)
 * wakes CheckReceiver every N minutes; it polls each saved account's inbox
 * for mail newer than the last seen id and posts a system notification.
 * First check per account only records the baseline, never reports old mail.
 * Failures are silent and retried on the next tick. Secrets are never logged.
 */
public final class MailNotifier {

    static final String PREFS = "accounts";
    static final String KEY_ENABLED = "notify_enabled";
    static final String KEY_PINNED = "notify_pinned";
    static final String KEY_INTERVAL = "notify_interval_min";
    static final String KEY_SOUND = "notify_sound_uri"; // "" default, "silent", or uri
    private static final String ACTION_CHECK = "app.cloudmail.mail.action.CHECK_NEW_MAIL";
    private static final int ALARM_REQUEST = 7101;
    static final int NOTIF_ID_BASE = 7200;

    private MailNotifier() {}

    public static class CheckReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            final PendingResult pending = goAsync();
            final Context app = context.getApplicationContext();
            new Thread(() -> {
                try { checkNow(app); } catch (Exception ignored) {}
                pending.finish();
            }).start();
        }
    }

    public static class BootReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
                schedule(context.getApplicationContext());
            }
        }
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, true);
    }

    static boolean pinned(Context c) {
        return prefs(c).getBoolean(KEY_PINNED, true);
    }

    static int intervalMin(Context c) {
        int v = prefs(c).getInt(KEY_INTERVAL, 5);
        return (v == 1 || v == 15) ? v : 5;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** (Re)arm or cancel the inexact repeating alarm from current settings. */
    static void schedule(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, CheckReceiver.class).setAction(ACTION_CHECK);
            PendingIntent pi = PendingIntent.getBroadcast(c, ALARM_REQUEST, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
            if (!enabled(c)) return;
            long intervalMs = intervalMin(c) * 60_000L;
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + intervalMs, intervalMs, pi);
        } catch (Exception ignored) {}
    }

    static void checkAsync(Context c) {
        if (!enabled(c)) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try { checkNow(app); } catch (Exception ignored) {}
        }).start();
    }

    /** Forget baselines so the next check re-baselines silently (no old-mail spam). */
    static void resetBaselines(Context c) {
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) {
            if (k.startsWith("notify_baseline_")) e.remove(k);
        }
        e.apply();
    }

    static void cancelAll(Context c) {
        try {
            NotificationManager nm =
                    (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancelAll();
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ check

    private static class Acct {
        String email = "", server = "", name = "";
        long accountId = 0;
        int allReceive = 0;
        String encToken = "", encPassword = "";
        String key() {
            return server.toLowerCase(Locale.ROOT) + "|" + email.toLowerCase(Locale.ROOT);
        }
    }

    private static class Resp {
        int code = -1;
        Object data = null;
        boolean ok() { return code == 200; }
    }

    static void checkNow(Context c) {
        if (!enabled(c)) return;
        SharedPreferences sp = prefs(c);
        JSONArray arr;
        try {
            arr = new JSONArray(sp.getString("list", "[]"));
        } catch (Exception e) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Acct a = new Acct();
            a.email = o.optString("email", "");
            a.server = o.optString("server", "");
            a.name = o.optString("name", "");
            a.accountId = o.optLong("accountId", 0);
            a.allReceive = o.optInt("allReceive", 0);
            a.encToken = o.optString("encToken", "");
            a.encPassword = o.optString("encPassword", "");
            if (a.email.isEmpty() || a.server.isEmpty()) continue;
            try {
                checkAccount(c, sp, a);
            } catch (Exception ignored) {
                // Silent: retry next tick.
            }
        }
    }

    private static void checkAccount(Context c, SharedPreferences sp, Acct a) {
        String path = "/api/email/list?accountId=" + a.accountId
                + "&allReceive=" + a.allReceive
                + "&emailId=0&timeSort=0&size=30&type=0";
        String token = decryptSecret(a.encToken);
        Resp r = token.isEmpty() ? null : http(a.server, token, "GET", path, null);
        if (r == null || r.code == 401) {
            token = relogin(c, sp, a);
            if (token.isEmpty()) return;
            r = http(a.server, token, "GET", path, null);
        }
        if (r == null || !r.ok() || !(r.data instanceof JSONObject)) return;
        JSONArray list = ((JSONObject) r.data).optJSONArray("list");
        if (list == null) return;

        String baseKey = "notify_baseline_" + Integer.toHexString(a.key().hashCode());
        long maxId = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject m = list.optJSONObject(i);
            if (m != null) maxId = Math.max(maxId, m.optLong("emailId", 0));
        }
        if (!sp.contains(baseKey)) {
            // First check: baseline only, do not report existing mail.
            sp.edit().putLong(baseKey, maxId).apply();
            return;
        }
        long baseline = sp.getLong(baseKey, 0);
        int newCount = 0;
        JSONObject newest = null;
        long newestId = baseline;
        for (int i = 0; i < list.length(); i++) {
            JSONObject m = list.optJSONObject(i);
            if (m == null) continue;
            long id = m.optLong("emailId", 0);
            if (id > baseline) {
                newCount++;
                if (id > newestId) { newestId = id; newest = m; }
            }
        }
        if (maxId > baseline) sp.edit().putLong(baseKey, maxId).apply();
        if (newCount > 0 && newest != null) {
            notifyNewMail(c, a, newest, newCount);
        }
    }

    /** Re-login with the saved password; persist the fresh token. Returns token or "". */
    private static String relogin(Context c, SharedPreferences sp, Acct a) {
        String pw = decryptSecret(a.encPassword);
        if (pw.isEmpty()) return "";
        try {
            JSONObject body = new JSONObject();
            body.put("email", a.email);
            body.put("password", pw);
            body.put("token", "");
            Resp r = http(a.server, null, "POST", "/api/login", body);
            if (!r.ok() || !(r.data instanceof JSONObject)) return "";
            String token = ((JSONObject) r.data).optString("token", "");
            if (token.isEmpty()) return "";
            String enc = encryptSecret(token);
            if (!enc.isEmpty()) {
                a.encToken = enc;
                persistToken(sp, a);
            }
            return token;
        } catch (Exception e) {
            return "";
        }
    }

    private static void persistToken(SharedPreferences sp, Acct a) {
        try {
            JSONArray arr = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String k = o.optString("server", "").toLowerCase(Locale.ROOT)
                        + "|" + o.optString("email", "").toLowerCase(Locale.ROOT);
                if (k.equals(a.key())) {
                    o.put("encToken", a.encToken);
                    sp.edit().putString("list", arr.toString()).apply();
                    return;
                }
            }
        } catch (Exception ignored) {}
    }

    private static void notifyNewMail(Context c, Acct a, JSONObject mail, int count) {
        try {
            NotificationManager nm =
                    (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            boolean pin = pinned(c);
            String soundPref = prefs(c).getString(KEY_SOUND, "");
            Uri sound = null;
            if ("silent".equals(soundPref)) {
                sound = null;
            } else if (soundPref == null || soundPref.isEmpty()) {
                sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            } else {
                sound = Uri.parse(soundPref);
            }
            String channelId = "new_mail_" + (pin ? "high" : "normal") + "_"
                    + Integer.toHexString((soundPref == null ? "" : soundPref).hashCode());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(channelId, "新邮件通知",
                        pin ? NotificationManager.IMPORTANCE_HIGH
                                : NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("收到新邮件时提醒");
                if (sound != null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build();
                    ch.setSound(sound, attrs);
                } else {
                    ch.setSound(null, null);
                }
                ch.enableVibration(pin);
                nm.createNotificationChannel(ch);
            }

            String sender = mail.optString("name", "");
            if (sender.isEmpty()) sender = mail.optString("sendEmail", "");
            String subject = mail.optString("subject", "");
            if (subject.isEmpty()) subject = "（无主题）";
            String title = a.email + " 有新邮件" + (count > 1 ? "（" + count + " 封）" : "");
            String text = (sender.isEmpty() ? "" : sender + "：") + subject;

            int notifId = NOTIF_ID_BASE + (Math.abs(a.key().hashCode()) % 500);
            Intent open = new Intent(c, MainActivity.class);
            open.putExtra("account_key", a.key());
            open.putExtra("notif_id", notifId);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, notifId, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(c, channelId)
                    : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setPriority(pin ? Notification.PRIORITY_HIGH : Notification.PRIORITY_DEFAULT)
                    .setOngoing(pin)
                    .setAutoCancel(!pin)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true);
            if (sound != null) b.setSound(sound);
            if (pin) b.setDefaults(Notification.DEFAULT_VIBRATE);
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ http + crypto

    private static Resp http(String server, String token, String method,
                             String path, JSONObject body) {
        Resp r = new Resp();
        HttpURLConnection conn = null;
        try {
            if (server == null || server.isEmpty() || path == null || !path.startsWith("/")) {
                r.code = 500;
                return r;
            }
            String base = server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
            conn = (HttpURLConnection) new URL(base + path).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json");
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", token);
            }
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.close();
            }
            int status = conn.getResponseCode();
            InputStream in = status >= 200 && status < 400
                    ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(in);
            if (text.trim().isEmpty()) {
                r.code = status;
                return r;
            }
            JSONObject json = new JSONObject(text);
            r.code = json.optInt("code", status);
            if (json.has("data") && !json.isNull("data")) r.data = json.get("data");
            return r;
        } catch (Exception e) {
            r.code = -1;
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static SecretKey keystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("dyj_mail_key")) {
            return (SecretKey) ks.getKey("dyj_mail_key", null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder("dyj_mail_key",
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    private static String encryptSecret(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keystoreKey());
            byte[] iv = cipher.getIV();
            byte[] out = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return "enc:" + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private static String decryptSecret(String stored) {
        if (stored == null || !stored.startsWith("enc:")) return "";
        try {
            String[] parts = stored.split(":", 3);
            byte[] iv = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] data = Base64.decode(parts[2], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
