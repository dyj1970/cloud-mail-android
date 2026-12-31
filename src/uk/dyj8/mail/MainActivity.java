package uk.dyj8.mail;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Cloud Mail 邮箱: a generic multi-account Android client for people who
 * self-host Cloud Mail (multi-user domain mailbox). Each saved account has
 * its own server address; nothing is prefilled. Talks to the Cloud Mail
 * JSON API under /api with the Authorization token from POST /api/login.
 * Updates are checked against GitHub Releases of dyj1970/cloud-mail-android.
 */
public class MainActivity extends Activity {

    // Only used to migrate accounts saved by v1.0/v1.1 (which had no server field).
    private static final String LEGACY_SERVER = "https://mail.dyj8.uk";
    private String cachedVersionName = null;

    /** Real version from the installed package; never hard-code it. */
    private String appVersionName() {
        if (cachedVersionName == null) {
            try {
                PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
                cachedVersionName = info.versionName == null ? "" : info.versionName;
            } catch (Exception e) {
                cachedVersionName = "";
            }
        }
        return cachedVersionName;
    }
    private static final String UPDATE_API =
            "https://api.github.com/repos/dyj1970/cloud-mail-android/releases/latest";
    private static final String RELEASES_URL =
            "https://github.com/dyj1970/cloud-mail-android/releases";
    private static final String PREFS = "accounts";
    private static final int PAGE_SIZE = 30;
    private static final int FOLDER_INBOX = 0;
    private static final int FOLDER_SENT = 1;
    private static final int FOLDER_TRASH = 2;
    private static final int FOLDER_DRAFT = 3;
    private static final int FOLDER_STAR = 4;
    private static final int FOLDER_CUSTOM = 5;

    private int C_PRIMARY = Color.parseColor("#1565C0");
    private int C_PRIMARY_DARK = Color.parseColor("#0D47A1");
    private int C_BG = Color.WHITE;
    private int C_LIGHT = Color.parseColor("#EEF3F8");
    private int C_UNREAD_BG = Color.parseColor("#E3F0FF");
    private int C_TEXT = Color.parseColor("#111111");
    private int C_SECONDARY = Color.parseColor("#555555");
    private final int C_DANGER = Color.parseColor("#C62828");
    private int C_BORDER = Color.parseColor("#C9D4E0");
    private int C_EDIT_BG = Color.WHITE;
    private int C_SELECT_BG = Color.parseColor("#FFF3CD");
    private int C_BAR_BG = Color.parseColor("#FFF8E1");

    private boolean darkTheme = false;
    private boolean englishUi = false;

    /** Recompute palette from the saved theme. Called before building a screen. */
    private void applyTheme() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        darkTheme = sp.getBoolean("ui_dark", false);
        englishUi = sp.getBoolean("ui_english", false);
        if (darkTheme) {
            C_PRIMARY = Color.parseColor("#1976D2");
            C_PRIMARY_DARK = Color.parseColor("#90CAF9");
            C_BG = Color.parseColor("#121218");
            C_LIGHT = Color.parseColor("#23232E");
            C_UNREAD_BG = Color.parseColor("#1B2A3D");
            C_TEXT = Color.parseColor("#F0F0F0");
            C_SECONDARY = Color.parseColor("#AAAAAA");
            C_BORDER = Color.parseColor("#3A3A46");
            C_EDIT_BG = Color.parseColor("#1E1E28");
            C_SELECT_BG = Color.parseColor("#274B73");
            C_BAR_BG = Color.parseColor("#3A2E1A");
        } else {
            C_PRIMARY = Color.parseColor("#1565C0");
            C_PRIMARY_DARK = Color.parseColor("#0D47A1");
            C_BG = Color.WHITE;
            C_LIGHT = Color.parseColor("#EEF3F8");
            C_UNREAD_BG = Color.parseColor("#E3F0FF");
            C_TEXT = Color.parseColor("#111111");
            C_SECONDARY = Color.parseColor("#555555");
            C_BORDER = Color.parseColor("#C9D4E0");
            C_EDIT_BG = Color.WHITE;
            C_SELECT_BG = C_SELECT_BG;
            C_BAR_BG = C_BAR_BG;
        }
        try {
            setTheme(darkTheme
                    ? android.R.style.Theme_Material_NoActionBar
                    : android.R.style.Theme_Material_Light_NoActionBar);
        } catch (Exception ignored) {}
    }

    /** UI language helper: Chinese by default, English when switched in settings. */
    private String L(String zh, String en) {
        return englishUi ? en : zh;
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService listExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final List<Account> accounts = new ArrayList<>();
    private int currentIndex = -1;
    private int folder = FOLDER_INBOX;
    private String searchText = "";
    private boolean searchBarVisible = false;
    private final List<JSONObject> mailItems = new ArrayList<>();
    private int mailTotal = -1;
    private boolean hasMore = false;
    private boolean loading = false;
    private int loadSeq = 0;
    private String screen = "list"; // list | detail | compose | add
    private JSONObject detailMail = null;
    private boolean composeReturnToDetail = false;
    private final Set<Long> selectedIds = new HashSet<>();
    private boolean batchBusy = false;
    // Translation cache for the mail currently open (this app run only).
    private long translatedForEmailId = -1;
    private String translatedSubject = "";
    private String translatedBody = "";
    private boolean updatePromptShown = false;
    private long customFolderId = 0;
    private String customFolderName = "";
    private final List<JSONObject> folderCache = new ArrayList<>();
    private boolean drawerFoldersExpanded = false;
    private boolean drawerMoreExpanded = true;
    private String composePrefillTo = null;
    private String composePrefillSubject = null;
    private String composePrefillContent = null;
    private String composeTitleOverride = null;
    private long composeDraftId = 0;
    private boolean composeIsForward = false;

    private boolean updateChecking = false;
    private File pendingInstallFile = null;

    // List screen views kept for updates.
    private TextView statusView;
    private TextView accountButtonView;
    private TextView folderTitleView;
    private Button loadMoreButton;
    private BaseAdapter listAdapter;
    private LinearLayout selectionBar;
    private TextView selectionCountView;
    private Button selectAllButton;
    private Button selectionRestoreButton;
    private Button selectionDeleteButton;
    private Button selectionCancelButton;
    private Button selectionMoveButton;

    static class Account {
        String email = "";
        String server = "";
        String name = "";
        long accountId = 0;
        int allReceive = 0;
        String encToken = "";
        String encPassword = "";
    }

    static class Resp {
        int code = -1;
        Object data = null;
        String message = "";
        boolean networkError = false;
        boolean ok() { return code == 200; }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyTheme();
        loadAccounts();
        MailNotifier.schedule(this);
        if (!openAccountFromIntent(getIntent())) {
            showAccountChooser();
        }
        MailNotifier.checkAsync(this);
        maybeRequestNotificationPermission();
        checkForUpdate(false);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        listExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openAccountFromIntent(intent);
    }

    /** Notification tap: switch to that account's inbox. Returns true if handled. */
    private boolean openAccountFromIntent(Intent intent) {
        if (intent == null) return false;
        String key = intent.getStringExtra("account_key");
        if (key == null || key.isEmpty()) return false;
        for (int i = 0; i < accounts.size(); i++) {
            if (accountKey(accounts.get(i)).equalsIgnoreCase(key)) {
                currentIndex = i;
                folder = FOLDER_INBOX;
                searchText = "";
                selectedIds.clear();
                saveAccounts();
                showList(true);
                return true;
            }
        }
        return false;
    }

    private void maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33 || !MailNotifier.enabled(this)) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (sp.getBoolean("notify_perm_asked", false)) return;
        sp.edit().putBoolean("notify_perm_asked", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7002);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 7001 && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(MailNotifier.KEY_SOUND, uri == null ? "silent" : uri.toString())
                    .apply();
            toast(L("提示音已保存", "Notification sound saved"));
            if ("settings".equals(screen)) showSettings();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Opening the app clears pinned new-mail notifications.
        MailNotifier.cancelAll(this);
        if (pendingInstallFile != null && pendingInstallFile.exists()
                && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstallFile;
            pendingInstallFile = null;
            launchInstaller(f);
        }
    }

    @Override
    public void onBackPressed() {
        if (drawerPanel != null && drawerPanel.getVisibility() == View.VISIBLE) {
            setDrawerOpen(false);
        } else if ("detail".equals(screen) || "compose".equals(screen)) {
            if ("compose".equals(screen) && composeReturnToDetail && detailMail != null) {
                showDetail(detailMail, false);
            } else {
                showList(false);
            }
        } else if ("adminMailDetail".equals(screen)) {
            showAdminAllMail(false);
        } else if (screen != null && screen.startsWith("admin")) {
            showList(false);
        } else if ("settings".equals(screen)) {
            showList(false);
        } else if ("add".equals(screen) || "list".equals(screen)) {
            showAccountChooser();
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ storage

    private void loadAccounts() {
        accounts.clear();
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String raw = sp.getString("list", "[]");
        String currentKey = sp.getString("current", "");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Account a = new Account();
                a.email = o.optString("email", "");
                a.server = o.optString("server", "");
                if (a.server.isEmpty()) a.server = LEGACY_SERVER; // v1.0/v1.1 migration
                a.name = o.optString("name", "");
                a.accountId = o.optLong("accountId", 0);
                a.allReceive = o.optInt("allReceive", 0);
                a.encToken = o.optString("encToken", "");
                a.encPassword = o.optString("encPassword", "");
                if (!a.email.isEmpty()) accounts.add(a);
            }
        } catch (Exception ignored) {
        }
        currentIndex = accounts.isEmpty() ? -1 : 0;
        for (int i = 0; i < accounts.size(); i++) {
            // New format: server|email. Old format was just the email.
            if (accountKey(accounts.get(i)).equalsIgnoreCase(currentKey)
                    || accounts.get(i).email.equalsIgnoreCase(currentKey)) {
                currentIndex = i;
                break;
            }
        }
    }

    private void saveAccounts() {
        try {
            JSONArray arr = new JSONArray();
            for (Account a : accounts) {
                JSONObject o = new JSONObject();
                o.put("email", a.email);
                o.put("server", a.server);
                o.put("name", a.name);
                o.put("accountId", a.accountId);
                o.put("allReceive", a.allReceive);
                o.put("encToken", a.encToken);
                o.put("encPassword", a.encPassword);
                arr.put(o);
            }
            SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            e.putString("list", arr.toString());
            e.putString("current", currentAccount() == null ? "" : accountKey(currentAccount()));
            e.apply();
        } catch (Exception ignored) {
        }
    }

    static String accountKey(Account a) {
        return (a.server == null ? "" : a.server.toLowerCase(Locale.ROOT))
                + "|" + (a.email == null ? "" : a.email.toLowerCase(Locale.ROOT));
    }

    static String serverHost(String server) {
        if (server == null) return "";
        String h = server.replaceFirst("^https?://", "");
        int slash = h.indexOf('/');
        if (slash >= 0) h = h.substring(0, slash);
        return h;
    }

    private Account currentAccount() {
        if (currentIndex < 0 || currentIndex >= accounts.size()) return null;
        return accounts.get(currentIndex);
    }

    /** True only when another saved account has the same email on a different server. */
    private boolean hasDuplicateEmail(Account a) {
        if (a == null) return false;
        for (Account other : accounts) {
            if (other != a && a.email.equalsIgnoreCase(other.email)
                    && !a.server.equalsIgnoreCase(other.server)) {
                return true;
            }
        }
        return false;
    }

    /** Account label: email only; server shown small only to tell duplicates apart. */
    private String accountLabel(Account a) {
        if (a == null) return "";
        return hasDuplicateEmail(a) ? a.email + "\n" + serverHost(a.server) : a.email;
    }

    private String accountLabelInline(Account a) {
        if (a == null) return "";
        return hasDuplicateEmail(a)
                ? a.email + "（" + serverHost(a.server) + "）" : a.email;
    }

    // ------------------------------------------------------------- admin status

    private final java.util.Map<String, Boolean> adminCache = new java.util.HashMap<>();
    private final Set<String> adminFetched = new HashSet<>();
    private boolean adminFetching = false;

    private boolean isAdminCached(Account acc) {
        if (acc == null) return false;
        Boolean b = adminCache.get(accountKey(acc));
        if (b != null) return b;
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean("admin_" + accountKey(acc), false);
    }

    private void setAdminCache(Account acc, boolean admin) {
        if (acc == null) return;
        adminCache.put(accountKey(acc), admin);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("admin_" + accountKey(acc), admin).apply();
    }

    /** Admin = loginUserInfo type 0 (server sets it for env.admin) or permKeys has *. */
    private boolean parseAdmin(JSONObject info) {
        if (info == null) return false;
        if (info.optInt("type", -1) == 0) return true;
        JSONArray perms = info.optJSONArray("permKeys");
        if (perms != null) {
            for (int i = 0; i < perms.length(); i++) {
                if ("*".equals(perms.optString(i))) return true;
            }
        }
        JSONObject role = info.optJSONObject("role");
        return role != null && "admin".equalsIgnoreCase(optStr(role, "name"));
    }

    private void refreshAdminStatus() {
        Account acc = currentAccount();
        if (acc == null || adminFetching) return;
        if (adminFetched.contains(accountKey(acc))) return;
        adminFetching = true;
        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/my/loginUserInfo", null);
            mainHandler.post(() -> {
                adminFetching = false;
                if (!r.ok() || !(r.data instanceof JSONObject)) return;
                adminFetched.add(accountKey(acc));
                boolean admin = parseAdmin((JSONObject) r.data);
                boolean changed = admin != isAdminCached(acc);
                setAdminCache(acc, admin);
                if (changed && drawerPanel != null
                        && drawerPanel.getVisibility() == View.VISIBLE) {
                    rebuildDrawer();
                }
            });
        });
    }

    // ------------------------------------------------------------- crypto (Keystore)

    private SecretKey keystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("dyj_mail_key")) {
            return (SecretKey) ks.getKey("dyj_mail_key", null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder("dyj_mail_key",
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    /** Returns "enc:iv:cipher" or "" on failure. Never returns plaintext. */
    private String encryptSecret(String plain) {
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

    private String decryptSecret(String stored) {
        if (stored == null || stored.isEmpty()) return "";
        if (!stored.startsWith("enc:")) return "";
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

    // ------------------------------------------------------------------ API

    private Resp http(String server, String token, String method, String path, JSONObject body) {
        Resp r = new Resp();
        HttpURLConnection conn = null;
        try {
            if (server == null || server.isEmpty() || path == null || !path.startsWith("/")) {
                r.code = 500;
                r.message = "请求地址写错了：" + path;
                return r;
            }
            String base = server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
            URL url = new URL(base + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("accept-language", "zh-CN");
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
            InputStream in = status >= 200 && status < 400 ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(in);
            if (text == null || text.trim().isEmpty()) {
                r.code = status;
                r.message = "";
                return r;
            }
            JSONObject json = new JSONObject(text);
            r.code = json.optInt("code", status);
            r.message = json.optString("message", "");
            if (json.has("data") && !json.isNull("data")) {
                r.data = json.get("data");
            }
            return r;
        } catch (Exception e) {
            r.code = -1;
            r.networkError = true;
            r.message = e.getClass().getSimpleName();
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String readAll(InputStream in) {
        if (in == null) return "";
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Login and resolve the accountId for this login email. Runs on bg thread. */
    private Resp loginAndResolve(Account a, String password) {
        try {
            JSONObject body = new JSONObject();
            body.put("email", a.email);
            body.put("password", password);
            body.put("token", "");
            Resp r = http(a.server, null, "POST", "/api/login", body);
            if (!r.ok()) return r;
            String token = "";
            if (r.data instanceof JSONObject) {
                token = ((JSONObject) r.data).optString("token", "");
            }
            if (token.isEmpty()) {
                Resp bad = new Resp();
                bad.code = 500;
                bad.message = "no token";
                return bad;
            }
            a.encToken = encryptSecret(token);
            if (a.encToken.isEmpty()) {
                // Keystore unavailable: keep token only in memory for this run.
                a.encToken = "";
                sessionTokens.put(accountKey(a), token);
            } else {
                sessionTokens.put(accountKey(a), token);
            }
            // Resolve accountId / allReceive / name from /api/account/list.
            Resp list = http(a.server, token, "GET", "/api/account/list?accountId=0&size=30", null);
            boolean found = false;
            if (list.ok() && list.data instanceof JSONArray) {
                JSONArray arr = (JSONArray) list.data;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    if (a.email.equalsIgnoreCase(o.optString("email", ""))) {
                        a.accountId = o.optLong("accountId", 0);
                        a.allReceive = o.optInt("allReceive", 0);
                        a.name = o.optString("name", "");
                        found = true;
                        break;
                    }
                }
                if (!found && arr.length() > 0) {
                    JSONObject o = arr.optJSONObject(0);
                    if (o != null) {
                        a.accountId = o.optLong("accountId", 0);
                        a.allReceive = o.optInt("allReceive", 0);
                        if (a.name.isEmpty()) a.name = o.optString("name", "");
                        found = a.accountId > 0;
                    }
                }
            }
            if (!found) {
                // Fallback: /api/my/loginUserInfo -> data.account.{accountId,allReceive,name}
                Resp info = http(a.server, token, "GET", "/api/my/loginUserInfo", null);
                if (info.ok() && info.data instanceof JSONObject) {
                    JSONObject acc = ((JSONObject) info.data).optJSONObject("account");
                    if (acc != null) {
                        a.accountId = acc.optLong("accountId", 0);
                        a.allReceive = acc.optInt("allReceive", 0);
                        a.name = acc.optString("name", a.name);
                    }
                }
            }
            Resp ok = new Resp();
            ok.code = 200;
            ok.data = token;
            return ok;
        } catch (Exception e) {
            Resp bad = new Resp();
            bad.code = -1;
            bad.networkError = true;
            bad.message = e.getClass().getSimpleName();
            return bad;
        }
    }

    private final java.util.Map<String, String> sessionTokens = new java.util.HashMap<>();

    private String tokenFor(Account a) {
        String t = decryptSecret(a.encToken);
        if (!t.isEmpty()) return t;
        String s = sessionTokens.get(accountKey(a));
        return s == null ? "" : s;
    }

    /** API call with one automatic re-login on 401 using the stored password. Bg thread only. */
    private Resp api(Account a, String method, String path, JSONObject body) {
        Resp r = http(a.server, tokenFor(a), method, path, body);
        if (r.code == 401) {
            String pw = decryptSecret(a.encPassword);
            if (!pw.isEmpty()) {
                Resp login = loginAndResolve(a, pw);
                if (login.ok()) {
                    saveAccounts();
                    r = http(a.server, tokenFor(a), method, path, body);
                }
            }
        }
        return r;
    }

    private String plainError(Resp r, String fallback) {
        if (r == null) return fallback;
        if (r.networkError) {
            String why = r.message == null ? "" : r.message;
            return "没网，或者连不上邮箱服务器。请检查网络后再试。"
                    + (why.isEmpty() ? "" : "（原因：" + why + "）");
        }
        String m = r.message == null ? "" : r.message;
        String low = m.toLowerCase(Locale.ROOT);
        if (r.code == 401) return "登录过期了。请重新输入密码。";
        if (low.contains("turnstile") || low.contains("captcha") || low.contains("verify")) {
            return "服务器要求验证码，这个 App 暂时登录不了。请先用网页版，并告诉 Muse。";
        }
        if (low.contains("regdisabled") || m.contains("注册已关闭") || m.contains("关闭注册")
                || low.contains("registration is closed") || low.contains("registration disabled")) {
            return "这个服务器关闭了注册，不能自己注册新账号。请联系服务器管理员给你开账号，或用已有账号登录。";
        }
        if (low.contains("isregaccount") || m.contains("已注册") || low.contains("already registered")) {
            return "这个邮箱已经注册过了，请直接登录。";
        }
        if (low.contains("regkey") || m.contains("注册码") || m.contains("邀请码")) {
            return "注册码不对、过期了，或者这个服务器注册需要注册码。请检查后再试。";
        }
        if (low.contains("notemaildomain") || m.contains("域名")) {
            return "这个服务器不允许注册这个域名的邮箱。请检查邮箱域名是不是你服务器的域名。";
        }
        if (low.contains("password") || low.contains("incorrect") || low.contains("not exist")
                || low.contains("notexist") || m.contains("密码") || m.contains("不存在")) {
            return "邮箱或密码不对，请检查后再试。";
        }
        if (!m.isEmpty() && containsChinese(m) && m.length() <= 80) return m;
        if (r.code > 0) {
            return fallback + "（服务器返回 " + r.code
                    + (m.isEmpty() ? "" : "：" + m) + "）";
        }
        return fallback;
    }

    private boolean containsChinese(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ UI helpers

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(C_BG);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private TextView text(String s, int sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private GradientDrawable roundedBg(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private Button bigButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setMinHeight(dp(48));
        b.setPadding(dp(10), dp(7), dp(10), dp(7));
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(roundedBg(C_PRIMARY, 10));
        } else {
            b.setTextColor(C_PRIMARY_DARK);
            GradientDrawable d = roundedBg(C_LIGHT, 10);
            d.setStroke(dp(1), C_BORDER);
            b.setBackground(d);
        }
        return b;
    }

    private EditText bigEdit(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(16);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(Color.parseColor("#888888"));
        e.setInputType(inputType);
        e.setMinHeight(dp(50));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable d = roundedBg(C_EDIT_BG, 10);
        d.setStroke(dp(1), C_BORDER);
        e.setBackground(d);
        return e;
    }

    /**
     * Show/hide a password field. setSingleLine(true) replaces the password
     * transformation with a plain single-line one, so the masking must be
     * (re)applied explicitly after it, otherwise the password stays visible
     * even when "显示密码" is unchecked.
     */
    private void applyPasswordVisibility(EditText e, boolean visible) {
        if (e == null) return;
        int pos = e.getSelectionStart();
        e.setInputType(InputType.TYPE_CLASS_TEXT | (visible
                ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        e.setSingleLine(true);
        e.setTransformationMethod(visible ? null
                : PasswordTransformationMethod.getInstance());
        try { e.setSelection(Math.max(0, Math.min(pos, e.getText().length()))); }
        catch (Exception ignored) {}
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWrapMargin(int topDp) {
        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(topDp);
        return p;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void confirm(String title, String message, String okLabel, Runnable onOk) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(okLabel, (d, w) -> onOk.run())
                .setNegativeButton("取消", null)
                .show();
    }

    // ------------------------------------------------------------------ account chooser / add / register

    private void showAccountChooser() {
        applyTheme();
        screen = "chooser";
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = column();
        root.setPadding(dp(18), dp(18), dp(18), dp(20));
        scroll.addView(root);

        root.addView(text("Cloud Mail 邮箱", 24, true, C_PRIMARY_DARK));
        root.addView(text("给自建 Cloud Mail 多用户邮箱用的客户端。请选择你的账号登录，"
                + "或添加你自己服务器上的账号。", 15, false, C_SECONDARY), matchWrapMargin(6));

        if (accounts.isEmpty()) {
            root.addView(text("还没有保存的账号。", 17, true, C_TEXT), matchWrapMargin(20));
            root.addView(text("你需要先有一个自建的 Cloud Mail 服务器，"
                    + "然后在这里填服务器地址、邮箱账号和密码登录。",
                    15, false, C_SECONDARY), matchWrapMargin(6));
        } else {
            root.addView(text("选择账号", 18, true, C_TEXT), matchWrapMargin(18));
            for (int i = 0; i < accounts.size(); i++) {
                final int idx = i;
                Account a = accounts.get(i);
                Button b = bigButton(accountLabel(a), false);
                b.setSingleLine(false);
                b.setGravity(Gravity.CENTER_VERTICAL);
                b.setMinHeight(dp(60));
                root.addView(b, matchWrapMargin(10));
                b.setOnClickListener(v -> {
                    currentIndex = idx;
                    saveAccounts();
                    folder = FOLDER_INBOX;
                    searchText = "";
                    selectedIds.clear();
                    showList(true);
                });
            }
        }

        Button addBtn = bigButton("＋ 添加新账号", true);
        root.addView(addBtn, matchWrapMargin(20));
        addBtn.setOnClickListener(v -> showAddAccount(null, null, null, false));

        Button regBtn = bigButton("注册新账号", false);
        root.addView(regBtn, matchWrapMargin(10));
        regBtn.setOnClickListener(v -> showAddAccount(null, null, null, true));

        Button updBtn = bigButton("检查更新（当前 v" + appVersionName() + "）", false);
        root.addView(updBtn, matchWrapMargin(10));
        updBtn.setOnClickListener(v -> checkForUpdate(true));

        root.addView(text("密码只加密存在这台手机里。更新时安卓还会让你点一下「安装」确认，"
                + "更新后账号保持登录。", 14, false, C_SECONDARY), matchWrapMargin(16));

        setContentView(scroll);
    }

    /** Returns normalized server URL, or null and sets status text. */
    private String normalizeServer(String raw, TextView status) {
        String server = raw == null ? "" : raw.trim();
        if (server.isEmpty()) {
            status.setText("请先填服务器地址，比如 mail.example.com。");
            return null;
        }
        boolean explicitHttp = server.toLowerCase(Locale.ROOT).startsWith("http://");
        if (!explicitHttp && !server.toLowerCase(Locale.ROOT).startsWith("https://")) {
            server = "https://" + server;
        }
        while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        if (server.toLowerCase(Locale.ROOT).endsWith("/api")) {
            server = server.substring(0, server.length() - 4);
            while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        }
        String host = serverHost(server);
        if (host.isEmpty() || host.contains(" ")
                || (!host.contains(".") && !host.startsWith("localhost"))) {
            status.setText("服务器地址写得不对，请检查，比如 mail.example.com。");
            return null;
        }
        return server;
    }

    private void showAddAccount(String prefillServer, String prefillEmail,
                                String notice, boolean registerMode) {
        applyTheme();
        screen = "add";
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = column();
        root.setPadding(dp(18), dp(18), dp(18), dp(20));
        scroll.addView(root);

        root.addView(text("Cloud Mail 邮箱", 24, true, C_PRIMARY_DARK));
        root.addView(text(registerMode ? "注册新账号" : "添加账号", 18, true, C_TEXT),
                matchWrapMargin(6));
        root.addView(text(registerMode
                ? "在你自己的 Cloud Mail 服务器上注册。能不能注册、要不要注册码，看你服务器的设置。"
                : "填你自己 Cloud Mail 服务器的地址和邮箱账号。密码只加密存在这台手机里。",
                15, false, C_SECONDARY), matchWrapMargin(6));

        if (notice != null && !notice.isEmpty()) {
            root.addView(text(notice, 16, true, C_DANGER), matchWrapMargin(14));
        }

        root.addView(text("服务器地址", 16, true, C_TEXT), matchWrapMargin(16));
        EditText serverEdit = bigEdit("例如 mail.example.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serverEdit.setSingleLine(true);
        if (prefillServer != null && !prefillServer.isEmpty()) {
            serverEdit.setText(serverHost(prefillServer));
        }
        root.addView(serverEdit, matchWrapMargin(6));

        root.addView(text("邮箱账号", 16, true, C_TEXT), matchWrapMargin(12));
        EditText emailEdit = bigEdit("例如 name@example.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailEdit.setSingleLine(true);
        if (prefillEmail != null && !prefillEmail.isEmpty()) {
            emailEdit.setText(prefillEmail);
        }
        root.addView(emailEdit, matchWrapMargin(6));

        root.addView(text("密码", 16, true, C_TEXT), matchWrapMargin(12));
        EditText passEdit = bigEdit(registerMode ? "设置密码（至少 6 位）" : "输入这个邮箱的密码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passEdit.setSingleLine(true);
        applyPasswordVisibility(passEdit, false);
        root.addView(passEdit, matchWrapMargin(6));

        EditText confirmEdit = null;
        EditText codeEdit = null;
        if (registerMode) {
            root.addView(text("再输入一次密码", 16, true, C_TEXT), matchWrapMargin(12));
            confirmEdit = bigEdit("再输入一次密码",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            confirmEdit.setSingleLine(true);
            applyPasswordVisibility(confirmEdit, false);
            root.addView(confirmEdit, matchWrapMargin(6));

            root.addView(text("注册码 / 邀请码（没有就空着）", 16, true, C_TEXT),
                    matchWrapMargin(12));
            codeEdit = bigEdit("服务器要求时才填",
                    InputType.TYPE_CLASS_TEXT);
            codeEdit.setSingleLine(true);
            root.addView(codeEdit, matchWrapMargin(6));
        }
        final EditText fConfirm = confirmEdit;
        final EditText fCode = codeEdit;

        CheckBox showPass = new CheckBox(this);
        showPass.setText("显示密码");
        showPass.setTextSize(16);
        showPass.setMinHeight(dp(46));
        showPass.setOnCheckedChangeListener((v, checked) -> {
            applyPasswordVisibility(passEdit, checked);
            applyPasswordVisibility(fConfirm, checked);
        });
        root.addView(showPass, matchWrapMargin(4));

        TextView status = text("", 16, true, C_DANGER);
        root.addView(status, matchWrapMargin(10));
        TextWatcher clearStatus = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence cs, int a, int b, int c) {
                if (status.getText().length() > 0) status.setText("");
            }
            @Override public void afterTextChanged(Editable ed) {}
        };
        for (EditText e : new EditText[]{serverEdit, emailEdit, passEdit, fConfirm, fCode}) {
            if (e != null) e.addTextChangedListener(clearStatus);
        }

        Button submitBtn = bigButton(registerMode ? "注册并登录" : "登录", true);
        root.addView(submitBtn, matchWrapMargin(8));
        submitBtn.setOnClickListener(v -> {
            status.setText("");
            String email = emailEdit.getText().toString().trim().toLowerCase(Locale.ROOT);
            String password = passEdit.getText().toString();
            String server = normalizeServer(serverEdit.getText().toString(), status);
            if (server == null) return;
            if (!email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
                status.setText("邮箱账号写得不对，请检查。");
                return;
            }
            if (password.isEmpty()) {
                status.setText("请先输入密码。");
                return;
            }
            if (registerMode) {
                if (password.length() < 6) {
                    status.setText("密码至少要 6 位。");
                    return;
                }
                if (fConfirm != null && !password.equals(fConfirm.getText().toString())) {
                    status.setText("两次输入的密码不一样，请检查。");
                    return;
                }
            }
            String code = fCode == null ? "" : fCode.getText().toString().trim();
            Runnable proceed = () -> doLoginOrRegister(server, email, password, code,
                    registerMode, submitBtn, status);
            if (server.startsWith("http://")) {
                confirm("服务器地址不是 https",
                        "你填的是 http:// 地址，密码和邮件在路上没有加密，不安全。"
                                + "只有你自己的服务器确实只能用 http 时才继续。",
                        "继续", proceed);
            } else {
                proceed.run();
            }
        });

        Button switchBtn = bigButton(registerMode ? "已有账号，去登录" : "没有账号，去注册", false);
        root.addView(switchBtn, matchWrapMargin(12));
        switchBtn.setOnClickListener(v -> showAddAccount(
                serverEdit.getText().toString().trim(),
                emailEdit.getText().toString().trim(), null, !registerMode));

        Button backBtn = bigButton("返回选择账号", false);
        root.addView(backBtn, matchWrapMargin(12));
        backBtn.setOnClickListener(v -> showAccountChooser());

        setContentView(scroll);
    }

    private void doLoginOrRegister(String server, String email, String password, String code,
                                   boolean registerMode, Button submitBtn, TextView status) {
        submitBtn.setEnabled(false);
        submitBtn.setText(registerMode ? "正在注册…" : "正在登录…");
        status.setText("");
        executor.execute(() -> {
            Account a = new Account();
            a.email = email;
            a.server = server;
            Resp r;
            if (registerMode) {
                try {
                    JSONObject body = new JSONObject();
                    body.put("email", email);
                    body.put("password", password);
                    body.put("token", "");
                    body.put("code", code);
                    r = http(server, null, "POST", "/api/register", body);
                } catch (Exception e) {
                    r = new Resp();
                    r.networkError = true;
                }
                if (r.ok()) {
                    r = loginAndResolve(a, password);
                }
            } else {
                r = loginAndResolve(a, password);
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                submitBtn.setEnabled(true);
                submitBtn.setText(registerMode ? "注册并登录" : "登录");
                if (!fr.ok()) {
                    status.setText(plainError(fr, registerMode
                            ? "注册失败，请检查服务器地址、邮箱和注册码后再试。"
                            : "登录失败，请检查服务器地址、邮箱和密码后再试。"));
                    return;
                }
                a.encPassword = encryptSecret(password);
                int exist = -1;
                for (int i = 0; i < accounts.size(); i++) {
                    if (accountKey(accounts.get(i)).equals(accountKey(a))) { exist = i; break; }
                }
                if (exist >= 0) {
                    accounts.set(exist, a);
                    currentIndex = exist;
                } else {
                    accounts.add(a);
                    currentIndex = accounts.size() - 1;
                }
                saveAccounts();
                folder = FOLDER_INBOX;
                searchText = "";
                selectedIds.clear();
                toast((registerMode ? "注册成功：" : "登录成功：") + email);
                showList(true);
            });
        });
    }

    // ------------------------------------------------------------------ account switch

    private void showAccountMenu() {
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < accounts.size(); i++) {
            Account a = accounts.get(i);
            labels.add((i == currentIndex ? "● " : "○ ") + accountLabelInline(a));
        }
        labels.add("＋ 添加新账号");
        labels.add("注册新账号");
        labels.add("选择账号…");
        labels.add("检查更新");
        labels.add("移除账号…");
        new AlertDialog.Builder(this)
                .setTitle("切换账号")
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    int n = accounts.size();
                    if (which < n) {
                        if (which != currentIndex) {
                            currentIndex = which;
                            saveAccounts();
                            folder = FOLDER_INBOX;
                            searchText = "";
                            selectedIds.clear();
                            showList(true);
                        }
                    } else if (which == n) {
                        showAddAccount(null, null, null, false);
                    } else if (which == n + 1) {
                        showAddAccount(null, null, null, true);
                    } else if (which == n + 2) {
                        showAccountChooser();
                    } else if (which == n + 3) {
                        checkForUpdate(true);
                    } else {
                        showRemoveMenu();
                    }
                })
                .show();
    }

    private void showRemoveMenu() {
        List<String> labels = new ArrayList<>();
        for (Account a : accounts) labels.add(accountLabelInline(a));
        new AlertDialog.Builder(this)
                .setTitle("移除哪个账号？")
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    Account target = accounts.get(which);
                    confirm("移除账号",
                            "把 " + accountLabelInline(target)
                                    + " 从这台手机上移除？\n邮箱本身不会被删除，以后还能重新添加。",
                            "移除", () -> {
                                boolean wasCurrent = which == currentIndex;
                                accounts.remove(which);
                                selectedIds.clear();
                                sessionTokens.remove(accountKey(target));
                                if (accounts.isEmpty()) {
                                    currentIndex = -1;
                                } else if (currentIndex >= accounts.size()) {
                                    currentIndex = accounts.size() - 1;
                                }
                                saveAccounts();
                                if (accounts.isEmpty() || wasCurrent) {
                                    showAccountChooser();
                                } else {
                                    showList(true);
                                }
                            });
                })
                .show();
    }


    // ------------------------------------------------------------------ avatar card

    /** Right-top avatar dropdown like the web UI, plus account switching/add. */
    private void showAvatarCard() {
        Account acc = currentAccount();
        if (acc == null) { showAccountChooser(); return; }
        ScrollView scroll = new ScrollView(this);
        LinearLayout card = column();
        card.setPadding(dp(20), dp(16), dp(20), dp(16));
        scroll.addView(card);

        TextView av = text(avatarLetter(acc), 26, true, C_TEXT);
        av.setGravity(Gravity.CENTER);
        GradientDrawable avBg = roundedBg(C_BG, 10);
        avBg.setStroke(dp(1), C_BORDER);
        av.setBackground(avBg);
        av.setMinWidth(dp(64));
        av.setMinHeight(dp(64));
        LinearLayout avRow = row();
        avRow.setGravity(Gravity.CENTER);
        avRow.addView(av);
        card.addView(avRow);

        String displayName = !acc.name.isEmpty() ? acc.name
                : acc.email.substring(0, Math.max(0, acc.email.indexOf('@')));
        TextView nameView = text(displayName, 19, true, C_TEXT);
        nameView.setGravity(Gravity.CENTER);
        card.addView(nameView, matchWrapMargin(8));
        TextView emailView = text(acc.email, 16, false, C_SECONDARY);
        emailView.setGravity(Gravity.CENTER);
        emailView.setSingleLine(true);
        emailView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(emailView, matchWrapMargin(2));

        TextView roleView = text(L("正在读取账号信息…", "Loading account info…"),
                15, false, C_PRIMARY_DARK);
        roleView.setGravity(Gravity.CENTER);
        card.addView(roleView, matchWrapMargin(10));
        TextView limitView = text("", 15, false, C_TEXT);
        limitView.setGravity(Gravity.CENTER);
        card.addView(limitView, matchWrapMargin(4));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();

        // Other saved accounts: switch directly from here.
        boolean hasOthers = accounts.size() > 1;
        if (hasOthers) {
            card.addView(text(L("切换账号", "Switch account"), 16, true, C_TEXT),
                    matchWrapMargin(16));
            for (int i = 0; i < accounts.size(); i++) {
                if (i == currentIndex) continue;
                final int idx = i;
                Account other = accounts.get(i);
                Button b = bigButton(accountLabel(other), false);
                b.setSingleLine(false);
                b.setMinHeight(dp(56));
                b.setOnClickListener(v -> {
                    dialog.dismiss();
                    currentIndex = idx;
                    saveAccounts();
                    goFolder(FOLDER_INBOX);
                });
                card.addView(b, matchWrapMargin(8));
            }
        }

        Button addBtn = bigButton("＋ " + L("添加其他账号", "Add another account"), true);
        addBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showAddAccount(null, null, null, false);
        });
        card.addView(addBtn, matchWrapMargin(16));

        Button regBtn = bigButton(L("注册新账号", "Register new account"), false);
        regBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showAddAccount(null, null, null, true);
        });
        card.addView(regBtn, matchWrapMargin(8));

        Button updBtn = bigButton(L("检查更新", "Check for updates")
                + " (v" + appVersionName() + ")", false);
        updBtn.setOnClickListener(v -> {
            dialog.dismiss();
            checkForUpdate(true);
        });
        card.addView(updBtn, matchWrapMargin(8));

        Button removeBtn = bigButton(L("移除账号…", "Remove account…"), false);
        removeBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showRemoveMenu();
        });
        card.addView(removeBtn, matchWrapMargin(8));

        Button exitBtn = bigButton(L("退出", "Log out"), true);
        exitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showAccountChooser();
        });
        card.addView(exitBtn, matchWrapMargin(12));

        dialog.show();

        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/my/loginUserInfo", null);
            mainHandler.post(() -> {
                if (!dialog.isShowing()) return;
                if (!r.ok() || !(r.data instanceof JSONObject)) {
                    roleView.setText(L("账号信息读取失败，不影响收发邮件。",
                            "Could not load account info."));
                    return;
                }
                JSONObject info = (JSONObject) r.data;
                JSONObject role = info.optJSONObject("role");
                String roleName = role == null ? "" : optStr(role, "name");
                boolean admin = parseAdmin(info);
                adminFetched.add(accountKey(acc));
                setAdminCache(acc, admin);
                roleView.setText(admin ? L("管理员", "Admin")
                        : (roleName.isEmpty() ? L("普通用户", "User") : roleName));
                long sendCount = role == null ? 0 : role.optLong("sendCount", 0);
                String sendType = role == null ? "" : optStr(role, "sendType");
                long accountCount = role == null ? 0 : role.optLong("accountCount", 0);
                String sendText = sendCount <= 0
                        ? L("邮件发送：无限制", "Sending: unlimited")
                        : L("邮件发送：最多 " + sendCount
                                + ("day".equals(sendType) ? " 封/天" : " 封"),
                                "Sending: up to " + sendCount
                                + ("day".equals(sendType) ? "/day" : ""));
                String addText = accountCount <= 0
                        ? L("邮箱添加：无限制", "Mailboxes: unlimited")
                        : L("邮箱添加：" + accountCount + " 个",
                                "Mailboxes: " + accountCount);
                limitView.setText(sendText + "\n" + addText);
            });
        });
    }

    // ------------------------------------------------------------------ settings

    private TextView settingsSection(String title) {
        TextView t = text(title, 20, true, C_TEXT);
        t.setPadding(0, dp(18), 0, dp(6));
        return t;
    }

    private LinearLayout settingsRow(String label, View right) {
        LinearLayout r = row();
        r.setPadding(0, dp(6), 0, dp(6));
        TextView l = text(label, 17, true, C_TEXT);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(right);
        return r;
    }

    private void showSettings() {
        applyTheme();
        screen = "settings";
        Account acc = currentAccount();
        if (acc == null) { showAccountChooser(); return; }
        LinearLayout root = column();
        root.addView(topBar(L("个人设置", "Settings"), () -> setDrawerOpen(true), false));
        root.addView(dividerLine());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = column();
        body.setPadding(dp(18), dp(6), dp(18), dp(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(settingsSection(L("账户与密码", "Account & password")));
        TextView emailVal = text(acc.email, 16, false, C_TEXT);
        emailVal.setSingleLine(true);
        emailVal.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(settingsRow(L("邮箱", "Email"), emailVal));
        Button pwdBtn = bigButton(L("修改密码", "Change password"), true);
        pwdBtn.setOnClickListener(v -> showChangePasswordDialog());
        body.addView(settingsRow(L("密码", "Password"), pwdBtn));

        body.addView(settingsSection(L("语言环境", "Language")));
        LinearLayout langRow = row();
        Button zhBtn = bigButton("中文", !englishUi);
        zhBtn.setOnClickListener(v -> setUiLanguage(false));
        langRow.addView(zhBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button enBtn = bigButton("English", englishUi);
        LinearLayout.LayoutParams enP = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        enP.leftMargin = dp(10);
        enBtn.setOnClickListener(v -> setUiLanguage(true));
        langRow.addView(enBtn, enP);
        body.addView(settingsRow(L("首选语言", "Preferred language"), langRow));

        body.addView(settingsSection(L("主题样式", "Theme")));
        LinearLayout themeRow = row();
        themeRow.addView(themeCard(L("浅色", "Light"), false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams darkP = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        darkP.leftMargin = dp(12);
        themeRow.addView(themeCard(L("深色", "Dark"), true), darkP);
        body.addView(themeRow);

        body.addView(settingsSection(L("系统公告", "Announcement")));
        Button noticeBtn = bigButton(L("查看", "View"), false);
        noticeBtn.setOnClickListener(v -> showNoticeDialog());
        body.addView(settingsRow(L("公告信息", "Announcement"), noticeBtn));


        body.addView(settingsSection(L("新邮件通知", "New mail notifications")));
        body.addView(text(L("后台定时检查新邮件，有新邮件弹出通知并响提示音。不是即时推送，最快按下面间隔检查。间隔越短越耗电。",
                "Checks in the background and notifies with sound. Not instant push; shortest interval uses more battery."),
                15, false, C_SECONDARY));
        CheckBox notifyCb = settingsCheck(L("收到新邮件时通知我", "Notify me on new mail"),
                MailNotifier.enabled(this));
        notifyCb.setOnCheckedChangeListener((v, checked) -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(MailNotifier.KEY_ENABLED, checked).apply();
            if (checked) {
                MailNotifier.resetBaselines(this);
                MailNotifier.schedule(this);
                MailNotifier.checkAsync(this);
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{
                            Manifest.permission.POST_NOTIFICATIONS}, 7002);
                }
                toast(L("新邮件通知已打开", "Notifications on"));
            } else {
                MailNotifier.schedule(this);
                MailNotifier.cancelAll(this);
                toast(L("新邮件通知已关闭", "Notifications off"));
            }
            showSettings();
        });
        body.addView(notifyCb, matchWrapMargin(6));

        Button soundBtn = bigButton(notifySoundName(), false);
        soundBtn.setSingleLine(true);
        soundBtn.setEllipsize(TextUtils.TruncateAt.END);
        soundBtn.setOnClickListener(v -> pickNotifySound());
        body.addView(settingsRow(L("提示音", "Sound"), soundBtn));

        CheckBox pinCb = settingsCheck(L("通知置顶（横幅弹出，点开才消失）",
                "Pin notification (banner, stays until opened)"),
                MailNotifier.pinned(this));
        pinCb.setOnCheckedChangeListener((v, checked) -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(MailNotifier.KEY_PINNED, checked).apply();
            toast(checked ? L("通知会置顶显示", "Notifications will stay pinned")
                    : L("通知为普通提醒", "Normal notifications"));
        });
        body.addView(pinCb, matchWrapMargin(4));

        LinearLayout intervalRow = row();
        int curInterval = MailNotifier.intervalMin(this);
        int[] intervals = {1, 5, 15};
        for (int i = 0; i < intervals.length; i++) {
            final int mins = intervals[i];
            Button ib = bigButton(mins + L("分钟", " min"), curInterval == mins);
            ib.setOnClickListener(v -> {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt(MailNotifier.KEY_INTERVAL, mins).apply();
                MailNotifier.schedule(this);
                showSettings();
            });
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) ip.leftMargin = dp(10);
            intervalRow.addView(ib, ip);
        }
        body.addView(settingsRow(L("检查间隔", "Check every"), intervalRow));

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Button permBtn = bigButton(L("允许通知权限", "Allow notifications"), true);
            permBtn.setOnClickListener(v -> requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7002));
            body.addView(settingsRow(L("通知权限还没开", "Permission needed"), permBtn));
        }
        body.addView(text(L("提醒：如果手机把 App 后台杀掉，通知会迟到或不来。请在手机设置里允许这个 App 自启动、后台运行，不要省电限制它。",
                "If the phone kills the app in the background, notifications may be late. Allow autostart / background running and exempt it from battery saver."),
                15, false, C_SECONDARY), matchWrapMargin(8));

        body.addView(settingsSection(L("删除账户", "Delete account")));
        body.addView(text(L("删除后这个邮箱账号就不能再登录了，邮件也找不回来。想清楚再删。",
                "Deleting removes this mailbox account and its mail. Think twice."),
                15, false, C_SECONDARY));
        Button delBtn = bigButton(L("删除这个账户", "Delete this account"), false);
        delBtn.setTextColor(Color.WHITE);
        delBtn.setBackground(roundedBg(C_DANGER, 10));
        delBtn.setOnClickListener(v -> showDeleteAccountDialog());
        body.addView(delBtn, matchWrapMargin(10));

        wrapWithDrawer(root);
        setContentView(drawerRoot);
    }

    private LinearLayout themeCard(String label, boolean dark) {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = roundedBg(C_BG, 12);
        bg.setStroke(dp(darkTheme == dark ? 2 : 1),
                darkTheme == dark ? C_PRIMARY : C_BORDER);
        card.setBackground(bg);
        View preview = new View(this);
        preview.setBackground(roundedBg(
                dark ? Color.parseColor("#23232E") : Color.parseColor("#EEF3F8"), 8));
        card.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        TextView l = text((darkTheme == dark ? "◉ " : "○ ") + label, 17, true, C_TEXT);
        l.setPadding(0, dp(10), 0, 0);
        card.addView(l);
        card.setOnClickListener(v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean("ui_dark", dark).apply();
            showSettings();
        });
        return card;
    }

    private void setUiLanguage(boolean english) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("ui_english", english).apply();
        showSettings();
    }


    private CheckBox settingsCheck(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextSize(17);
        cb.setTypeface(Typeface.DEFAULT_BOLD);
        cb.setTextColor(C_TEXT);
        cb.setMinHeight(dp(50));
        cb.setChecked(checked);
        return cb;
    }

    private String notifySoundName() {
        String pref = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(MailNotifier.KEY_SOUND, "");
        if ("silent".equals(pref)) return L("无声（点这里换）", "Silent (tap to change)");
        Uri uri = (pref == null || pref.isEmpty())
                ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                : Uri.parse(pref);
        try {
            android.media.Ringtone rt = RingtoneManager.getRingtone(this, uri);
            String title = rt == null ? "" : rt.getTitle(this);
            if (title != null && !title.isEmpty()) return title + L("（点这里换）", " (tap)");
        } catch (Exception ignored) {}
        return L("系统默认提示音（点这里换）", "Default sound (tap to change)");
    }

    private void pickNotifySound() {
        String pref = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(MailNotifier.KEY_SOUND, "");
        Intent i = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION);
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE,
                L("选新邮件提示音", "Pick notification sound"));
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
        if ("silent".equals(pref)) {
            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, (Uri) null);
        } else if (pref != null && !pref.isEmpty()) {
            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(pref));
        } else {
            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
        }
        try {
            startActivityForResult(i, 7001);
        } catch (Exception e) {
            toast(L("打不开系统铃声选择，请到手机设置里选提示音。",
                    "Could not open the system sound picker."));
        }
    }

    /** Password field with show-password checkbox, for dialogs. */
    private EditText dialogPasswordField(LinearLayout parent, String hint) {
        EditText e = bigEdit(hint, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setSingleLine(true);
        applyPasswordVisibility(e, false);
        parent.addView(e, matchWrapMargin(8));
        return e;
    }

    private void addShowPasswordCheck(LinearLayout parent, EditText... fields) {
        CheckBox cb = new CheckBox(this);
        cb.setText(L("显示密码", "Show password"));
        cb.setTextSize(16);
        cb.setMinHeight(dp(46));
        cb.setTextColor(C_TEXT);
        cb.setOnCheckedChangeListener((v, checked) -> {
            for (EditText f : fields) applyPasswordVisibility(f, checked);
        });
        parent.addView(cb, matchWrapMargin(2));
    }

    private void showChangePasswordDialog() {
        Account acc = currentAccount();
        if (acc == null) return;
        LinearLayout form = column();
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(text(L("先输入现在的密码，再输入新密码（至少 6 位）。",
                "Enter current password, then a new one (at least 6 characters)."),
                15, false, C_SECONDARY));
        EditText oldEdit = dialogPasswordField(form, L("现在的密码", "Current password"));
        EditText newEdit = dialogPasswordField(form, L("新密码", "New password"));
        EditText confirmEdit = dialogPasswordField(form, L("再输入一次新密码", "Repeat new password"));
        addShowPasswordCheck(form, oldEdit, newEdit, confirmEdit);
        TextView status = text("", 15, true, C_DANGER);
        form.addView(status, matchWrapMargin(6));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(L("修改密码", "Change password"))
                .setView(form)
                .setPositiveButton(L("保存", "Save"), null)
                .setNegativeButton(L("取消", "Cancel"), null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String oldPw = oldEdit.getText().toString();
                    String newPw = newEdit.getText().toString();
                    String saved = decryptSecret(acc.encPassword);
                    if (saved.isEmpty()) {
                        status.setText(L("手机里没有保存现在的密码，请先退出重新登录一次再改。",
                                "Current password is not saved; log in again first."));
                        return;
                    }
                    if (!saved.equals(oldPw)) {
                        status.setText(L("现在的密码不对，请检查。", "Current password is wrong."));
                        return;
                    }
                    if (newPw.length() < 6) {
                        status.setText(L("新密码至少要 6 位。", "New password needs 6+ characters."));
                        return;
                    }
                    if (!newPw.equals(confirmEdit.getText().toString())) {
                        status.setText(L("两次输入的新密码不一样。", "New passwords do not match."));
                        return;
                    }
                    status.setTextColor(C_SECONDARY);
                    status.setText(L("正在修改…", "Changing…"));
                    executor.execute(() -> {
                        Resp r;
                        try {
                            JSONObject body = new JSONObject();
                            body.put("password", newPw);
                            r = api(acc, "PUT", "/api/my/resetPassword", body);
                        } catch (Exception e) {
                            r = new Resp(); r.networkError = true;
                        }
                        final Resp fr = r;
                        mainHandler.post(() -> {
                            if (fr.ok()) {
                                acc.encPassword = encryptSecret(newPw);
                                saveAccounts();
                                dialog.dismiss();
                                toast(L("密码已修改，下次登录用新密码。",
                                        "Password changed."));
                            } else {
                                status.setTextColor(C_DANGER);
                                status.setText(plainError(fr,
                                        L("修改密码失败，请再试。", "Change password failed.")));
                            }
                        });
                    });
                }));
        dialog.show();
    }

    private void showNoticeDialog() {
        Account acc = currentAccount();
        if (acc == null) return;
        toast(L("正在读取公告…", "Loading announcement…"));
        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/setting/websiteConfig", null);
            mainHandler.post(() -> {
                String title = "";
                String content = "";
                if (r.ok() && r.data instanceof JSONObject) {
                    JSONObject o = (JSONObject) r.data;
                    title = optStr(o, "noticeTitle");
                    content = optStr(o, "noticeContent");
                    if (content.isEmpty()) content = optStr(o, "notice");
                }
                if (!r.ok()) {
                    toast(plainError(r, L("公告读取失败，请检查网络后再试。",
                            "Could not load announcement.")));
                    return;
                }
                if (title.isEmpty() && content.trim().isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setTitle(L("系统公告", "Announcement"))
                            .setMessage(L("现在没有公告。", "No announcement right now."))
                            .setPositiveButton(L("知道了", "OK"), null)
                            .show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle(title.isEmpty() ? L("系统公告", "Announcement") : title)
                        .setMessage(stripHtml(content))
                        .setPositiveButton(L("知道了", "OK"), null)
                        .show();
            });
        });
    }

    private void showDeleteAccountDialog() {
        Account acc = currentAccount();
        if (acc == null) return;
        LinearLayout form = column();
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(text(L("删除账户 " + acc.email + " 后就不能再登录了，邮件也找不回来。\n\n"
                        + "确认要删，请输入这个邮箱的密码：",
                        "Deleting " + acc.email + " cannot be undone.\n\nEnter its password to confirm:"),
                16, false, C_TEXT));
        EditText pwEdit = dialogPasswordField(form, L("输入密码确认", "Enter password"));
        addShowPasswordCheck(form, pwEdit);
        TextView status = text("", 15, true, C_DANGER);
        form.addView(status, matchWrapMargin(6));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(L("删除账户", "Delete account"))
                .setView(form)
                .setPositiveButton(L("确认删除", "Delete"), null)
                .setNegativeButton(L("取消", "Cancel"), null)
                .create();
        dialog.setOnShowListener(d -> {
            Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setTextColor(C_DANGER);
            ok.setOnClickListener(v -> {
                String saved = decryptSecret(acc.encPassword);
                if (saved.isEmpty()) {
                    status.setText(L("手机里没有保存密码，请先退出重新登录一次再删。",
                            "Password is not saved; log in again first."));
                    return;
                }
                if (!saved.equals(pwEdit.getText().toString())) {
                    status.setText(L("密码不对，没有删除。", "Wrong password; not deleted."));
                    return;
                }
                confirm(L("最后确认", "Final confirmation"),
                        L("真的删除 " + acc.email + "？删了就找不回来了。",
                                "Really delete " + acc.email + "?"),
                        L("真的删除", "Delete"), () -> {
                            status.setTextColor(C_SECONDARY);
                            status.setText(L("正在删除…", "Deleting…"));
                            executor.execute(() -> {
                                Resp r = api(acc, "DELETE", "/api/my/delete", null);
                                mainHandler.post(() -> {
                                    if (r.ok()) {
                                        dialog.dismiss();
                                        accounts.remove(acc);
                                        sessionTokens.remove(accountKey(acc));
                                        selectedIds.clear();
                                        currentIndex = accounts.isEmpty() ? -1 : 0;
                                        saveAccounts();
                                        toast(L("账户已删除", "Account deleted"));
                                        showAccountChooser();
                                    } else {
                                        status.setTextColor(C_DANGER);
                                        status.setText(plainError(r,
                                                L("删除失败，账户还在，请再试。",
                                                        "Delete failed; account kept.")));
                                    }
                                });
                            });
                        });
            });
        });
        dialog.show();
    }

    // ------------------------------------------------------------------ auto update (GitHub Releases)

    private void checkForUpdate(boolean manual) {
        if (updateChecking) return;
        updateChecking = true;
        if (manual) toast("正在检查更新…");
        executor.execute(() -> {
            UpdateUtil.UpdateInfo info = null;
            boolean failed = false;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(UPDATE_API).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "CloudMailAndroid/" + appVersionName());
                int status = conn.getResponseCode();
                if (status == 200) {
                    info = UpdateUtil.parseRelease(new JSONObject(readAll(conn.getInputStream())));
                    if (info == null) failed = true;
                } else {
                    failed = true;
                }
            } catch (Exception e) {
                failed = true;
            } finally {
                if (conn != null) conn.disconnect();
            }
            final UpdateUtil.UpdateInfo fInfo = info;
            final boolean fFailed = failed;
            mainHandler.post(() -> {
                updateChecking = false;
                if (isFinishing() || isDestroyed()) return;
                if (fFailed || fInfo == null) {
                    if (manual) {
                        new AlertDialog.Builder(this)
                                .setTitle("检查更新失败")
                                .setMessage("连不上 GitHub，可能是网络问题。开代理/VPN 后再试，"
                                        + "也可以打开下载页自己看。")
                                .setPositiveButton("打开下载页", (d, w) -> {
                                    try {
                                        startActivity(new Intent(Intent.ACTION_VIEW,
                                                Uri.parse(RELEASES_URL)));
                                    } catch (Exception ignored) {}
                                })
                                .setNegativeButton("关闭", null)
                                .show();
                    }
                    return;
                }
                if (UpdateUtil.compareVersions(fInfo.tag, appVersionName()) > 0) {
                    if (!manual && updatePromptShown) return;
                    updatePromptShown = true;
                    String notes = fInfo.notes == null ? "" : fInfo.notes.trim();
                    if (notes.length() > 1200) notes = notes.substring(0, 1200) + "…";
                    new AlertDialog.Builder(this)
                            .setTitle("有新版本 " + fInfo.tag)
                            .setMessage((notes.isEmpty() ? "新版本已发布。" : notes)
                                    + "\n\n点「立即更新」下载，下载好后安卓会让你点一下「安装」确认，"
                                    + "账号保持登录。")
                            .setPositiveButton("立即更新", (d, w) -> downloadUpdate(fInfo))
                            .setNegativeButton("以后再说", null)
                            .show();
                } else if (manual) {
                    toast("已经是最新版 v" + appVersionName());
                }
            });
        });
    }

    private void downloadUpdate(UpdateUtil.UpdateInfo info) {
        TextView progress = text("正在下载 " + info.tag + "…", 17, true, C_TEXT);
        progress.setPadding(dp(20), dp(16), dp(20), dp(8));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("下载更新")
                .setView(progress)
                .setCancelable(false)
                .create();
        dialog.show();
        executor.execute(() -> {
            File out = null;
            String error = null;
            HttpURLConnection conn = null;
            try {
                File dir = new File(getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                String safeName = info.apkName.replaceAll("[^A-Za-z0-9._-]", "_");
                if (!safeName.endsWith(".apk")) safeName += ".apk";
                out = new File(dir, safeName);
                conn = (HttpURLConnection) new URL(info.apkUrl).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setRequestProperty("User-Agent", "CloudMailAndroid/" + appVersionName());
                conn.setRequestProperty("Accept", "application/octet-stream");
                if (conn.getResponseCode() != 200) throw new Exception("http");
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long total = 0;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int n;
                    long lastShown = -1;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        md.update(buf, 0, n);
                        total += n;
                        long pct = info.apkSize > 0 ? total * 100 / info.apkSize : -1;
                        if (pct != lastShown) {
                            lastShown = pct;
                            final String msg = pct >= 0
                                    ? "正在下载 " + info.tag + "… " + pct + "%"
                                    : "正在下载 " + info.tag + "…";
                            mainHandler.post(() -> progress.setText(msg));
                        }
                    }
                }
                if (info.apkSize > 0 && total != info.apkSize) {
                    throw new Exception("size");
                }
                if (!info.sha256.isEmpty()) {
                    StringBuilder hex = new StringBuilder();
                    for (byte b : md.digest()) hex.append(String.format("%02x", b));
                    if (!hex.toString().equals(info.sha256)) throw new Exception("sha256");
                }
            } catch (Exception e) {
                error = "下载失败，可能是网络问题。开代理/VPN 后点「检查更新」再试。";
                if (out != null) out.delete();
                out = null;
            } finally {
                if (conn != null) conn.disconnect();
            }
            final File fOut = out;
            final String fError = error;
            mainHandler.post(() -> {
                dialog.dismiss();
                if (fError != null || fOut == null) {
                    toast(fError == null ? "下载失败，请再试。" : fError);
                    return;
                }
                if (!getPackageManager().canRequestPackageInstalls()) {
                    pendingInstallFile = fOut;
                    new AlertDialog.Builder(this)
                            .setTitle("还差一步")
                            .setMessage("新版已下载好。安卓需要你允许这个 App 安装更新："
                                    + "点「去允许」，打开允许后返回，就会弹出安装。")
                            .setPositiveButton("去允许", (d, w) -> {
                                try {
                                    Intent i = new Intent(
                                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + getPackageName()));
                                    startActivity(i);
                                } catch (Exception e) {
                                    toast("请在手机设置里允许「Cloud Mail 邮箱」安装未知应用，"
                                            + "然后点「检查更新」重试。");
                                }
                            })
                            .setNegativeButton("以后再说", null)
                            .show();
                    return;
                }
                launchInstaller(fOut);
            });
        });
    }

    private void launchInstaller(File apk) {
        try {
            Uri uri = new Uri.Builder()
                    .scheme("content")
                    .authority(getPackageName() + ".fileprovider")
                    .appendPath(apk.getName())
                    .build();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("打不开安装，请到 GitHub 下载页手动下载新版安装。");
        }
    }

    // ------------------------------------------------------------------ list screen


    private String folderName() {
        if (folder == FOLDER_SENT) return L("已发送", "Sent");
        if (folder == FOLDER_TRASH) return L("回收站", "Trash");
        if (folder == FOLDER_DRAFT) return L("草稿箱", "Drafts");
        if (folder == FOLDER_STAR) return L("星标邮件", "Starred");
        if (folder == FOLDER_CUSTOM) return customFolderName.isEmpty()
                ? L("文件夹", "Folder") : customFolderName;
        return L("收件箱", "Inbox");
    }

    private String avatarLetter(Account acc) {
        String src = acc == null ? "" : (!acc.name.isEmpty() ? acc.name : acc.email);
        if (src.isEmpty()) return "?";
        return src.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    /** Icon button for the web-style top bar: big glyph, clear tap target. */
    private Button iconButton(String glyph, int color) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextSize(20);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextColor(color);
        b.setBackgroundColor(Color.TRANSPARENT);
        // Material Button defaults to 88dp min width; without clearing it the
        // top-bar icons fill the screen and squeeze out title + avatar (v1.4 bug).
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setMinimumHeight(0);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    /** Avatar box like the web UI: rounded square with the first letter + caret. */
    private LinearLayout avatarBox(Account acc, boolean dark) {
        LinearLayout box = row();
        TextView av = text(avatarLetter(acc), 17, true, dark ? Color.WHITE : C_TEXT);
        av.setGravity(Gravity.CENTER);
        GradientDrawable d = roundedBg(dark ? Color.parseColor("#33333F") : C_BG, 8);
        d.setStroke(dp(1), dark ? Color.parseColor("#555566") : C_BORDER);
        av.setBackground(d);
        box.addView(av, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView caret = text("▾", 14, true, dark ? Color.WHITE : C_SECONDARY);
        caret.setPadding(dp(2), 0, dp(2), 0);
        box.addView(caret);
        box.setPadding(dp(4), dp(3), dp(2), dp(3));
        box.setOnClickListener(v -> showAvatarCard());
        return box;
    }

    /**
     * Web-style top bar: menu + title + refresh + compose + search + avatar.
     * onMenu opens the sidebar drawer of the current screen.
     */
    private LinearLayout topBar(String title, Runnable onMenu, boolean withSearch) {
        LinearLayout bar = row();
        bar.setBackgroundColor(C_BG);
        bar.setPadding(dp(4), dp(6), dp(6), dp(6));
        Button menuBtn = iconButton("☰", C_TEXT);
        menuBtn.setContentDescription(L("菜单", "Menu"));
        menuBtn.setOnClickListener(v -> { if (onMenu != null) onMenu.run(); });
        bar.addView(menuBtn, new LinearLayout.LayoutParams(dp(44), dp(48)));
        LinearLayout titleCol = column();
        titleCol.setBackgroundColor(Color.TRANSPARENT);
        Account cur = currentAccount();
        TextView mailName = text(cur == null ? title : cur.email, 16, true, C_TEXT);
        mailName.setSingleLine(true);
        mailName.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(mailName);
        if (cur != null) {
            TextView sub = text(title, 13, false, C_SECONDARY);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(sub);
        }
        bar.addView(titleCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if ("list".equals(screen)) {
            Button refreshBtn = iconButton("⟳", C_TEXT);
            refreshBtn.setContentDescription(L("刷新", "Refresh"));
            refreshBtn.setOnClickListener(v -> loadList(false));
            bar.addView(refreshBtn, new LinearLayout.LayoutParams(dp(42), dp(48)));
        }
        Button composeBtn = iconButton("✎", C_TEXT);
        composeBtn.setContentDescription(L("写信", "Compose"));
        composeBtn.setOnClickListener(v -> {
            clearComposePrefill();
            composeReturnToDetail = false;
            showCompose(null);
        });
        bar.addView(composeBtn, new LinearLayout.LayoutParams(dp(42), dp(48)));
        if (withSearch) {
            Button searchBtn = iconButton("🔍", C_TEXT);
            searchBtn.setTextSize(17);
            searchBtn.setContentDescription(L("搜索", "Search"));
            searchBtn.setOnClickListener(v -> {
                searchBarVisible = !searchBarVisible;
                if (!searchBarVisible && !searchText.isEmpty()) {
                    searchText = "";
                    selectedIds.clear();
                    showList(true);
                } else {
                    showList(false);
                }
            });
            bar.addView(searchBtn, new LinearLayout.LayoutParams(dp(42), dp(48)));
        }
        Account acc = currentAccount();
        if (acc != null) {
            bar.addView(avatarBox(acc, false), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return bar;
    }

    private View dividerLine() {
        View v = new View(this);
        v.setBackgroundColor(C_BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    /**
     * Wrap a screen in the web-style dark sidebar drawer. Returns the drawer
     * panel; callers add their content into the returned holder via
     * drawerContent(). The drawer starts hidden; menu button shows it.
     */
    private android.widget.FrameLayout drawerRoot;
    private LinearLayout drawerPanel;
    private View drawerScrim;

    private LinearLayout wrapWithDrawer(LinearLayout content) {
        drawerRoot = new android.widget.FrameLayout(this);
        drawerRoot.setBackgroundColor(C_BG);
        drawerRoot.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(Color.parseColor("#88000000"));
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setOnClickListener(v -> setDrawerOpen(false));
        drawerRoot.addView(drawerScrim, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        drawerPanel = buildDrawer();
        int w = Math.min(dp(320),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.82f));
        android.widget.FrameLayout.LayoutParams dpParams =
                new android.widget.FrameLayout.LayoutParams(w,
                        ViewGroup.LayoutParams.MATCH_PARENT);
        dpParams.gravity = Gravity.START;
        drawerPanel.setVisibility(View.GONE);
        drawerRoot.addView(drawerPanel, dpParams);
        return content;
    }

    private void setDrawerOpen(boolean open) {
        if (drawerPanel == null) return;
        if (open) {
            rebuildDrawer();
            refreshFolderCache();
            refreshAdminStatus();
        }
        drawerPanel.setVisibility(open ? View.VISIBLE : View.GONE);
        if (drawerScrim != null) drawerScrim.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    // Rebuild the drawer panel in place WITHOUT triggering another refresh.
    // Async callbacks (folder list / admin status) must use this: rebuilding
    // via setDrawerOpen(true) re-ran refreshFolderCache(), whose callback
    // rebuilt again — an endless loop resetting the scroll position, so the
    // sidebar could not be scrolled down to the admin section.
    private void rebuildDrawer() {
        if (drawerPanel == null || drawerRoot == null) return;
        LinearLayout fresh = buildDrawer();
        int idx = drawerRoot.indexOfChild(drawerPanel);
        android.widget.FrameLayout.LayoutParams lp =
                (android.widget.FrameLayout.LayoutParams) drawerPanel.getLayoutParams();
        boolean wasVisible = drawerPanel.getVisibility() == View.VISIBLE;
        drawerRoot.removeView(drawerPanel);
        drawerPanel = fresh;
        drawerPanel.setVisibility(wasVisible ? View.VISIBLE : View.GONE);
        drawerRoot.addView(drawerPanel, idx, lp);
    }

    private TextView drawerItem(String icon, String label, boolean active,
                                boolean dim, Runnable onClick) {
        TextView t = text(icon + "   " + label, 17, active,
                dim ? Color.parseColor("#9A9AA8") : Color.WHITE);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(dp(46));
        t.setPadding(dp(16), dp(6), dp(12), dp(6));
        if (active) t.setBackground(roundedBg(Color.parseColor("#2A2A35"), 10));
        t.setOnClickListener(v -> { setDrawerOpen(false); onClick.run(); });
        return t;
    }

    private void goFolder(int f) {
        folder = f;
        searchText = "";
        selectedIds.clear();
        showList(true);
    }

    private LinearLayout buildDrawer() {
        LinearLayout panel = column();
        panel.setBackgroundColor(Color.parseColor("#17171F"));
        panel.setPadding(dp(12), dp(18), dp(12), dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout inner = column();
        inner.setBackgroundColor(Color.parseColor("#17171F"));
        scroll.addView(inner);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout head = row();
        head.setPadding(dp(6), dp(2), dp(6), dp(14));
        TextView logo = text("✉", 24, true, Color.parseColor("#29B6F6"));
        head.addView(logo);
        TextView brand = text("  Cloud Mail", 22, true, Color.WHITE);
        head.addView(brand);
        inner.addView(head);
        Account curAcc = currentAccount();
        if (curAcc != null) {
            TextView who = text(curAcc.email, 15, true, Color.parseColor("#C9C9D4"));
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            who.setPadding(dp(6), 0, dp(6), dp(12));
            inner.addView(who);
        }

        boolean inList = "list".equals(screen);
        inner.addView(drawerItem("📥", L("收件箱", "Inbox"),
                inList && folder == FOLDER_INBOX, false, () -> goFolder(FOLDER_INBOX)));
        inner.addView(drawerItem("➤", L("已发送", "Sent"),
                inList && folder == FOLDER_SENT, false, () -> goFolder(FOLDER_SENT)));
        inner.addView(drawerItem("📄", L("草稿箱", "Drafts"),
                inList && folder == FOLDER_DRAFT, false, () -> goFolder(FOLDER_DRAFT)));
        inner.addView(drawerItem("☆", L("星标邮件", "Starred"),
                inList && folder == FOLDER_STAR, false, () -> goFolder(FOLDER_STAR)));

        // 收起/展开 toggles the group below, like the web sidebar.
        TextView toggle = text((drawerMoreExpanded ? "▾   " : "▸   ")
                + (drawerMoreExpanded ? L("收起", "Collapse") : L("展开", "Expand")),
                16, false, Color.parseColor("#9A9AA8"));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setMinHeight(dp(42));
        toggle.setPadding(dp(16), dp(4), dp(12), dp(4));
        toggle.setOnClickListener(v -> {
            drawerMoreExpanded = !drawerMoreExpanded;
            rebuildDrawer();
        });
        inner.addView(toggle);

        if (drawerMoreExpanded) {
            inner.addView(drawerItem("🗑", L("回收站", "Trash"),
                    inList && folder == FOLDER_TRASH, false, () -> goFolder(FOLDER_TRASH)));
            inner.addView(drawerItem("⚙", L("个人设置", "Settings"),
                    "settings".equals(screen), false, this::showSettings));

            TextView folderHead = text((drawerFoldersExpanded ? "▾   " : "▸   ")
                    + "📁  " + L("文件夹", "Folders"),
                    17, false, Color.parseColor("#C9C9D4"));
            folderHead.setGravity(Gravity.CENTER_VERTICAL);
            folderHead.setMinHeight(dp(46));
            folderHead.setPadding(dp(16), dp(6), dp(12), dp(6));
            folderHead.setOnClickListener(v -> {
                drawerFoldersExpanded = !drawerFoldersExpanded;
                rebuildDrawer();
            });
            inner.addView(folderHead);
            if (drawerFoldersExpanded) {
                if (folderCache.isEmpty()) {
                    TextView none = text("      " + L("还没有文件夹", "No folders yet"),
                            15, false, Color.parseColor("#9A9AA8"));
                    none.setPadding(dp(16), dp(6), dp(12), dp(6));
                    inner.addView(none);
                }
                for (JSONObject fo : folderCache) {
                    final long fid = fo.optLong("folderId", 0);
                    final String fname = optStr(fo, "name");
                    TextView item = drawerItem("   📁", fname,
                            inList && folder == FOLDER_CUSTOM && customFolderId == fid,
                            false, () -> {
                                customFolderId = fid;
                                customFolderName = fname;
                                goFolder(FOLDER_CUSTOM);
                            });
                    item.setOnLongClickListener(v -> {
                        showFolderManageDialog(fid, fname);
                        return true;
                    });
                    inner.addView(item);
                }
                inner.addView(drawerItem("   ＋", L("新建文件夹", "New folder"),
                        false, true, this::showCreateFolderDialog));
            }
        }

        // Admin-only management section, like the web sidebar. Normal users
        // never see it; admin status comes from loginUserInfo (type 0 / *).
        if (isAdminCached(curAcc)) {
            TextView adminHead = text(L("管理", "Admin"), 16, true,
                    Color.parseColor("#C9C9D4"));
            adminHead.setPadding(dp(16), dp(18), dp(12), dp(4));
            inner.addView(adminHead);
            inner.addView(drawerItem("◔", L("分析页", "Analytics"),
                    "adminAnalysis".equals(screen), false, this::showAdminAnalysis));
            inner.addView(drawerItem("👤", L("用户列表", "Users"),
                    "adminUsers".equals(screen), false, () -> showAdminUsers(true)));
            inner.addView(drawerItem("✉", L("全部邮件", "All mail"),
                    "adminAllMail".equals(screen) || "adminMailDetail".equals(screen),
                    false, () -> showAdminAllMail(true)));
            inner.addView(drawerItem("🔒", L("权限控制", "Roles"),
                    "adminRoles".equals(screen), false, this::showAdminRoles));
            inner.addView(drawerItem("🔑", L("注册密钥", "Invite codes"),
                    "adminRegKeys".equals(screen), false, this::showAdminRegKeys));
            inner.addView(drawerItem("🖥", L("系统设置", "System settings"),
                    "adminSettings".equals(screen), false, this::showAdminSettings));
        }
        return panel;
    }

    private void refreshFolderCache() {
        Account acc = currentAccount();
        if (acc == null) return;
        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/folder/list", null);
            if (!r.ok()) return;
            List<JSONObject> list = new ArrayList<>();
            if (r.data instanceof JSONArray) {
                JSONArray arr = (JSONArray) r.data;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) list.add(o);
                }
            }
            mainHandler.post(() -> {
                boolean changed = folderCache.size() != list.size();
                if (!changed) {
                    for (int i = 0; i < list.size(); i++) {
                        JSONObject a = folderCache.get(i), b = list.get(i);
                        if (a.optLong("folderId", 0) != b.optLong("folderId", 0)
                                || !optStr(a, "name").equals(optStr(b, "name"))) {
                            changed = true;
                            break;
                        }
                    }
                }
                folderCache.clear();
                folderCache.addAll(list);
                if (changed && drawerPanel != null
                        && drawerPanel.getVisibility() == View.VISIBLE
                        && drawerFoldersExpanded) {
                    rebuildDrawer();
                }
            });
        });
    }

    private void showCreateFolderDialog() {
        Account acc = currentAccount();
        if (acc == null) return;
        EditText nameEdit = bigEdit(L("文件夹名字", "Folder name"), InputType.TYPE_CLASS_TEXT);
        nameEdit.setSingleLine(true);
        nameEdit.setPadding(dp(16), dp(10), dp(16), dp(10));
        new AlertDialog.Builder(this)
                .setTitle(L("新建文件夹", "New folder"))
                .setView(nameEdit)
                .setPositiveButton(L("创建", "Create"), (d, w) -> {
                    String name = nameEdit.getText().toString().trim();
                    if (name.isEmpty()) { toast(L("请先写文件夹名字", "Enter a folder name")); return; }
                    executor.execute(() -> {
                        Resp r;
                        try {
                            JSONObject body = new JSONObject();
                            body.put("name", name);
                            r = api(acc, "POST", "/api/folder/add", body);
                        } catch (Exception e) {
                            r = new Resp(); r.networkError = true;
                        }
                        final Resp fr = r;
                        mainHandler.post(() -> {
                            if (fr.ok()) {
                                toast(L("文件夹已创建：", "Folder created: ") + name);
                                refreshFolderCache();
                            } else {
                                toast(plainError(fr, L("创建文件夹失败，可能重名或数量到上限了。",
                                        "Could not create folder (duplicate name or limit reached).")));
                            }
                        });
                    });
                })
                .setNegativeButton(L("取消", "Cancel"), null)
                .show();
    }

    private void showFolderManageDialog(long folderId, String name) {
        Account acc = currentAccount();
        if (acc == null) return;
        String[] items = {L("改名字", "Rename"), L("删除文件夹", "Delete folder")};
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        EditText nameEdit = bigEdit(L("新名字", "New name"),
                                InputType.TYPE_CLASS_TEXT);
                        nameEdit.setSingleLine(true);
                        nameEdit.setText(name);
                        nameEdit.setPadding(dp(16), dp(10), dp(16), dp(10));
                        new AlertDialog.Builder(this)
                                .setTitle(L("改名字", "Rename"))
                                .setView(nameEdit)
                                .setPositiveButton(L("保存", "Save"), (d2, w2) -> {
                                    String nn = nameEdit.getText().toString().trim();
                                    if (nn.isEmpty()) return;
                                    executor.execute(() -> {
                                        Resp r;
                                        try {
                                            JSONObject body = new JSONObject();
                                            body.put("name", nn);
                                            body.put("folderId", folderId);
                                            r = api(acc, "PUT", "/api/folder/update", body);
                                        } catch (Exception e) {
                                            r = new Resp(); r.networkError = true;
                                        }
                                        final Resp fr = r;
                                        mainHandler.post(() -> {
                                            if (fr.ok()) {
                                                if (customFolderId == folderId) customFolderName = nn;
                                                toast(L("已改名", "Renamed"));
                                                refreshFolderCache();
                                                if ("list".equals(screen)) showList(false);
                                            } else {
                                                toast(plainError(fr, L("改名失败，可能重名了。",
                                                        "Rename failed (duplicate name?).")));
                                            }
                                        });
                                    });
                                })
                                .setNegativeButton(L("取消", "Cancel"), null)
                                .show();
                    } else {
                        confirm(L("删除文件夹", "Delete folder"),
                                L("删除文件夹「" + name + "」？里面的邮件不会被删除，会回到原来的收件箱/已发送。",
                                        "Delete folder \"" + name + "\"? Its mail is kept."),
                                L("删除", "Delete"), () -> {
                                    executor.execute(() -> {
                                        Resp r = api(acc, "DELETE",
                                                "/api/folder/delete?folderId=" + folderId, null);
                                        mainHandler.post(() -> {
                                            if (r.ok()) {
                                                toast(L("文件夹已删除", "Folder deleted"));
                                                refreshFolderCache();
                                                if (folder == FOLDER_CUSTOM
                                                        && customFolderId == folderId) {
                                                    goFolder(FOLDER_INBOX);
                                                }
                                            } else {
                                                toast(plainError(r, L("删除文件夹失败，请再试。",
                                                        "Delete folder failed.")));
                                            }
                                        });
                                    });
                                });
                    }
                })
                .show();
    }

    /** Move mails to a folder (folderId 0 = move out). ids may be batch selection. */
    private void showMoveToFolderDialog(List<Long> ids, Runnable afterDone) {
        Account acc = currentAccount();
        if (acc == null || ids.isEmpty()) return;
        toast(L("正在加载文件夹…", "Loading folders…"));
        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/folder/list", null);
            List<JSONObject> list = new ArrayList<>();
            if (r.ok() && r.data instanceof JSONArray) {
                JSONArray arr = (JSONArray) r.data;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) list.add(o);
                }
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                if (!fr.ok()) {
                    toast(plainError(fr, L("文件夹加载失败，请检查网络后再试。",
                            "Could not load folders.")));
                    return;
                }
                folderCache.clear();
                folderCache.addAll(list);
                List<String> labels = new ArrayList<>();
                for (JSONObject fo : list) labels.add("📁 " + optStr(fo, "name"));
                labels.add(L("移出文件夹（回原处）", "Remove from folder"));
                labels.add("＋ " + L("新建文件夹", "New folder"));
                new AlertDialog.Builder(this)
                        .setTitle(L("移动到文件夹", "Move to folder"))
                        .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                            if (which < list.size()) {
                                long fid = list.get(which).optLong("folderId", 0);
                                moveMails(ids, fid, optStr(list.get(which), "name"), afterDone);
                            } else if (which == list.size()) {
                                moveMails(ids, 0, "", afterDone);
                            } else {
                                showCreateFolderDialog();
                            }
                        })
                        .show();
            });
        });
    }

    private void moveMails(List<Long> ids, long folderId, String folderLabel,
                           Runnable afterDone) {
        Account acc = currentAccount();
        if (acc == null) return;
        executor.execute(() -> {
            Resp r;
            try {
                JSONObject body = new JSONObject();
                body.put("folderId", folderId);
                JSONArray arr = new JSONArray();
                for (Long id : ids) arr.put(id.longValue());
                body.put("emailIds", arr);
                r = api(acc, "PUT", "/api/email/move", body);
            } catch (Exception e) {
                r = new Resp(); r.networkError = true;
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                if (fr.ok()) {
                    toast(folderId == 0
                            ? L("已移出文件夹", "Removed from folder")
                            : L("已移到「" + folderLabel + "」", "Moved to \"" + folderLabel + "\""));
                    if (afterDone != null) afterDone.run();
                } else {
                    toast(plainError(fr, L("移动失败，邮件还在原处，请再试。",
                            "Move failed.")));
                }
            });
        });
    }

    private void toggleStar(JSONObject mail, Runnable afterDone) {
        Account acc = currentAccount();
        if (acc == null) return;
        long emailId = mail.optLong("emailId", 0);
        boolean starred = mail.optInt("isStar", 0) == 1;
        executor.execute(() -> {
            Resp r;
            if (starred) {
                r = api(acc, "DELETE", "/api/star/cancel?emailId=" + emailId, null);
            } else {
                try {
                    JSONObject body = new JSONObject();
                    body.put("emailId", emailId);
                    r = api(acc, "POST", "/api/star/add", body);
                } catch (Exception e) {
                    r = new Resp(); r.networkError = true;
                }
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                if (fr.ok()) {
                    try { mail.put("isStar", starred ? 0 : 1); } catch (Exception ignored) {}
                    for (JSONObject o : mailItems) {
                        if (o.optLong("emailId", 0) == emailId) {
                            try { o.put("isStar", starred ? 0 : 1); } catch (Exception ignored) {}
                        }
                    }
                    toast(starred ? L("已取消星标", "Star removed")
                            : L("已加星标", "Starred"));
                    if (folder == FOLDER_STAR && starred) removeFromList(emailId);
                    if (listAdapter != null) listAdapter.notifyDataSetChanged();
                    updateListStatus();
                    if (afterDone != null) afterDone.run();
                } else {
                    toast(plainError(fr, L("星标操作失败，请再试。", "Star failed.")));
                }
            });
        });
    }

    // ------------------------------------------------------------------ local drafts

    private String draftsKey(Account acc) {
        return "drafts_" + accountKey(acc);
    }

    private JSONArray loadDrafts(Account acc) {
        try {
            return new JSONArray(getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getString(draftsKey(acc), "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveDrafts(Account acc, JSONArray arr) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(draftsKey(acc), arr.toString()).apply();
    }

    private long saveDraft(Account acc, long draftId, String to, String subject,
                           String content) {
        JSONArray arr = loadDrafts(acc);
        JSONArray out = new JSONArray();
        long id = draftId > 0 ? draftId : System.currentTimeMillis();
        try {
            JSONObject d = new JSONObject();
            d.put("draftId", id);
            d.put("to", to);
            d.put("subject", subject);
            d.put("content", content);
            d.put("time", System.currentTimeMillis());
            out.put(d);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.optLong("draftId", 0) != id) out.put(o);
            }
        } catch (Exception ignored) {}
        saveDrafts(acc, out);
        return id;
    }

    private void deleteDrafts(Account acc, Set<Long> ids) {
        JSONArray arr = loadDrafts(acc);
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !ids.contains(o.optLong("draftId", 0))) out.put(o);
        }
        saveDrafts(acc, out);
    }

    private void showList(boolean reload) {
        applyTheme();
        screen = "list";
        Account acc = currentAccount();
        if (acc == null) {
            showAccountChooser();
            return;
        }
        LinearLayout root = column();
        root.addView(topBar(folderName(), () -> setDrawerOpen(true), true));
        root.addView(dividerLine());

        // Search row (toggled from the top bar, like the web UI).
        if (searchBarVisible || !searchText.isEmpty()) {
            LinearLayout searchRow = row();
            searchRow.setPadding(dp(10), dp(6), dp(10), dp(4));
            EditText searchEdit = bigEdit(L("搜邮件", "Search mail"), InputType.TYPE_CLASS_TEXT);
            searchEdit.setSingleLine(true);
            searchEdit.setText(searchText);
            searchEdit.setTextSize(16);
            searchEdit.setMinHeight(dp(48));
            searchRow.addView(searchEdit, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button searchBtn = bigButton(L("搜索", "Search"), false);
            searchBtn.setTextSize(16);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.leftMargin = dp(8);
            searchBtn.setOnClickListener(v -> {
                searchText = searchEdit.getText().toString().trim();
                selectedIds.clear();
                loadList(false);
            });
            searchRow.addView(searchBtn, sp);
            if (!searchText.isEmpty()) {
                Button clearBtn = bigButton(L("清除", "Clear"), false);
                clearBtn.setTextSize(16);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cp.leftMargin = dp(8);
                clearBtn.setOnClickListener(v -> {
                    searchText = "";
                    selectedIds.clear();
                    showList(true);
                });
                searchRow.addView(clearBtn, cp);
            }
            root.addView(searchRow);
        }

        folderTitleView = text(folderName(), 17, true, C_TEXT);
        folderTitleView.setPadding(dp(14), dp(6), dp(14), dp(0));
        root.addView(folderTitleView);

        statusView = text("", 14, false, C_SECONDARY);
        statusView.setPadding(dp(14), dp(1), dp(14), dp(4));
        root.addView(statusView);
        root.addView(buildSelectionBar());

        ListView listView = new ListView(this);
        listView.setDividerHeight(dp(1));
        loadMoreButton = bigButton(L("加载更多", "Load more"), false);
        loadMoreButton.setVisibility(View.GONE);
        loadMoreButton.setOnClickListener(v -> loadList(true));
        listView.addFooterView(loadMoreButton);
        listAdapter = new BaseAdapter() {
            @Override public int getCount() { return mailItems.size(); }
            @Override public Object getItem(int pos) { return mailItems.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                return mailRowView(mailItems.get(pos));
            }
        };
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= mailItems.size()) return;
            JSONObject item = mailItems.get(pos);
            if (folder == FOLDER_DRAFT) {
                openDraft(item);
            } else {
                openMail(item);
            }
        });
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        wrapWithDrawer(root);
        setContentView(drawerRoot);
        updateSelectionBar();
        updateListStatus();
        refreshAdminStatus();
        if (reload) loadList(false);
    }

    private void openDraft(JSONObject item) {
        composePrefillTo = optStr(item, "to");
        composePrefillSubject = optStr(item, "subject");
        composePrefillContent = optStr(item, "content");
        composeDraftId = item.optLong("draftId", 0);
        composeTitleOverride = L("草稿", "Draft");
        composeIsForward = false;
        composeReturnToDetail = false;
        showCompose(null);
    }

    private Button selectionButton(String label, boolean primary, boolean danger) {
        Button b = bigButton(label, primary);
        b.setTextSize(16);
        b.setMinHeight(dp(48));
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        if (danger) {
            b.setTextColor(Color.WHITE);
            b.setBackground(roundedBg(C_DANGER, 10));
        }
        return b;
    }

    private LinearLayout buildSelectionBar() {
        selectionBar = column();
        selectionBar.setBackgroundColor(C_BAR_BG);
        selectionBar.setPadding(dp(10), dp(6), dp(10), dp(6));

        LinearLayout line1 = row();
        selectionCountView = text("已选 0 封", 16, true, C_TEXT);
        line1.addView(selectionCountView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectAllButton = selectionButton("全选", false, false);
        selectAllButton.setOnClickListener(v -> toggleSelectAll());
        line1.addView(selectAllButton);
        selectionCancelButton = selectionButton("取消选择", false, false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.leftMargin = dp(8);
        selectionCancelButton.setOnClickListener(v -> {
            selectedIds.clear();
            if (listAdapter != null) listAdapter.notifyDataSetChanged();
            updateSelectionBar();
        });
        line1.addView(selectionCancelButton, cp);
        selectionBar.addView(line1);

        LinearLayout line2 = row();
        line2.setPadding(0, dp(6), 0, 0);
        selectionRestoreButton = selectionButton("恢复所选", true, false);
        selectionRestoreButton.setOnClickListener(v -> confirmBatchRestore());
        line2.addView(selectionRestoreButton, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectionDeleteButton = selectionButton("删除所选", false, true);
        LinearLayout.LayoutParams dp3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dp3.leftMargin = dp(8);
        selectionDeleteButton.setOnClickListener(v -> confirmBatchDelete());
        line2.addView(selectionDeleteButton, dp3);
        selectionBar.addView(line2);

        LinearLayout line3 = row();
        line3.setPadding(0, dp(6), 0, 0);
        selectionMoveButton = selectionButton(L("移动到文件夹", "Move to folder"), false, false);
        selectionMoveButton.setOnClickListener(v -> {
            if (selectedIds.isEmpty()) return;
            showMoveToFolderDialog(new ArrayList<>(selectedIds), () -> {
                selectedIds.clear();
                updateSelectionBar();
                loadList(false);
            });
        });
        line3.addView(selectionMoveButton, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectionBar.addView(line3);

        selectionBar.setVisibility(View.GONE);
        return selectionBar;
    }

    private void updateSelectionBar() {
        if (selectionBar == null) return;
        if (selectedIds.isEmpty()) {
            selectionBar.setVisibility(View.GONE);
            return;
        }
        selectionBar.setVisibility(View.VISIBLE);
        selectionCountView.setText("已选 " + selectedIds.size() + " 封");
        boolean allShown = !mailItems.isEmpty()
                && selectedIds.size() >= mailItems.size();
        selectAllButton.setText(allShown ? "取消全选" : "全选");
        selectionRestoreButton.setVisibility(
                folder == FOLDER_TRASH ? View.VISIBLE : View.GONE);
        if (selectionMoveButton != null) {
            selectionMoveButton.setVisibility(
                    folder == FOLDER_TRASH || folder == FOLDER_DRAFT
                            ? View.GONE : View.VISIBLE);
            selectionMoveButton.setEnabled(!batchBusy);
        }
        selectionDeleteButton.setText(
                folder == FOLDER_TRASH ? "彻底删除所选" : "删除所选");
        boolean enabled = !batchBusy;
        selectAllButton.setEnabled(enabled);
        selectionCancelButton.setEnabled(enabled);
        selectionRestoreButton.setEnabled(enabled);
        selectionDeleteButton.setEnabled(enabled);
    }

    private void toggleSelectAll() {
        boolean allShown = !mailItems.isEmpty()
                && selectedIds.size() >= mailItems.size();
        selectedIds.clear();
        if (!allShown) {
            for (JSONObject o : mailItems) {
                long id = o.optLong("emailId", 0);
                if (id != 0) selectedIds.add(id);
            }
        }
        if (listAdapter != null) listAdapter.notifyDataSetChanged();
        updateSelectionBar();
    }

    private String joinIds(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(ids.get(i));
        }
        return sb.toString();
    }

    private void confirmBatchDelete() {
        if (selectedIds.isEmpty() || batchBusy) return;
        if (folder == FOLDER_DRAFT) {
            final int count = selectedIds.size();
            confirm(L("删除草稿", "Delete drafts"),
                    L("删除选中的 " + count + " 封本机草稿？删了找不回来。",
                            "Delete " + count + " local draft(s)?"),
                    L("删除", "Delete"), () -> {
                        Account acc = currentAccount();
                        if (acc != null) deleteDrafts(acc, new HashSet<>(selectedIds));
                        selectedIds.clear();
                        toast(L("草稿已删除", "Drafts deleted"));
                        loadList(false);
                    });
            return;
        }
        final boolean permanent = folder == FOLDER_TRASH;
        final int count = selectedIds.size();
        if (permanent) {
            confirm("彻底删除",
                    "彻底删除选中的 " + count + " 封邮件？\n删了就找不回来了，不能恢复。",
                    "彻底删除", () -> batchDelete(permanent));
        } else {
            confirm("删除所选邮件",
                    "把选中的 " + count + " 封邮件移到回收站？\n删错了可以在回收站恢复。",
                    "删除", () -> batchDelete(permanent));
        }
    }

    private void batchDelete(boolean permanent) {
        Account acc = currentAccount();
        if (acc == null || selectedIds.isEmpty() || batchBusy) return;
        final List<Long> ids = new ArrayList<>(selectedIds);
        batchBusy = true;
        updateSelectionBar();
        toast(permanent ? "正在彻底删除…" : "正在删除…");
        executor.execute(() -> {
            Resp r = api(acc, "DELETE",
                    (permanent ? "/api/email/trashDelete?emailIds="
                            : "/api/email/delete?emailIds=") + joinIds(ids), null);
            mainHandler.post(() -> {
                batchBusy = false;
                if (r.ok()) {
                    for (Long id : ids) removeFromList(id);
                    selectedIds.clear();
                    if (listAdapter != null) listAdapter.notifyDataSetChanged();
                    updateSelectionBar();
                    updateListStatus();
                    toast(permanent
                            ? "已彻底删除 " + ids.size() + " 封"
                            : "已删除 " + ids.size() + " 封，已移到回收站");
                    loadList(false);
                } else if (r.code == 401) {
                    updateSelectionBar();
                    showAddAccount(acc.server, acc.email, "登录过期了，请重新输入密码。", false);
                } else {
                    updateSelectionBar();
                    toast(plainError(r, "删除失败，所选邮件还在，请再试一次。"));
                }
            });
        });
    }

    private void confirmBatchRestore() {
        if (selectedIds.isEmpty() || batchBusy) return;
        final int count = selectedIds.size();
        confirm("恢复所选邮件",
                "恢复选中的 " + count + " 封邮件？恢复后会回到原来的邮箱。",
                "恢复", this::batchRestore);
    }

    private void batchRestore() {
        Account acc = currentAccount();
        if (acc == null || selectedIds.isEmpty() || batchBusy) return;
        final List<Long> ids = new ArrayList<>(selectedIds);
        batchBusy = true;
        updateSelectionBar();
        toast("正在恢复…");
        executor.execute(() -> {
            Resp r;
            try {
                JSONObject body = new JSONObject();
                JSONArray arr = new JSONArray();
                for (Long id : ids) arr.put(id.longValue());
                body.put("emailIds", arr);
                r = api(acc, "PUT", "/api/email/restore", body);
            } catch (Exception e) {
                r = new Resp();
                r.networkError = true;
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                batchBusy = false;
                if (fr.ok()) {
                    for (Long id : ids) removeFromList(id);
                    selectedIds.clear();
                    if (listAdapter != null) listAdapter.notifyDataSetChanged();
                    updateSelectionBar();
                    updateListStatus();
                    toast("已恢复 " + ids.size() + " 封");
                    loadList(false);
                } else if (fr.code == 401) {
                    updateSelectionBar();
                    showAddAccount(acc.server, acc.email, "登录过期了，请重新输入密码。", false);
                } else {
                    updateSelectionBar();
                    toast(plainError(fr, "恢复失败，所选邮件还在，请再试一次。"));
                }
            });
        });
    }

    private View mailRowView(JSONObject item) {
        boolean unread = (folder == FOLDER_INBOX || folder == FOLDER_STAR || folder == FOLDER_CUSTOM) && item.optInt("unread", 1) == 0;
        final long emailId = item.optLong("emailId", 0);
        final int normalBg = unread ? C_UNREAD_BG : C_BG;
        LinearLayout outer = row();
        outer.setPadding(dp(2), dp(8), dp(12), dp(8));
        outer.setBackgroundColor(selectedIds.contains(emailId)
                ? C_SELECT_BG : normalBg);
        outer.setMinimumHeight(dp(64));

        CheckBox check = new CheckBox(this);
        check.setChecked(selectedIds.contains(emailId));
        check.setEnabled(emailId != 0);
        check.setFocusable(false);
        check.setMinWidth(dp(48));
        check.setMinHeight(dp(52));
        check.setPadding(0, 0, 0, 0);
        check.setScaleX(1.2f);
        check.setScaleY(1.2f);
        check.setOnCheckedChangeListener((v, checked) -> {
            if (checked) selectedIds.add(emailId);
            else selectedIds.remove(emailId);
            outer.setBackgroundColor(checked
                    ? C_SELECT_BG : normalBg);
            updateSelectionBar();
        });
        outer.addView(check, new LinearLayout.LayoutParams(dp(48),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout rowLayout = column();
        rowLayout.setBackgroundColor(Color.TRANSPARENT);
        outer.addView(rowLayout, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String who;
        if (folder == FOLDER_DRAFT) {
            who = L("发给：", "To: ") + firstNonEmpty(optStr(item, "to"), L("（未填收件人）", "(no recipient)"));
        } else if (folder == FOLDER_SENT) {
            who = "发给：" + firstNonEmpty(optStr(item, "toEmail"), "（未知）");
        } else {
            String name = optStr(item, "name");
            String from = optStr(item, "sendEmail");
            who = name.isEmpty() ? from : name + " <" + from + ">";
            if (who.trim().isEmpty()) who = "（未知发件人）";
        }
        LinearLayout headRow = row();
        TextView whoView = text((unread ? "● 未读  " : "") + who, 14, unread, unread ? C_PRIMARY_DARK : C_TEXT);
        whoView.setSingleLine(true);
        whoView.setEllipsize(TextUtils.TruncateAt.END);
        headRow.addView(whoView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String dateText = folder == FOLDER_DRAFT
                ? formatListDate(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                        Locale.ROOT).format(new Date(item.optLong("time", 0))))
                : formatListDate(optStr(item, "createTime"));
        TextView dateView = text(dateText, 13, false, C_SECONDARY);
        headRow.addView(dateView);
        rowLayout.addView(headRow);

        String subject = optStr(item, "subject");
        if (subject.isEmpty()) subject = "（无主题）";
        TextView subjectView = text(subject, 16, true, C_TEXT);
        subjectView.setMaxLines(2);
        subjectView.setEllipsize(TextUtils.TruncateAt.END);
        rowLayout.addView(subjectView, matchWrapMargin(2));

        String code = optStr(item, "code");
        if (!code.isEmpty()) {
            rowLayout.addView(text("验证码：" + code, 16, true, C_PRIMARY_DARK), matchWrapMargin(2));
        }

        String summary = folder == FOLDER_DRAFT
                ? optStr(item, "content") : optStr(item, "summary");
        if (!summary.isEmpty()) {
            TextView sumView = text(summary, 13, false, C_SECONDARY);
            sumView.setMaxLines(2);
            sumView.setEllipsize(TextUtils.TruncateAt.END);
            rowLayout.addView(sumView, matchWrapMargin(2));
        }
        if (folder != FOLDER_DRAFT) {
            boolean starred = item.optInt("isStar", 0) == 1;
            TextView starView = text(starred ? "★" : "☆", 21, starred,
                    starred ? Color.parseColor("#F9A825") : C_SECONDARY);
            starView.setGravity(Gravity.CENTER);
            starView.setMinWidth(dp(48));
            starView.setMinHeight(dp(52));
            starView.setOnClickListener(v -> toggleStar(item, null));
            outer.addView(starView, new LinearLayout.LayoutParams(dp(48),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return outer;
    }

    private void updateListStatus() {
        if (statusView == null) return;
        if (folderTitleView != null) {
            folderTitleView.setText(folderName()
                    + (searchText.isEmpty() ? "" : "（搜索：" + searchText + "）"));
        }
        if (loading) {
            statusView.setText("正在加载…");
        } else if (mailItems.isEmpty()) {
            statusView.setText(searchText.isEmpty()
                    ? folderName() + L("里没有邮件。点上面 ⟳ 刷新再看看。", " is empty. Tap ⟳ to refresh.")
                    : "没搜到这样的邮件。换个词再试，或者点「清除」。");
        } else if (mailTotal >= 0 && searchText.isEmpty()) {
            statusView.setText("共 " + mailTotal + " 封，已显示 " + mailItems.size() + " 封");
        } else {
            statusView.setText("已显示 " + mailItems.size() + " 封");
        }
        if (loadMoreButton != null) {
            loadMoreButton.setVisibility(hasMore && !loading ? View.VISIBLE : View.GONE);
        }
    }

    private String listPath(Account acc, long cursorId, String cursorTime, String searchType) {
        StringBuilder p = new StringBuilder();
        try {
            if (folder == FOLDER_STAR) {
                p.append("/api/star/list?emailId=").append(cursorId);
                p.append("&size=").append(PAGE_SIZE);
            } else if (folder == FOLDER_CUSTOM) {
                p.append("/api/email/list?folderId=").append(customFolderId);
                p.append("&emailId=").append(cursorId);
                p.append("&size=").append(PAGE_SIZE);
            } else if (folder == FOLDER_TRASH) {
                p.append("/api/email/list?");
                p.append("folder=trash");
                p.append("&emailId=").append(cursorId);
                p.append("&size=").append(PAGE_SIZE);
                if (cursorTime != null && !cursorTime.isEmpty()) {
                    p.append("&createTime=").append(URLEncoder.encode(cursorTime, "UTF-8"));
                }
            } else {
                p.append("/api/email/list?accountId=").append(acc.accountId);
                p.append("&allReceive=").append(acc.allReceive);
                p.append("&emailId=").append(cursorId);
                p.append("&timeSort=0");
                p.append("&size=").append(PAGE_SIZE);
                p.append("&type=").append(folder);
            }
            if (searchType != null && !searchText.isEmpty()) {
                p.append("&searchType=").append(searchType);
                p.append("&text=").append(URLEncoder.encode(searchText, "UTF-8"));
            }
        } catch (Exception ignored) {
        }
        return p.toString();
    }

    private void loadList(boolean append) {
        Account acc = currentAccount();
        if (acc == null || loading) return;
        loading = true;
        final int seq = ++loadSeq;
        updateListStatus();
        long cursorId = 0;
        String cursorTime = "";
        if (append && !mailItems.isEmpty()) {
            JSONObject last = mailItems.get(mailItems.size() - 1);
            cursorId = last.optLong("emailId", 0);
            cursorTime = optStr(last, "createTime");
        }
        final long fCursorId = cursorId;
        final String fCursorTime = cursorTime;
        final boolean searching = !searchText.isEmpty();
        if (folder == FOLDER_DRAFT) {
            JSONArray arr = loadDrafts(acc);
            mailItems.clear();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (searching) {
                    String hay = (optStr(o, "to") + " " + optStr(o, "subject")
                            + " " + optStr(o, "content")).toLowerCase(Locale.ROOT);
                    if (!hay.contains(searchText.toLowerCase(Locale.ROOT))) continue;
                }
                try { o.put("emailId", o.optLong("draftId", 0)); } catch (Exception ignored) {}
                mailItems.add(o);
            }
            mailTotal = mailItems.size();
            hasMore = false;
            loading = false;
            if (listAdapter != null) listAdapter.notifyDataSetChanged();
            updateSelectionBar();
            updateListStatus();
            return;
        }
        listExecutor.execute(() -> {
            Resp result;
            List<JSONObject> fetched = new ArrayList<>();
            int total = -1;
            if (searching && !append) {
                // Search subject + content + sender, merge and de-duplicate.
                String[] types = {"subject", "content", "senderAddress"};
                Set<Long> seen = new HashSet<>();
                Resp lastResp = null;
                for (String t : types) {
                    Resp r = api(acc, "GET", listPath(acc, 0, "", t), null);
                    lastResp = r;
                    if (!r.ok()) break;
                    for (JSONObject o : extractList(r)) {
                        long id = o.optLong("emailId", 0);
                        if (seen.add(id)) fetched.add(o);
                    }
                }
                result = lastResp;
                Collections.sort(fetched, (x, y) ->
                        Long.compare(y.optLong("emailId", 0), x.optLong("emailId", 0)));
            } else {
                result = api(acc, "GET", listPath(acc, fCursorId, fCursorTime, null), null);
                if (result.ok()) {
                    fetched = extractList(result);
                    if (result.data instanceof JSONObject) {
                        total = ((JSONObject) result.data).optInt("total", -1);
                    }
                }
            }
            final Resp fResult = result;
            final List<JSONObject> fFetched = fetched;
            final int fTotal = total;
            mainHandler.post(() -> {
                if (seq != loadSeq) return;
                loading = false;
                if (fResult == null || !fResult.ok()) {
                    if (fResult != null && fResult.code == 401) {
                        showAddAccount(acc.server, acc.email, "登录过期了，请重新输入密码。", false);
                        return;
                    }
                    if (statusView != null) {
                        statusView.setText(plainError(fResult, L("加载失败，请点 ⟳ 刷新再试。", "Load failed, tap ⟳ to retry.")));
                    }
                    if (loadMoreButton != null) loadMoreButton.setVisibility(View.GONE);
                    return;
                }
                if (append) {
                    Set<Long> seen = new HashSet<>();
                    for (JSONObject o : mailItems) seen.add(o.optLong("emailId", 0));
                    for (JSONObject o : fFetched) {
                        if (seen.add(o.optLong("emailId", 0))) mailItems.add(o);
                    }
                    hasMore = fFetched.size() >= PAGE_SIZE;
                } else {
                    mailItems.clear();
                    mailItems.addAll(fFetched);
                    mailTotal = fTotal;
                    hasMore = !searching && fFetched.size() >= PAGE_SIZE
                            && (mailTotal < 0 || mailItems.size() < mailTotal);
                }
                if (!append && !selectedIds.isEmpty()) {
                    Set<Long> shown = new HashSet<>();
                    for (JSONObject o : mailItems) shown.add(o.optLong("emailId", 0));
                    selectedIds.retainAll(shown);
                }
                if (listAdapter != null) listAdapter.notifyDataSetChanged();
                updateSelectionBar();
                updateListStatus();
            });
        });
    }

    private List<JSONObject> extractList(Resp r) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray arr = null;
            if (r.data instanceof JSONObject) {
                arr = ((JSONObject) r.data).optJSONArray("list");
            } else if (r.data instanceof JSONArray) {
                arr = (JSONArray) r.data;
            }
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(o);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // ------------------------------------------------------------------ detail

    private void openMail(JSONObject item) {
        Account acc = currentAccount();
        if (acc == null) return;
        long emailId = item.optLong("emailId", 0);
        toast("正在打开…");
        executor.execute(() -> {
            Resp r = api(acc, "GET", "/api/email/message?emailId=" + emailId, null);
            mainHandler.post(() -> {
                if (!r.ok() || !(r.data instanceof JSONObject)) {
                    if (r.code == 401) {
                        showAddAccount(acc.server, acc.email, "登录过期了，请重新输入密码。", false);
                    } else {
                        toast(plainError(r, "这封邮件打不开，请刷新后再试。"));
                    }
                    return;
                }
                JSONObject mail = (JSONObject) r.data;
                try {
                    if (mail.optLong("emailId", 0) == 0) mail.put("emailId", emailId);
                    if (!mail.has("isStar")) mail.put("isStar", item.optInt("isStar", 0));
                } catch (Exception ignored) {}
                // Mark read (server: unread 0 = unread, 1 = read).
                if (mail.optInt("unread", 1) == 0 && mail.optInt("type", 0) == 0) {
                    try { mail.put("unread", 1); } catch (Exception ignored) {}
                    try { item.put("unread", 1); } catch (Exception ignored) {}
                    executor.execute(() -> {
                        try {
                            JSONObject body = new JSONObject();
                            JSONArray ids = new JSONArray();
                            ids.put(emailId);
                            body.put("emailIds", ids);
                            body.put("unread", 1);
                            api(acc, "PUT", "/api/email/read", body);
                        } catch (Exception ignored) {
                        }
                    });
                }
                showDetail(mail, true);
            });
        });
    }

    private LinearLayout toolButton(String icon, String label, int color,
                                    View.OnClickListener listener) {
        LinearLayout b = column();
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(1), dp(4), dp(1), dp(4));
        b.setMinimumWidth(0);
        b.setMinimumHeight(dp(48));
        b.setBackground(roundedBg(C_LIGHT, 8));
        TextView ic = text(icon, 18, true, color);
        ic.setGravity(Gravity.CENTER);
        b.addView(ic);
        TextView lb = text(label, 11, true, color);
        lb.setGravity(Gravity.CENTER);
        lb.setSingleLine(true);
        lb.setEllipsize(TextUtils.TruncateAt.END);
        b.addView(lb);
        b.setOnClickListener(listener);
        return b;
    }

    /**
     * WebView that measures itself to the full height of its HTML content,
     * so it can sit inside the detail page ScrollView as one scrolling flow:
     * subject / sender / translate / body / attachments / hint all scroll
     * together and a long mail is never clipped to a fixed height.
     * Single-finger vertical drags are handed to the parent ScrollView;
     * two-finger pinch stays with the WebView for zooming, taps still
     * reach links.
     */
    private static class AutoHeightWebView extends WebView {
        AutoHeightWebView(Context context) {
            super(context);
            setVerticalScrollBarEnabled(false);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            // Ask for (effectively) unbounded height: measured height then
            // equals the real content height, however long the mail is.
            int unbounded = MeasureSpec.makeMeasureSpec(
                    Integer.MAX_VALUE >> 2, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, unbounded);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getPointerCount() >= 2) {
                // Pinch zoom belongs to the WebView.
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
            }
            boolean handled = super.onTouchEvent(event);
            if (event.getPointerCount() < 2 && getParent() != null) {
                // Single finger: let the outer ScrollView intercept
                // vertical drags so the whole detail page scrolls.
                // (WebView asks to keep touches for its own scrolling;
                // it has no inner scroll range at full content height.)
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return handled;
        }
    }

    /** Build a full-content-height WebView for an HTML mail body. */
    private WebView mailBodyWebView(String html, String server) {
        WebView web = new AutoHeightWebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(false);
        ws.setDomStorageEnabled(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setTextZoom(100);
        ws.setDefaultFontSize(16);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try {
                    String url = request.getUrl().toString();
                    if (url.startsWith("http://") || url.startsWith("https://")
                            || url.startsWith("mailto:") || url.startsWith("tel:")) {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    }
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onScaleChanged(WebView view, float oldScale, float newScale) {
                // Zooming changes the content height; re-measure so the
                // surrounding page grows/shrinks with it instead of clipping.
                view.post(view::requestLayout);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // Content (and late-loading images) can change the height
                // after first layout; re-measure a few times so nothing
                // at the end of a long mail stays clipped.
                view.requestLayout();
                view.postDelayed(view::requestLayout, 400);
                view.postDelayed(view::requestLayout, 1500);
            }
        });
        String fixed = html.replace("{{domain}}", server + "/");
        String wrapped = "<html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<style>html,body{height:auto!important;overflow:visible!important;}"
                + "body{font-size:16px;line-height:1.5;color:#111;"
                + "font-family:sans-serif;word-break:break-word;padding:4px;margin:0;}"
                // Force web-size text: mail HTML often carries inline
                // large font sizes that would otherwise override body.
                + "*{font-size:16px!important;line-height:1.5!important;}"
                + "h1{font-size:22px!important;}h2{font-size:20px!important;}"
                + "h3{font-size:18px!important;}"
                + "img{max-width:100%!important;height:auto!important;}"
                + "table{max-width:100%!important;}*{max-width:100%!important;}"
                + "a{color:#1565C0;}</style></head><body>"
                + fixed + "</body></html>";
        web.loadDataWithBaseURL(server + "/", wrapped, "text/html", "utf-8", null);
        return web;
    }

    private void showDetail(JSONObject mail, boolean fresh) {
        applyTheme();
        screen = "detail";
        detailMail = mail;
        Account acc = currentAccount();
        LinearLayout root = column();
        root.addView(topBar(L("邮件详情", "Message"), () -> setDrawerOpen(true), false));
        root.addView(dividerLine());

        // Compact toolbar: all actions share one row at equal width,
        // small icon + label, no horizontal scrolling.
        final Runnable[] translateAction = new Runnable[1];
        LinearLayout tools = row();
        tools.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.addView(tools);
        root.addView(dividerLine());

        java.util.function.BiConsumer<LinearLayout, Boolean> addTool = (b, first) -> {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (!first) tp.leftMargin = dp(4);
            tools.addView(b, tp);
        };
        addTool.accept(toolButton("←", L("返回", "Back"), C_TEXT,
                v -> showList(false)), true);
        if (folder == FOLDER_TRASH) {
            addTool.accept(toolButton("↩", L("恢复", "Restore"), C_PRIMARY_DARK,
                    v -> restoreMail(mail)), false);
            addTool.accept(toolButton("🗑", L("彻底删除", "Delete"), C_DANGER,
                    v -> confirm(L("彻底删除", "Delete forever"),
                            L("彻底删除这封邮件？删了就找不回来了。", "Delete forever?"),
                            L("彻底删除", "Delete"), () -> deleteMail(mail, true))), false);
        } else {
            addTool.accept(toolButton("🗑", L("删除", "Delete"), C_DANGER,
                    v -> deleteMail(mail, false)), false);
        }
        boolean starred = mail.optInt("isStar", 0) == 1;
        addTool.accept(toolButton(starred ? "★" : "☆",
                starred ? L("已星标", "Starred") : L("星标", "Star"),
                Color.parseColor("#F9A825"),
                v -> toggleStar(mail, () -> showDetail(mail, false))), false);
        addTool.accept(toolButton("↩", L("回复", "Reply"), C_PRIMARY_DARK,
                v -> showCompose(mail)), false);
        addTool.accept(toolButton("➤", L("转发", "Forward"), C_PRIMARY_DARK,
                v -> startForward(mail)), false);
        if (folder != FOLDER_TRASH) {
            addTool.accept(toolButton("📁", L("文件夹", "Folder"), C_PRIMARY_DARK,
                    v -> {
                        List<Long> one = new ArrayList<>();
                        one.add(mail.optLong("emailId", 0));
                        showMoveToFolderDialog(one, () -> showList(true));
                    }), false);
        }
        addTool.accept(toolButton("✎", L("写信", "Compose"), C_PRIMARY_DARK,
                v -> {
                    clearComposePrefill();
                    showCompose(null);
                }), false);
        LinearLayout translateTool = toolButton("译", L("翻译", "Translate"),
                Color.WHITE, v -> {
                    if (translateAction[0] != null) translateAction[0].run();
                });
        translateTool.setBackground(roundedBg(C_PRIMARY, 8));
        addTool.accept(translateTool, false);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(32));
        scroll.addView(body);

        String subject = optStr(mail, "subject");
        body.addView(text(subject.isEmpty() ? "（无主题）" : subject, 20, true, C_TEXT));

        String name = optStr(mail, "name");
        String from = optStr(mail, "sendEmail");
        body.addView(text("发件人：" + (name.isEmpty() ? from : name + " <" + from + ">"),
                14, false, C_TEXT), matchWrapMargin(10));
        String recipients = recipientText(mail);
        if (!recipients.isEmpty()) {
            body.addView(text("收件人：" + recipients, 14, false, C_TEXT), matchWrapMargin(4));
        }
        body.addView(text("时间：" + formatDetailDate(optStr(mail, "createTime")),
                14, false, C_SECONDARY), matchWrapMargin(4));
        String code = optStr(mail, "code");
        if (!code.isEmpty()) {
            body.addView(text("验证码：" + code, 20, true, C_PRIMARY_DARK), matchWrapMargin(10));
        }

        // Translation is triggered only from the toolbar "翻译" button.
        final boolean[] showingTranslation = {false};
        TextView translateLabel = (TextView) translateTool.getChildAt(1);
        if (translatedForEmailId == mail.optLong("emailId", -2)
                && !translatedBody.isEmpty()) {
            translateLabel.setText(L("看译文", "Translation"));
        }

        LinearLayout translationBox = column();
        translationBox.setBackgroundColor(C_LIGHT);
        translationBox.setPadding(dp(12), dp(10), dp(12), dp(12));
        translationBox.setVisibility(View.GONE);
        translationBox.addView(text("中文译文", 16, true, C_PRIMARY_DARK));
        TextView translatedSubjectView = text("", 16, true, C_TEXT);
        translationBox.addView(translatedSubjectView, matchWrapMargin(6));
        TextView translatedBodyView = text("", 16, false, C_TEXT);
        translatedBodyView.setLineSpacing(0, 1.5f);
        translatedBodyView.setTextIsSelectable(true);
        translationBox.addView(translatedBodyView, matchWrapMargin(8));
        body.addView(translationBox, matchWrapMargin(10));

        View divider = new View(this);
        divider.setBackgroundColor(C_BORDER);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.topMargin = dp(12);
        body.addView(divider, dividerParams);

        LinearLayout originalBox = column();
        body.addView(originalBox);

        String html = optStr(mail, "content");
        String plain = optStr(mail, "text");
        if (!html.trim().isEmpty()) {
            String server = acc == null ? "" : acc.server;
            WebView web = mailBodyWebView(html, server);
            // WRAP_CONTENT + AutoHeightWebView: height follows the real
            // content, so the outer ScrollView can scroll to the very
            // last line and the hint below never covers body text.
            originalBox.addView(web, matchWrapMargin(8));
            originalBox.addView(text("正文可以双指放大看。点里面的链接会用浏览器打开。",
                    13, false, C_SECONDARY), matchWrapMargin(4));
        } else if (!plain.trim().isEmpty()) {
            TextView tv = text(plain, 16, false, C_TEXT);
            tv.setLineSpacing(0, 1.5f);
            tv.setTextIsSelectable(true);
            originalBox.addView(tv, matchWrapMargin(10));
        } else {
            originalBox.addView(text("这封邮件没有正文。", 16, false, C_SECONDARY), matchWrapMargin(10));
        }

        JSONArray atts = mail.optJSONArray("attList");
        if (atts != null && atts.length() > 0) {
            body.addView(text("附件（" + atts.length() + " 个）", 16, true, C_TEXT),
                    matchWrapMargin(14));
            for (int i = 0; i < atts.length(); i++) {
                JSONObject att = atts.optJSONObject(i);
                if (att == null) continue;
                String fn = optStr(att, "filename");
                long size = att.optLong("size", 0);
                body.addView(text("📎 " + (fn.isEmpty() ? "附件" : fn)
                        + (size > 0 ? "（" + formatSize(size) + "）" : ""),
                        15, false, C_TEXT), matchWrapMargin(4));
            }
            body.addView(text("这一版 App 还不能下载附件，需要附件时请打开网页版邮箱。",
                    14, false, C_SECONDARY), matchWrapMargin(6));
        }

        translateAction[0] = () -> handleTranslateClick(mail, translateLabel,
                originalBox, translationBox, translatedSubjectView,
                translatedBodyView, showingTranslation);

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapWithDrawer(root);
        setContentView(drawerRoot);
    }

    private void clearComposePrefill() {
        composePrefillTo = null;
        composePrefillSubject = null;
        composePrefillContent = null;
        composeTitleOverride = null;
        composeDraftId = 0;
        composeIsForward = false;
    }

    private void startForward(JSONObject mail) {
        clearComposePrefill();
        composeIsForward = true;
        composeTitleOverride = L("转发", "Forward");
        String subj = optStr(mail, "subject");
        composePrefillSubject = subj.startsWith("Fwd:") ? subj : "Fwd: " + subj;
        String quoted = optStr(mail, "text");
        if (quoted.trim().isEmpty()) quoted = stripHtml(optStr(mail, "content"));
        if (quoted.length() > 4000) quoted = quoted.substring(0, 4000) + "…";
        composePrefillContent = "\n\n—— " + L("转发的邮件", "Forwarded message") + " ——\n"
                + L("发件人：", "From: ") + optStr(mail, "sendEmail")
                + "\n" + L("时间：", "Time: ") + formatDetailDate(optStr(mail, "createTime"))
                + "\n" + L("主题：", "Subject: ") + subj + "\n\n" + quoted;
        composeReturnToDetail = true;
        showCompose(null);
    }

    private Button barButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextColor(Color.WHITE);
        b.setBackground(roundedBg(C_PRIMARY_DARK, 10));
        b.setMinHeight(dp(46));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        return b;
    }

    // ------------------------------------------------------------------ translate

    private interface TranslateProgress {
        void onProgress(int done, int total);
    }

    private boolean googleTranslateFailed = false;
    private boolean myMemoryFailed = false;

    private void handleTranslateClick(JSONObject mail, TextView btn,
                                      LinearLayout originalBox,
                                      LinearLayout translationBox,
                                      TextView tSubjectView, TextView tBodyView,
                                      boolean[] showingTranslation) {
        long emailId = mail.optLong("emailId", -1);
        if (showingTranslation[0]) {
            showingTranslation[0] = false;
            translationBox.setVisibility(View.GONE);
            originalBox.setVisibility(View.VISIBLE);
            btn.setText(L("看译文", "Translation"));
            return;
        }
        if (translatedForEmailId == emailId && !translatedBody.isEmpty()) {
            showTranslation(btn, originalBox, translationBox,
                    tSubjectView, tBodyView, showingTranslation);
            return;
        }
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!sp.getBoolean("translate_notice_shown", false)) {
            confirm("翻译成中文",
                    "翻译会把这封邮件的文字发给谷歌翻译成中文，连不上谷歌时发给备用翻译服务。不点翻译就不会发。\n\n现在翻译吗？",
                    "翻译", () -> {
                        sp.edit().putBoolean("translate_notice_shown", true).apply();
                        startTranslation(mail, btn, originalBox, translationBox,
                                tSubjectView, tBodyView, showingTranslation);
                    });
        } else {
            startTranslation(mail, btn, originalBox, translationBox,
                    tSubjectView, tBodyView, showingTranslation);
        }
    }

    private void showTranslation(TextView btn, LinearLayout originalBox,
                                 LinearLayout translationBox,
                                 TextView tSubjectView, TextView tBodyView,
                                 boolean[] showingTranslation) {
        tSubjectView.setText(translatedSubject.isEmpty()
                ? "" : "主题：" + translatedSubject);
        tSubjectView.setVisibility(translatedSubject.isEmpty()
                ? View.GONE : View.VISIBLE);
        tBodyView.setText(translatedBody);
        translationBox.setVisibility(View.VISIBLE);
        originalBox.setVisibility(View.GONE);
        showingTranslation[0] = true;
        btn.setText(L("看原文", "Original"));
    }

    private void startTranslation(JSONObject mail, TextView btn,
                                  LinearLayout originalBox,
                                  LinearLayout translationBox,
                                  TextView tSubjectView, TextView tBodyView,
                                  boolean[] showingTranslation) {
        final long emailId = mail.optLong("emailId", -1);
        final String subject = optStr(mail, "subject");
        String bodyText = sourceBodyText(mail);
        final boolean truncated = bodyText.length() > 15000;
        if (truncated) bodyText = bodyText.substring(0, 15000);
        final String fBody = bodyText;
        btn.setEnabled(false);
        btn.setText(L("翻译中", "Working"));
        executor.execute(() -> {
            googleTranslateFailed = false;
            myMemoryFailed = false;
            String[] result = translateSubjectAndBody(subject, fBody,
                    (done, total) -> mainHandler.post(() -> {
                        if (detailMail != null
                                && detailMail.optLong("emailId", -2) == emailId) {
                            btn.setText(L("翻译中", "Working") + " " + done + "/" + total);
                        }
                    }));
            mainHandler.post(() -> {
                btn.setEnabled(true);
                if (result == null) {
                    btn.setText(L("翻译", "Translate"));
                    new AlertDialog.Builder(this)
                            .setTitle("翻译失败")
                            .setMessage("翻译失败，可能是网络问题。开代理/VPN 再试一次，或者把邮件截图发给 Muse 翻译。")
                            .setPositiveButton("知道了", null)
                            .show();
                    return;
                }
                translatedForEmailId = emailId;
                translatedSubject = result[0];
                translatedBody = result[1]
                        + (truncated ? "\n\n（邮件太长，只翻译了前面一部分）" : "");
                if (detailMail != null
                        && detailMail.optLong("emailId", -2) == emailId
                        && "detail".equals(screen)) {
                    showTranslation(btn, originalBox, translationBox,
                            tSubjectView, tBodyView, showingTranslation);
                } else {
                    btn.setText(L("看译文", "Translation"));
                }
            });
        });
    }

    private String sourceBodyText(JSONObject mail) {
        String html = optStr(mail, "content");
        String plain = optStr(mail, "text");
        String extracted = html.trim().isEmpty() ? "" : stripHtml(html);
        if (!extracted.isEmpty()
                && extracted.length() >= plain.trim().length() / 2) {
            return extracted;
        }
        return plain.trim().isEmpty() ? extracted : plain.trim();
    }

    /** Returns {translatedSubject, translatedBody} or null if both services fail. */
    private String[] translateSubjectAndBody(String subject, String body,
                                             TranslateProgress progress) {
        List<String> chunks = splitChunks(body, 1100);
        int total = chunks.size() + (subject.trim().isEmpty() ? 0 : 1);
        int done = 0;
        String tSubject = subject;
        if (!subject.trim().isEmpty()) {
            String t = translateChunk(subject.trim());
            if (t == null) return null;
            tSubject = t;
            progress.onProgress(++done, total);
        }
        StringBuilder out = new StringBuilder();
        for (String chunk : chunks) {
            String t = translateChunk(chunk);
            if (t == null) return null;
            if (out.length() > 0) out.append("\n\n");
            out.append(t);
            progress.onProgress(++done, total);
        }
        if (out.length() == 0) out.append("（这封邮件没有正文）");
        return new String[]{tSubject, out.toString()};
    }

    private boolean needsTranslation(String chunk) {
        String t = chunk.trim();
        if (t.isEmpty()) return false;
        // Pure link / email / number / code lines stay exactly as they are.
        if (t.matches("(?i)https?://\\S+") || t.matches("(?i)www\\.\\S+")) return false;
        if (t.matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) return false;
        if (t.matches("[0-9\\s\\-.:/%()+]+")) return false;
        // No Latin letters -> already Chinese (or symbols only), keep as is.
        return t.matches("(?s).*[A-Za-z].*");
    }

    private String translateChunk(String chunk) {
        if (!needsTranslation(chunk)) return chunk;
        if (!googleTranslateFailed) {
            String t = googleTranslate(chunk);
            if (t != null && !t.trim().isEmpty()) return t;
            googleTranslateFailed = true;
        }
        if (!myMemoryFailed) {
            String t = myMemoryTranslate(chunk);
            if (t != null && !t.trim().isEmpty()) return t;
            myMemoryFailed = true;
        }
        return null;
    }

    private String httpGetText(String urlText) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlText);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36");
            conn.setRequestProperty("Accept", "application/json");
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) return null;
            String text = readAll(conn.getInputStream());
            return text == null || text.trim().isEmpty() ? null : text;
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String googleTranslate(String chunk) {
        try {
            String url = "https://translate.googleapis.com/translate_a/single"
                    + "?client=gtx&sl=auto&tl=zh-CN&dt=t&q="
                    + URLEncoder.encode(chunk, "UTF-8");
            String text = httpGetText(url);
            if (text == null) return null;
            JSONArray root = new JSONArray(text);
            JSONArray parts = root.optJSONArray(0);
            if (parts == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONArray part = parts.optJSONArray(i);
                if (part != null) sb.append(part.optString(0, ""));
            }
            return sb.length() == 0 ? null : sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String myMemoryTranslate(String chunk) {
        // MyMemory free endpoint has a short length limit: send small pieces.
        List<String> pieces = splitChunks(chunk, 320);
        StringBuilder out = new StringBuilder();
        for (String piece : pieces) {
            if (!needsTranslation(piece)) {
                if (out.length() > 0) out.append("\n\n");
                out.append(piece);
                continue;
            }
            try {
                String url = "https://api.mymemory.translated.net/get?q="
                        + URLEncoder.encode(piece, "UTF-8")
                        + "&langpair=en%7Czh-CN";
                String text = httpGetText(url);
                if (text == null) return null;
                JSONObject json = new JSONObject(text);
                String status = json.optString("responseStatus", "");
                JSONObject data = json.optJSONObject("responseData");
                if (data == null) return null;
                String t = data.optString("translatedText", "");
                String up = t.toUpperCase(Locale.ROOT);
                if (t.trim().isEmpty() || up.contains("QUERY LENGTH LIMIT")
                        || up.contains("MYMEMORY WARNING")
                        || up.contains("INVALID")
                        || (!status.isEmpty() && !"200".equals(status))) {
                    return null;
                }
                if (out.length() > 0) out.append("\n\n");
                out.append(t);
            } catch (Exception e) {
                return null;
            }
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** Split into chunks of at most maxChars, keeping paragraph breaks. */
    private List<String> splitChunks(String text, int maxChars) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return chunks;
        StringBuilder cur = new StringBuilder();
        for (String para : text.split("\n+")) {
            String p = para.trim();
            if (p.isEmpty()) continue;
            for (String piece : splitLong(p, maxChars)) {
                if (cur.length() == 0) {
                    cur.append(piece);
                } else if (cur.length() + 2 + piece.length() <= maxChars) {
                    cur.append("\n\n").append(piece);
                } else {
                    chunks.add(cur.toString());
                    cur = new StringBuilder(piece);
                }
            }
        }
        if (cur.length() > 0) chunks.add(cur.toString());
        return chunks;
    }

    private List<String> splitLong(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        String rest = text;
        while (rest.length() > maxChars) {
            int cut = -1;
            String[] seps = {". ", "! ", "? ", "; ", "。", "！", "？", "；", " "};
            for (String sep : seps) {
                int idx = rest.lastIndexOf(sep, maxChars);
                if (idx > maxChars / 3) { cut = idx + sep.length(); break; }
            }
            if (cut <= 0) cut = maxChars;
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }

    private void deleteMail(JSONObject mail, boolean permanent) {
        Account acc = currentAccount();
        if (acc == null) return;
        long emailId = mail.optLong("emailId", 0);
        executor.execute(() -> {
            Resp r = api(acc, "DELETE",
                    (permanent ? "/api/email/trashDelete?emailIds=" : "/api/email/delete?emailIds=")
                            + emailId, null);
            mainHandler.post(() -> {
                if (r.ok()) {
                    removeFromList(emailId);
                    toast(permanent ? "已彻底删除" : "已移到回收站");
                    showList(false);
                    updateListStatus();
                } else {
                    toast(plainError(r, "删除失败，请再试一次。"));
                }
            });
        });
    }

    private void restoreMail(JSONObject mail) {
        Account acc = currentAccount();
        if (acc == null) return;
        long emailId = mail.optLong("emailId", 0);
        executor.execute(() -> {
            Resp r;
            try {
                JSONObject body = new JSONObject();
                JSONArray ids = new JSONArray();
                ids.put(emailId);
                body.put("emailIds", ids);
                r = api(acc, "PUT", "/api/email/restore", body);
            } catch (Exception e) {
                r = new Resp();
                r.networkError = true;
            }
            final Resp fr = r;
            mainHandler.post(() -> {
                if (fr.ok()) {
                    removeFromList(emailId);
                    toast("已恢复");
                    showList(false);
                    updateListStatus();
                } else {
                    toast(plainError(fr, "恢复失败，请再试一次。"));
                }
            });
        });
    }

    private void removeFromList(long emailId) {
        selectedIds.remove(emailId);
        for (int i = mailItems.size() - 1; i >= 0; i--) {
            if (mailItems.get(i).optLong("emailId", 0) == emailId) mailItems.remove(i);
        }
        if (mailTotal > 0) mailTotal--;
    }

    // ------------------------------------------------------------------ compose

    private void showCompose(JSONObject replyTo) {
        applyTheme();
        screen = "compose";
        if (replyTo != null) composeReturnToDetail = true;
        Account acc = currentAccount();
        if (acc == null) {
            showAccountChooser();
            return;
        }
        LinearLayout root = column();
        String composeTitle = composeTitleOverride != null ? composeTitleOverride
                : (replyTo == null ? L("写信", "Compose") : L("回复", "Reply"));
        root.addView(topBar(composeTitle, () -> setDrawerOpen(true), false));
        root.addView(dividerLine());

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(20));
        scroll.addView(body);

        body.addView(text("发件人：" + acc.email, 16, true, C_PRIMARY_DARK));

        body.addView(text("收件人", 16, true, C_TEXT), matchWrapMargin(12));
        EditText toEdit = bigEdit("对方邮箱，多个用逗号隔开",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        body.addView(toEdit, matchWrapMargin(6));

        body.addView(text("主题", 16, true, C_TEXT), matchWrapMargin(10));
        EditText subjectEdit = bigEdit("写个主题", InputType.TYPE_CLASS_TEXT);
        subjectEdit.setSingleLine(true);
        body.addView(subjectEdit, matchWrapMargin(6));

        body.addView(text("正文", 16, true, C_TEXT), matchWrapMargin(10));
        EditText contentEdit = bigEdit("在这里写内容",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        contentEdit.setGravity(Gravity.TOP | Gravity.START);
        contentEdit.setMinLines(7);
        body.addView(contentEdit, matchWrapMargin(6));

        if (replyTo == null && composePrefillTo != null) toEdit.setText(composePrefillTo);
        if (replyTo == null && composePrefillSubject != null) {
            subjectEdit.setText(composePrefillSubject);
        }
        if (replyTo == null && composePrefillContent != null) {
            contentEdit.setText(composePrefillContent);
            contentEdit.setSelection(0);
        }
        if (replyTo != null) {
            toEdit.setText(optStr(replyTo, "sendEmail"));
            String subj = optStr(replyTo, "subject");
            if (!subj.startsWith("Re:") && !subj.startsWith("回复")) subj = "Re: " + subj;
            subjectEdit.setText(subj);
            String quoted = optStr(replyTo, "text");
            if (quoted.trim().isEmpty()) quoted = stripHtml(optStr(replyTo, "content"));
            if (quoted.length() > 2000) quoted = quoted.substring(0, 2000) + "…";
            contentEdit.setText("\n\n—— 原邮件 ——\n发件人：" + optStr(replyTo, "sendEmail")
                    + "\n时间：" + formatDetailDate(optStr(replyTo, "createTime"))
                    + "\n" + quoted);
            contentEdit.setSelection(0);
        }

        TextView status = text("", 16, true, C_DANGER);
        body.addView(status, matchWrapMargin(10));

        Button draftBtn = bigButton(L("存草稿（本机）", "Save draft (on phone)"), false);
        body.addView(draftBtn, matchWrapMargin(6));
        draftBtn.setOnClickListener(v -> {
            String to = toEdit.getText().toString().trim();
            String subj = subjectEdit.getText().toString().trim();
            String content = contentEdit.getText().toString();
            if (to.isEmpty() && subj.isEmpty() && content.trim().isEmpty()) {
                status.setText(L("什么都没写，不用存草稿。", "Nothing to save."));
                return;
            }
            long id = saveDraft(acc, composeDraftId, to, subj, content);
            composeDraftId = id;
            status.setTextColor(C_PRIMARY_DARK);
            status.setText(L("已存到草稿箱（本机草稿，只在这部手机上）。",
                    "Saved as a local draft on this phone."));
        });

        Button sendBtn = bigButton(replyTo == null
                ? L("发送", "Send") : L("发送回复", "Send reply"), true);
        body.addView(sendBtn, matchWrapMargin(8));
        sendBtn.setOnClickListener(v -> {
            List<String> recipients = parseRecipients(toEdit.getText().toString());
            String subject = subjectEdit.getText().toString().trim();
            String content = contentEdit.getText().toString();
            if (recipients.isEmpty()) {
                status.setText("请填写收件人邮箱。");
                return;
            }
            for (String rcpt : recipients) {
                if (!rcpt.contains("@") || !rcpt.contains(".")) {
                    status.setText("收件人邮箱写得不对：" + rcpt);
                    return;
                }
            }
            if (subject.isEmpty()) {
                status.setText("请填写主题。");
                return;
            }
            if (content.trim().isEmpty()) {
                status.setText("正文是空的，请写点内容。");
                return;
            }
            sendBtn.setEnabled(false);
            sendBtn.setText("正在发送…");
            status.setText("");
            executor.execute(() -> {
                Resp r;
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("accountId", acc.accountId);
                    payload.put("name", acc.name.isEmpty()
                            ? acc.email.substring(0, Math.max(0, acc.email.indexOf('@')))
                            : acc.name);
                    payload.put("sendType", replyTo == null ? "" : "reply");
                    payload.put("emailId", replyTo == null ? 0 : replyTo.optLong("emailId", 0));
                    JSONArray to = new JSONArray();
                    for (String rcpt : recipients) to.put(rcpt);
                    payload.put("receiveEmail", to);
                    payload.put("ccEmail", new JSONArray());
                    payload.put("bccEmail", new JSONArray());
                    payload.put("subject", subject);
                    payload.put("text", content);
                    payload.put("content", "<div>" + escapeHtml(content)
                            .replace("\n", "<br>") + "</div>");
                    payload.put("manyType", "together");
                    payload.put("attachments", new JSONArray());
                    r = api(acc, "POST", "/api/email/send", payload);
                } catch (Exception e) {
                    r = new Resp();
                    r.networkError = true;
                }
                final Resp fr = r;
                mainHandler.post(() -> {
                    sendBtn.setEnabled(true);
                    sendBtn.setText(replyTo == null
                            ? L("发送", "Send") : L("发送回复", "Send reply"));
                    if (fr.ok()) {
                        if (composeDraftId != 0) {
                            Set<Long> done = new HashSet<>();
                            done.add(composeDraftId);
                            deleteDrafts(acc, done);
                        }
                        clearComposePrefill();
                        toast(L("发送成功", "Sent"));
                        selectedIds.clear();
                        folder = FOLDER_SENT;
                        showList(true);
                    } else if (fr.code == 401) {
                        showAddAccount(acc.server, acc.email, "登录过期了，请重新输入密码。", false);
                    } else {
                        status.setText(plainError(fr, "发送失败，请检查后再试。"));
                    }
                });
            });
        });

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapWithDrawer(root);
        setContentView(drawerRoot);
    }

    private List<String> parseRecipients(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[,，;；\\s]+")) {
            String p = part.trim();
            if (!p.isEmpty() && !out.contains(p)) out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------------ admin (管理员)

    private TextView adminStatus;

    private boolean requireAdmin() {
        Account acc = currentAccount();
        if (acc == null) { showAccountChooser(); return false; }
        if (!isAdminCached(acc)) {
            toast(L("这个账号不是管理员，没有管理功能。",
                    "This account is not an admin."));
            showList(false);
            return false;
        }
        return true;
    }

    /** Admin page scaffold: top bar + drawer + scrolling content. */
    private LinearLayout adminPage(String title, String scr) {
        applyTheme();
        screen = scr;
        LinearLayout root = column();
        root.addView(topBar(title, () -> setDrawerOpen(true), false));
        root.addView(dividerLine());
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = column();
        content.setPadding(dp(14), dp(10), dp(14), dp(28));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapWithDrawer(root);
        setContentView(drawerRoot);
        return content;
    }

    private void adminApi(String method, String path, JSONObject body,
                          java.util.function.Consumer<Resp> cb) {
        Account acc = currentAccount();
        if (acc == null) return;
        executor.execute(() -> {
            Resp r = api(acc, method, path, body);
            mainHandler.post(() -> cb.accept(r));
        });
    }

    private String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); }
        catch (Exception e) { return ""; }
    }

    private LinearLayout adminCard() {
        LinearLayout c = column();
        GradientDrawable d = roundedBg(C_LIGHT, 10);
        d.setStroke(dp(1), C_BORDER);
        c.setBackground(d);
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        return c;
    }

    private Button smallBtn(String label, boolean primary, boolean danger) {
        Button b = bigButton(label, primary);
        b.setTextSize(15);
        b.setMinHeight(dp(44));
        if (danger) {
            b.setTextColor(Color.WHITE);
            b.setBackground(roundedBg(C_DANGER, 10));
        }
        return b;
    }

    /** Buttons in rows of up to 3, wrapping to the next row. */
    private void addBtnRows(LinearLayout parent, Button... btns) {
        LinearLayout row = null;
        for (int i = 0; i < btns.length; i++) {
            if (i % 3 == 0) {
                row = row();
                parent.addView(row, matchWrapMargin(i == 0 ? 8 : 6));
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 3 > 0) p.leftMargin = dp(6);
            row.addView(btns[i], p);
        }
    }

    private TextView kvText(String label, String value) {
        TextView t = text(label + "：" + value, 14, false, C_TEXT);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private EditText formEdit(LinearLayout parent, String label, String value,
                              String hint, boolean password, boolean multiline) {
        parent.addView(text(label, 16, true, C_TEXT), matchWrapMargin(12));
        EditText e = bigEdit(hint, password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT);
        e.setText(value == null ? "" : value);
        e.setTextSize(16);
        if (multiline) {
            e.setSingleLine(false);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setSingleLine(true);
            if (password) applyPasswordVisibility(e, false);
        }
        parent.addView(e, matchWrapMargin(4));
        return e;
    }

    private CheckBox formCheck(LinearLayout parent, String label, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setTextSize(16);
        c.setTextColor(C_TEXT);
        c.setChecked(checked);
        c.setMinHeight(dp(48));
        parent.addView(c, matchWrapMargin(4));
        return c;
    }

    /** Tap-to-cycle choice button; holder[0] holds the selected index. */
    private Button formChoice(LinearLayout parent, String label, String[] options,
                              int selected, int[] holder) {
        holder[0] = Math.max(0, Math.min(selected, options.length - 1));
        Button b = bigButton(label + "：" + options[holder[0]] + "  ▾", false);
        b.setTextSize(16);
        b.setOnClickListener(v -> {
            holder[0] = (holder[0] + 1) % options.length;
            b.setText(label + "：" + options[holder[0]] + "  ▾");
        });
        parent.addView(b, matchWrapMargin(10));
        return b;
    }

    private void formDialog(String title, LinearLayout form, String okLabel,
                            java.util.function.Consumer<AlertDialog> onOk) {
        ScrollView scroll = new ScrollView(this);
        form.setPadding(dp(20), dp(6), dp(20), dp(12));
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(okLabel, null)
                .setNegativeButton(L("取消", "Cancel"), null)
                .create();
        dialog.setOnShowListener(x -> {
            Button b = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (b != null) b.setOnClickListener(v -> onOk.accept(dialog));
        });
        dialog.show();
    }

    private void choiceDialog(String title, String[] labels,
                              java.util.function.IntConsumer cb) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(labels, (d, which) -> cb.accept(which))
                .show();
    }

    private int parseIntOr(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); }
        catch (Exception ex) { return def; }
    }

    private JSONArray toJsonArray(List<String> items) {
        JSONArray arr = new JSONArray();
        for (String s : items) arr.put(s);
        return arr;
    }

    private List<String> splitCsv(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[,，\\s]+")) {
            String p = part.trim();
            if (!p.isEmpty() && !out.contains(p)) out.add(p);
        }
        return out;
    }

    private void adminToastFail(Resp r, String fallback) {
        toast(plainError(r, fallback));
    }

    // ------------------------------------------------------------- 分析页

    private void showAdminAnalysis() {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("分析页", "Analytics"), "adminAnalysis");
        adminStatus = text(L("正在读取统计…", "Loading…"), 16, false, C_SECONDARY);
        content.addView(adminStatus);
        LinearLayout holder = column();
        content.addView(holder);
        String tz = TimeZone.getDefault().getID();
        adminApi("GET", "/api/analysis/echarts?timeZone=" + enc(tz), null, r -> {
            if (!"adminAnalysis".equals(screen)) return;
            if (!r.ok() || !(r.data instanceof JSONObject)) {
                adminStatus.setText(plainError(r, L("统计读取失败，请检查网络后再试。",
                        "Failed to load analytics.")));
                return;
            }
            adminStatus.setText("");
            JSONObject data = (JSONObject) r.data;
            JSONObject n = data.optJSONObject("numberCount");
            if (n == null) n = new JSONObject();
            addStatCard(holder, L("用户", "Users"),
                    L("正常 ", "Active ") + n.optLong("normalUserTotal", 0)
                            + L(" 人，共 ", " of ") + n.optLong("userTotal", 0)
                            + L(" 人（已删除 ", " (deleted ")
                            + n.optLong("delUserTotal", 0) + "）");
            addStatCard(holder, L("邮箱账号", "Mailboxes"),
                    L("正常 ", "Active ") + n.optLong("normalAccountTotal", 0)
                            + L(" 个，共 ", " of ") + n.optLong("accountTotal", 0)
                            + L(" 个（已删除 ", " (deleted ")
                            + n.optLong("delAccountTotal", 0) + "）");
            addStatCard(holder, L("收到的邮件", "Received"),
                    n.optLong("normalReceiveTotal", 0) + L(" 封（已删除 ", " (deleted ")
                            + n.optLong("delReceiveTotal", 0) + "）");
            addStatCard(holder, L("发出的邮件", "Sent"),
                    n.optLong("normalSendTotal", 0) + L(" 封（已删除 ", " (deleted ")
                            + n.optLong("delSendTotal", 0) + "）");
            addStatCard(holder, L("今天发出的邮件", "Sent today"),
                    data.optLong("daySendTotal", 0) + L(" 封", ""));
            JSONObject emailDay = data.optJSONObject("emailDayCount");
            if (emailDay != null) {
                addDayCard(holder, L("最近收信（按天）", "Received by day"),
                        emailDay.optJSONArray("receiveDayCount"));
                addDayCard(holder, L("最近发信（按天）", "Sent by day"),
                        emailDay.optJSONArray("sendDayCount"));
            }
            addDayCard(holder, L("最近新用户（按天）", "New users by day"),
                    data.optJSONArray("userDayCount"));
            JSONObject ratio = data.optJSONObject("receiveRatio");
            JSONArray names = ratio == null ? null : ratio.optJSONArray("nameRatio");
            if (names != null && names.length() > 0) {
                LinearLayout card = adminCard();
                card.addView(text(L("来信最多的发件人", "Top senders"), 18, true, C_TEXT));
                for (int i = 0; i < names.length(); i++) {
                    JSONObject o = names.optJSONObject(i);
                    if (o == null) continue;
                    card.addView(kvText(optStr(o, "name"),
                            o.optLong("total", 0) + L(" 封", "")));
                }
                holder.addView(card, matchWrapMargin(10));
            }
        });
    }

    private void addStatCard(LinearLayout parent, String label, String value) {
        LinearLayout card = adminCard();
        card.addView(text(label, 16, true, C_SECONDARY));
        card.addView(text(value, 22, true, C_TEXT), matchWrapMargin(2));
        parent.addView(card, matchWrapMargin(10));
    }

    private void addDayCard(LinearLayout parent, String label, JSONArray days) {
        if (days == null || days.length() == 0) return;
        LinearLayout card = adminCard();
        card.addView(text(label, 18, true, C_TEXT));
        long max = 1;
        for (int i = 0; i < days.length(); i++) {
            JSONObject o = days.optJSONObject(i);
            if (o != null) max = Math.max(max, o.optLong("total", 0));
        }
        for (int i = 0; i < days.length(); i++) {
            JSONObject o = days.optJSONObject(i);
            if (o == null) continue;
            long total = o.optLong("total", 0);
            int bars = (int) Math.round(total * 16.0 / max);
            StringBuilder bar = new StringBuilder();
            for (int k = 0; k < bars; k++) bar.append("█");
            TextView t = text(optStr(o, "date") + "  " + bar + " " + total,
                    14, false, C_TEXT);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(t, matchWrapMargin(2));
        }
        parent.addView(card, matchWrapMargin(10));
    }

    // ------------------------------------------------------------- 用户列表

    private int adminUserPage = 1;
    private String adminUserSearch = "";
    private boolean adminUserHasMore = false;
    private final java.util.Map<Long, String> adminRoleNames = new java.util.HashMap<>();
    private final List<JSONObject> adminRoleOptions = new ArrayList<>();

    private void showAdminUsers(boolean reset) {
        if (!requireAdmin()) return;
        if (reset) { adminUserPage = 1; }
        LinearLayout content = adminPage(L("用户列表", "Users"), "adminUsers");
        LinearLayout searchRow = row();
        EditText searchEdit = bigEdit(L("按邮箱开头搜用户", "Search by email prefix"),
                InputType.TYPE_CLASS_TEXT);
        searchEdit.setSingleLine(true);
        searchEdit.setText(adminUserSearch);
        searchEdit.setTextSize(16);
        searchRow.addView(searchEdit, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchBtn = smallBtn(L("搜索", "Search"), false, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(8);
        searchBtn.setOnClickListener(v -> {
            adminUserSearch = searchEdit.getText().toString().trim();
            showAdminUsers(true);
        });
        searchRow.addView(searchBtn, sp);
        content.addView(searchRow);
        Button addBtn = bigButton("＋ " + L("添加用户", "Add user"), true);
        addBtn.setOnClickListener(v -> showAddUserDialog());
        content.addView(addBtn, matchWrapMargin(10));
        adminStatus = text(L("正在读取用户…", "Loading users…"), 16, false, C_SECONDARY);
        content.addView(adminStatus, matchWrapMargin(10));
        LinearLayout holder = column();
        content.addView(holder);
        Button moreBtn = bigButton(L("加载更多用户", "Load more users"), false);
        moreBtn.setVisibility(View.GONE);
        content.addView(moreBtn, matchWrapMargin(10));
        moreBtn.setOnClickListener(v -> {
            adminUserPage++;
            loadAdminUsers(holder, moreBtn, true);
        });
        // Role names first (for labels + add/change-role), then the user list.
        adminApi("GET", "/api/role/selectUse", null, r -> {
            if (r.ok() && r.data instanceof JSONArray) {
                adminRoleNames.clear();
                adminRoleOptions.clear();
                JSONArray arr = (JSONArray) r.data;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    adminRoleOptions.add(o);
                    adminRoleNames.put(o.optLong("roleId", 0), optStr(o, "name"));
                }
            }
            if ("adminUsers".equals(screen)) loadAdminUsers(holder, moreBtn, false);
        });
    }

    private void loadAdminUsers(LinearLayout holder, Button moreBtn, boolean append) {
        String path = "/api/user/list?num=" + adminUserPage + "&size=50&status=-1"
                + (adminUserSearch.isEmpty() ? "" : "&email=" + enc(adminUserSearch));
        adminApi("GET", path, null, r -> {
            if (!"adminUsers".equals(screen)) return;
            if (!r.ok() || !(r.data instanceof JSONObject)) {
                adminStatus.setText(plainError(r, L("用户列表读取失败，请检查网络后再试。",
                        "Failed to load users.")));
                return;
            }
            JSONObject data = (JSONObject) r.data;
            JSONArray list = data.optJSONArray("list");
            long total = data.optLong("total", 0);
            if (!append) holder.removeAllViews();
            int shown = 0;
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject u = list.optJSONObject(i);
                    if (u == null) continue;
                    holder.addView(adminUserCard(u), matchWrapMargin(10));
                    shown++;
                }
            }
            adminUserHasMore = adminUserPage * 50L < total;
            moreBtn.setVisibility(adminUserHasMore ? View.VISIBLE : View.GONE);
            adminStatus.setText(L("共 ", "") + total + L(" 个用户", " users")
                    + (shown == 0 && !append ? L("，没有找到。", ", none found.") : ""));
        });
    }

    private LinearLayout adminUserCard(JSONObject u) {
        long userId = u.optLong("userId", 0);
        String email = optStr(u, "email");
        long type = u.optLong("type", -1);
        boolean isAdminUser = type == 0;
        boolean deleted = u.optInt("isDel", 0) == 1;
        boolean banned = u.optInt("status", 0) == 1;
        String roleName = isAdminUser ? L("管理员", "Admin")
                : adminRoleNames.containsKey(type) ? adminRoleNames.get(type)
                : L("角色 ", "Role ") + type;
        LinearLayout card = adminCard();
        TextView title = text(email, 18, true, C_TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title);
        String state = deleted ? L("已删除", "Deleted")
                : banned ? L("已禁用", "Banned") : L("正常", "Active");
        card.addView(kvText(L("角色", "Role"), roleName + " · " + state));
        card.addView(kvText(L("收信/发信", "Received/Sent"),
                u.optLong("receiveEmailCount", 0) + " / "
                        + u.optLong("sendEmailCount", 0)
                        + L(" 封，邮箱 ", ", mailboxes ")
                        + u.optLong("accountCount", 0) + L(" 个", "")));
        JSONObject sendAction = u.optJSONObject("sendAction");
        String quota = "";
        if (sendAction != null && sendAction.optBoolean("hasPerm", false)) {
            long sc = sendAction.optLong("sendCount", 0);
            quota = sc <= 0 ? L("无限制", "unlimited")
                    : sc + ("day".equals(optStr(sendAction, "sendType"))
                            ? L(" 封/天", "/day") : L(" 封", ""));
        } else {
            quota = L("不能发信", "cannot send");
        }
        card.addView(kvText(L("发送额度", "Send quota"),
                quota + L("，已发送计数 ", ", sent count ") + optStr(u, "sendCount")));
        String created = optStr(u, "createTime");
        if (!created.isEmpty()) {
            card.addView(kvText(L("注册时间", "Created"), formatDetailDate(created)));
        }
        String active = optStr(u, "activeTime");
        if (!active.isEmpty()) {
            card.addView(kvText(L("最近活跃", "Last active"), formatDetailDate(active)));
        }
        if (isAdminUser) {
            card.addView(text(L("这是管理员账号，不能在这里禁用或删除。",
                    "Admin account; cannot ban or delete here."),
                    15, false, C_SECONDARY), matchWrapMargin(6));
            return card;
        }
        if (deleted) {
            Button restoreBtn = smallBtn(L("恢复用户", "Restore"), true, false);
            restoreBtn.setOnClickListener(v -> confirm(
                    L("恢复用户", "Restore user"),
                    L("恢复 " + email + "？他的邮箱和邮件也会一起恢复。",
                            "Restore " + email + " with mailboxes and mail?"),
                    L("恢复", "Restore"), () -> {
                        try {
                            JSONObject body = new JSONObject();
                            body.put("userId", userId);
                            body.put("type", 1);
                            adminApi("PUT", "/api/user/restore", body, r -> {
                                if (r.ok()) { toast(L("已恢复", "Restored")); showAdminUsers(true); }
                                else adminToastFail(r, L("恢复失败", "Restore failed"));
                            });
                        } catch (Exception ignored) {}
                    }));
            Button delBtn = smallBtn(L("彻底删除", "Delete forever"), false, true);
            delBtn.setOnClickListener(v -> confirmDeleteUser(userId, email));
            addBtnRows(card, restoreBtn, delBtn);
            return card;
        }
        Button banBtn = smallBtn(banned ? L("启用", "Enable") : L("禁用", "Ban"),
                false, !banned);
        banBtn.setOnClickListener(v -> confirm(
                banned ? L("启用用户", "Enable user") : L("禁用用户", "Ban user"),
                banned ? L("启用 " + email + "？他可以重新登录。",
                                "Enable " + email + "?")
                        : L("禁用 " + email + "？他会被踢下线，不能再登录。",
                                "Ban " + email + "? They will be signed out."),
                banned ? L("启用", "Enable") : L("禁用", "Ban"), () -> {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("userId", userId);
                        body.put("status", banned ? 0 : 1);
                        adminApi("PUT", "/api/user/setStatus", body, r -> {
                            if (r.ok()) {
                                toast(banned ? L("已启用", "Enabled") : L("已禁用", "Banned"));
                                showAdminUsers(true);
                            } else adminToastFail(r, L("操作失败", "Failed"));
                        });
                    } catch (Exception ignored) {}
                }));
        Button roleBtn = smallBtn(L("改角色", "Change role"), false, false);
        roleBtn.setOnClickListener(v -> showChangeRoleDialog(userId, email));
        Button pwdBtn = smallBtn(L("改密码", "Reset password"), false, false);
        pwdBtn.setOnClickListener(v -> showSetUserPasswordDialog(userId, email));
        Button resetBtn = smallBtn(L("重置发送次数", "Reset sent count"), false, false);
        resetBtn.setOnClickListener(v -> confirm(
                L("重置发送次数", "Reset sent count"),
                L("把 " + email + " 的已发送计数清零？",
                        "Reset sent count for " + email + "?"),
                L("重置", "Reset"), () -> {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("userId", userId);
                        adminApi("PUT", "/api/user/resetSendCount", body, r -> {
                            if (r.ok()) { toast(L("已重置", "Reset")); showAdminUsers(true); }
                            else adminToastFail(r, L("重置失败", "Reset failed"));
                        });
                    } catch (Exception ignored) {}
                }));
        Button delBtn = smallBtn(L("删除用户", "Delete user"), false, true);
        delBtn.setOnClickListener(v -> confirmDeleteUser(userId, email));
        addBtnRows(card, banBtn, roleBtn, pwdBtn, resetBtn, delBtn);
        return card;
    }

    private void confirmDeleteUser(long userId, String email) {
        confirm(L("彻底删除用户", "Delete user forever"),
                L("彻底删除 " + email + "？他的邮箱、所有邮件都会一起删掉，找不回来！",
                        "Delete " + email + " forever? Mailboxes and all mail will be gone!"),
                L("彻底删除", "Delete forever"), () ->
                        adminApi("DELETE", "/api/user/delete?userIds=" + userId, null, r -> {
                            if (r.ok()) { toast(L("已删除", "Deleted")); showAdminUsers(true); }
                            else adminToastFail(r, L("删除失败", "Delete failed"));
                        }));
    }

    private void showChangeRoleDialog(long userId, String email) {
        if (adminRoleOptions.isEmpty()) {
            toast(L("角色列表还没读到，请稍后再试。", "Roles not loaded yet."));
            return;
        }
        String[] labels = new String[adminRoleOptions.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = optStr(adminRoleOptions.get(i), "name");
        }
        choiceDialog(L("给 " + email + " 选角色", "Role for " + email), labels, which -> {
            JSONObject role = adminRoleOptions.get(which);
            long roleId = role.optLong("roleId", 0);
            confirm(L("改角色", "Change role"),
                    L("把 " + email + " 的角色改成「" + labels[which] + "」？发送额度等权限会跟着变。",
                            "Change " + email + " to role " + labels[which] + "?"),
                    L("改角色", "Change"), () -> {
                        try {
                            JSONObject body = new JSONObject();
                            body.put("userId", userId);
                            body.put("type", roleId);
                            adminApi("PUT", "/api/user/setType", body, r -> {
                                if (r.ok()) { toast(L("角色已改", "Role changed")); showAdminUsers(true); }
                                else adminToastFail(r, L("改角色失败", "Failed"));
                            });
                        } catch (Exception ignored) {}
                    });
        });
    }

    private void showSetUserPasswordDialog(long userId, String email) {
        LinearLayout form = column();
        EditText pwd = formEdit(form, L("新密码（至少 6 位）", "New password (6+ chars)"),
                "", "", true, false);
        EditText pwd2 = formEdit(form, L("再输一次新密码", "Repeat new password"),
                "", "", true, false);
        formDialog(L("改 " + email + " 的密码", "Password for " + email), form,
                L("改密码", "Set password"), dialog -> {
                    String p1 = pwd.getText().toString();
                    if (p1.length() < 6) {
                        toast(L("密码至少 6 位。", "Password needs 6+ characters."));
                        return;
                    }
                    if (!p1.equals(pwd2.getText().toString())) {
                        toast(L("两次密码不一样，请检查。", "Passwords do not match."));
                        return;
                    }
                    confirm(L("确认改密码", "Confirm"),
                            L("改掉 " + email + " 的密码？他会被踢下线，要用新密码登录。",
                                    "Reset password for " + email + "?"),
                            L("改密码", "Set password"), () -> {
                                try {
                                    JSONObject body = new JSONObject();
                                    body.put("userId", userId);
                                    body.put("password", p1);
                                    adminApi("PUT", "/api/user/setPwd", body, r -> {
                                        if (r.ok()) {
                                            dialog.dismiss();
                                            toast(L("密码已改", "Password changed"));
                                        } else adminToastFail(r, L("改密码失败", "Failed"));
                                    });
                                } catch (Exception ignored) {}
                            });
                });
    }

    private void showAddUserDialog() {
        LinearLayout form = column();
        form.addView(text(L("邮箱域名必须是本站域名。添加后把邮箱和密码告诉对方，他就能登录。",
                "Email domain must be this site's domain."),
                15, false, C_SECONDARY), matchWrapMargin(6));
        EditText emailEdit = formEdit(form, L("邮箱", "Email"), "",
                "name@example.com", false, false);
        EditText pwd = formEdit(form, L("密码（至少 6 位）", "Password (6+ chars)"),
                "", "", true, false);
        int[] roleSel = {0};
        if (!adminRoleOptions.isEmpty()) {
            String[] labels = new String[adminRoleOptions.size()];
            int def = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] = optStr(adminRoleOptions.get(i), "name");
                if (adminRoleOptions.get(i).optInt("isDefault", 0) == 1) def = i;
            }
            formChoice(form, L("角色", "Role"), labels, def, roleSel);
        }
        formDialog(L("添加用户", "Add user"), form, L("添加", "Add"), dialog -> {
            String email = emailEdit.getText().toString().trim();
            String p1 = pwd.getText().toString();
            if (!email.contains("@")) {
                toast(L("邮箱写得不对，请检查。", "Check the email address."));
                return;
            }
            if (p1.length() < 6) {
                toast(L("密码至少 6 位。", "Password needs 6+ characters."));
                return;
            }
            try {
                JSONObject body = new JSONObject();
                body.put("email", email);
                body.put("password", p1);
                if (!adminRoleOptions.isEmpty()) {
                    body.put("type", adminRoleOptions.get(
                            Math.min(roleSel[0], adminRoleOptions.size() - 1))
                            .optLong("roleId", 0));
                }
                adminApi("POST", "/api/user/add", body, r -> {
                    if (r.ok()) {
                        dialog.dismiss();
                        toast(L("用户已添加：" + email, "User added: " + email));
                        showAdminUsers(true);
                    } else adminToastFail(r, L("添加用户失败", "Add failed"));
                });
            } catch (Exception ignored) {}
        });
    }


    // ------------------------------------------------------------- 全部邮件

    private static final String[] ALL_MAIL_TYPES = {"all", "receive", "send", "delete", "noone"};
    private static final String[] ALL_MAIL_SEARCH_TYPES =
            {"subject", "sender", "senderAddress", "user", "account"};
    private int adminMailTypeSel = 0;
    private int adminMailSearchTypeSel = 0;
    private String adminMailSearch = "";
    private final List<JSONObject> adminMailItems = new ArrayList<>();
    private final Set<Long> adminMailSelected = new HashSet<>();
    private long adminMailTotal = -1;
    private boolean adminMailHasMore = false;

    private String[] allMailTypeLabels() {
        return new String[]{L("全部", "All"), L("收件", "Received"), L("发件", "Sent"),
                L("已删除", "Deleted"), L("无人收件", "No recipient")};
    }

    private String[] allMailSearchLabels() {
        return new String[]{L("主题", "Subject"), L("发件人名字", "Sender name"),
                L("发件地址", "Sender address"), L("用户邮箱", "User email"),
                L("邮箱地址", "Mailbox address")};
    }

    private void showAdminAllMail(boolean reload) {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("全部邮件", "All mail"), "adminAllMail");
        int[] typeSel = {adminMailTypeSel};
        formChoice(content, L("类型", "Type"), allMailTypeLabels(), typeSel[0], typeSel);
        int[] searchTypeSel = {adminMailSearchTypeSel};
        formChoice(content, L("按什么搜", "Search by"), allMailSearchLabels(),
                searchTypeSel[0], searchTypeSel);
        LinearLayout searchRow = row();
        EditText searchEdit = bigEdit(L("搜索内容（可空）", "Search text (optional)"),
                InputType.TYPE_CLASS_TEXT);
        searchEdit.setSingleLine(true);
        searchEdit.setText(adminMailSearch);
        searchEdit.setTextSize(16);
        searchRow.addView(searchEdit, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchBtn = smallBtn(L("搜索", "Search"), true, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(8);
        searchBtn.setOnClickListener(v -> {
            adminMailTypeSel = typeSel[0];
            adminMailSearchTypeSel = searchTypeSel[0];
            adminMailSearch = searchEdit.getText().toString().trim();
            adminMailSelected.clear();
            showAdminAllMail(true);
        });
        searchRow.addView(searchBtn, sp);
        content.addView(searchRow, matchWrapMargin(10));
        adminStatus = text("", 16, false, C_SECONDARY);
        content.addView(adminStatus, matchWrapMargin(10));
        Button batchDelBtn = smallBtn(L("彻底删除勾选的邮件", "Delete selected forever"),
                false, true);
        batchDelBtn.setOnClickListener(v -> {
            if (adminMailSelected.isEmpty()) {
                toast(L("先勾选要删除的邮件。", "Select mail first."));
                return;
            }
            confirm(L("彻底删除邮件", "Delete forever"),
                    L("彻底删除勾选的 " + adminMailSelected.size()
                                    + " 封邮件？删掉找不回来！",
                            "Delete " + adminMailSelected.size() + " selected mail forever?"),
                    L("彻底删除", "Delete forever"), () -> {
                        StringBuilder ids = new StringBuilder();
                        for (Long id : adminMailSelected) {
                            if (ids.length() > 0) ids.append(",");
                            ids.append(id);
                        }
                        adminApi("DELETE", "/api/allEmail/delete?emailIds=" + ids, null, r -> {
                            if (r.ok()) {
                                toast(L("已彻底删除", "Deleted"));
                                adminMailSelected.clear();
                                showAdminAllMail(true);
                            } else adminToastFail(r, L("删除失败", "Delete failed"));
                        });
                    });
        });
        content.addView(batchDelBtn, matchWrapMargin(6));
        LinearLayout holder = column();
        content.addView(holder);
        Button moreBtn = bigButton(L("加载更多邮件", "Load more mail"), false);
        moreBtn.setVisibility(View.GONE);
        content.addView(moreBtn, matchWrapMargin(10));
        moreBtn.setOnClickListener(v -> loadAdminAllMail(holder, moreBtn, true));
        if (reload) {
            adminStatus.setText(L("正在读取全部邮件…", "Loading all mail…"));
            loadAdminAllMail(holder, moreBtn, false);
        } else {
            renderAdminMailItems(holder);
            moreBtn.setVisibility(adminMailHasMore ? View.VISIBLE : View.GONE);
            adminStatus.setText(adminMailTotal >= 0
                    ? L("共 ", "") + adminMailTotal + L(" 封", " mail") : "");
        }
    }

    private void loadAdminAllMail(LinearLayout holder, Button moreBtn, boolean append) {
        long cursor = 0;
        if (append && !adminMailItems.isEmpty()) {
            cursor = adminMailItems.get(adminMailItems.size() - 1).optLong("emailId", 0);
        }
        StringBuilder path = new StringBuilder("/api/allEmail/list?size=30&type=")
                .append(ALL_MAIL_TYPES[adminMailTypeSel]);
        if (cursor > 0) path.append("&emailId=").append(cursor);
        if (!adminMailSearch.isEmpty()) {
            path.append("&text=").append(enc(adminMailSearch))
                    .append("&searchType=").append(ALL_MAIL_SEARCH_TYPES[adminMailSearchTypeSel]);
        }
        adminApi("GET", path.toString(), null, r -> {
            if (!"adminAllMail".equals(screen)) return;
            if (!r.ok() || !(r.data instanceof JSONObject)) {
                adminStatus.setText(plainError(r, L("全部邮件读取失败，请检查网络后再试。",
                        "Failed to load all mail.")));
                return;
            }
            JSONObject data = (JSONObject) r.data;
            JSONArray list = data.optJSONArray("list");
            if (!append) {
                adminMailItems.clear();
                adminMailTotal = data.optLong("total", -1);
            }
            int added = 0;
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject o = list.optJSONObject(i);
                    if (o != null) { adminMailItems.add(o); added++; }
                }
            }
            adminMailHasMore = added >= 30;
            renderAdminMailItems(holder);
            moreBtn.setVisibility(adminMailHasMore ? View.VISIBLE : View.GONE);
            adminStatus.setText((adminMailTotal >= 0
                    ? L("共 ", "") + adminMailTotal + L(" 封，", " mail, ") : "")
                    + L("已显示 ", "showing ") + adminMailItems.size() + L(" 封", ""));
        });
    }

    private void renderAdminMailItems(LinearLayout holder) {
        holder.removeAllViews();
        if (adminMailItems.isEmpty()) {
            holder.addView(text(L("没有邮件。", "No mail."), 16, false, C_SECONDARY),
                    matchWrapMargin(10));
            return;
        }
        for (JSONObject item : adminMailItems) {
            holder.addView(adminMailCard(item), matchWrapMargin(10));
        }
    }

    private LinearLayout adminMailCard(JSONObject item) {
        long emailId = item.optLong("emailId", 0);
        LinearLayout card = adminCard();
        LinearLayout head = row();
        CheckBox check = new CheckBox(this);
        check.setChecked(adminMailSelected.contains(emailId));
        check.setOnCheckedChangeListener((b, checked) -> {
            if (checked) adminMailSelected.add(emailId);
            else adminMailSelected.remove(emailId);
        });
        head.addView(check);
        String subject = optStr(item, "subject");
        TextView title = text(subject.isEmpty() ? L("（无主题）", "(no subject)") : subject,
                16, true, C_TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);
        String from = firstNonEmpty(optStr(item, "name"), optStr(item, "sendEmail"));
        card.addView(kvText(L("发件", "From"),
                from + (optStr(item, "sendEmail").isEmpty() ? ""
                        : " <" + optStr(item, "sendEmail") + ">")));
        card.addView(kvText(L("收件", "To"), optStr(item, "toEmail")));
        String userEmail = optStr(item, "userEmail");
        if (!userEmail.isEmpty()) card.addView(kvText(L("所属用户", "User"), userEmail));
        int type = item.optInt("type", 0);
        int isDel = item.optInt("isDel", 0);
        String badge = (type == 1 ? L("发件", "Sent") : L("收件", "Received"))
                + (isDel == 1 ? " · " + L("已删除", "Deleted")
                        : isDel == 2 ? " · " + L("回收站", "Trash") : "")
                + (item.optInt("status", 0) == 7 ? " · " + L("无人收件", "No recipient") : "");
        card.addView(kvText(L("类型", "Type"),
                badge + " · " + formatDetailDate(optStr(item, "createTime"))));
        String summary = optStr(item, "summary");
        if (!summary.isEmpty()) {
            TextView s = text(summary, 13, false, C_SECONDARY);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(s, matchWrapMargin(4));
        }
        Button openBtn = smallBtn(L("打开看详情", "Open"), true, false);
        openBtn.setOnClickListener(v -> showAdminMailDetail(emailId));
        Button delBtn = smallBtn(L("彻底删除", "Delete forever"), false, true);
        delBtn.setOnClickListener(v -> confirmDeleteAdminMail(emailId, true));
        addBtnRows(card, openBtn, delBtn);
        card.setOnClickListener(v -> showAdminMailDetail(emailId));
        return card;
    }

    private void confirmDeleteAdminMail(long emailId, boolean backToList) {
        confirm(L("彻底删除邮件", "Delete forever"),
                L("彻底删除这封邮件？删掉找不回来！", "Delete this mail forever?"),
                L("彻底删除", "Delete forever"), () ->
                        adminApi("DELETE", "/api/allEmail/delete?emailIds=" + emailId, null, r -> {
                            if (r.ok()) {
                                toast(L("已彻底删除", "Deleted"));
                                adminMailSelected.remove(emailId);
                                showAdminAllMail(true);
                            } else adminToastFail(r, L("删除失败", "Delete failed"));
                        }));
    }

    private void showAdminMailDetail(long emailId) {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("邮件详情（管理）", "Mail detail (admin)"),
                "adminMailDetail");
        adminStatus = text(L("正在读取邮件…", "Loading mail…"), 16, false, C_SECONDARY);
        content.addView(adminStatus);
        LinearLayout holder = column();
        content.addView(holder);
        adminApi("GET", "/api/allEmail/message?emailId=" + emailId, null, r -> {
            if (!"adminMailDetail".equals(screen)) return;
            if (!r.ok() || !(r.data instanceof JSONObject)) {
                adminStatus.setText(plainError(r, L("邮件读取失败，请检查网络后再试。",
                        "Failed to load mail.")));
                return;
            }
            adminStatus.setText("");
            JSONObject mail = (JSONObject) r.data;
            String subject = optStr(mail, "subject");
            holder.addView(text(subject.isEmpty() ? L("（无主题）", "(no subject)") : subject,
                    20, true, C_TEXT));
            holder.addView(kvText(L("发件人", "From"),
                    firstNonEmpty(optStr(mail, "name"), "")
                            + " <" + optStr(mail, "sendEmail") + ">"), matchWrapMargin(8));
            holder.addView(kvText(L("收件人", "To"), recipientText(mail)));
            holder.addView(kvText(L("时间", "Time"),
                    formatDetailDate(optStr(mail, "createTime"))));
            holder.addView(dividerLine(), matchWrapMargin(10));
            String adminHtml = optStr(mail, "content");
            String body = optStr(mail, "text");
            if (!adminHtml.trim().isEmpty()) {
                Account adminAcc = currentAccount();
                holder.addView(mailBodyWebView(adminHtml,
                        adminAcc == null ? "" : adminAcc.server), matchWrapMargin(10));
                holder.addView(text(L("正文可以双指放大看。点里面的链接会用浏览器打开。",
                        "Pinch to zoom. Links open in the browser."),
                        14, false, C_SECONDARY), matchWrapMargin(4));
            } else {
                TextView bodyView = text(body.isEmpty()
                        ? L("（没有正文）", "(no body)") : body, 16, false, C_TEXT);
                bodyView.setLineSpacing(0, 1.5f);
                bodyView.setTextIsSelectable(true);
                holder.addView(bodyView, matchWrapMargin(10));
            }
            JSONArray atts = mail.optJSONArray("attList");
            if (atts != null && atts.length() > 0) {
                holder.addView(text(L("附件（App 里不能下载）", "Attachments"),
                        16, true, C_TEXT), matchWrapMargin(14));
                for (int i = 0; i < atts.length(); i++) {
                    JSONObject a = atts.optJSONObject(i);
                    if (a == null) continue;
                    holder.addView(kvText("📎 " + firstNonEmpty(optStr(a, "filename"),
                            optStr(a, "name")), formatSize(a.optLong("size", 0))));
                }
            }
            Button backBtn = smallBtn(L("返回全部邮件", "Back to all mail"), false, false);
            backBtn.setOnClickListener(v -> showAdminAllMail(false));
            Button delBtn = smallBtn(L("彻底删除这封", "Delete forever"), false, true);
            delBtn.setOnClickListener(v -> confirmDeleteAdminMail(emailId, true));
            addBtnRows(holder, backBtn, delBtn);
        });
    }

    // ------------------------------------------------------------- 权限控制（角色）

    private final List<JSONObject> adminPermFlat = new ArrayList<>();

    private void showAdminRoles() {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("权限控制", "Roles"), "adminRoles");
        Button addBtn = bigButton("＋ " + L("新增角色", "Add role"), true);
        content.addView(addBtn);
        adminStatus = text(L("正在读取角色…", "Loading roles…"), 16, false, C_SECONDARY);
        content.addView(adminStatus, matchWrapMargin(10));
        LinearLayout holder = column();
        content.addView(holder);
        // Permission tree first (for edit form checkboxes), then role list.
        adminApi("GET", "/api/role/tree", null, treeResp -> {
            adminPermFlat.clear();
            if (treeResp.ok() && treeResp.data instanceof JSONArray) {
                JSONArray tree = (JSONArray) treeResp.data;
                for (int i = 0; i < tree.length(); i++) {
                    JSONObject parent = tree.optJSONObject(i);
                    if (parent == null) continue;
                    JSONArray children = parent.optJSONArray("children");
                    if (children == null || children.length() == 0) {
                        adminPermFlat.add(parent);
                    } else {
                        for (int k = 0; k < children.length(); k++) {
                            JSONObject child = children.optJSONObject(k);
                            if (child != null) adminPermFlat.add(child);
                        }
                    }
                }
            }
            adminApi("GET", "/api/role/list", null, r -> {
                if (!"adminRoles".equals(screen)) return;
                if (!r.ok() || !(r.data instanceof JSONArray)) {
                    adminStatus.setText(plainError(r, L("角色列表读取失败，请检查网络后再试。",
                            "Failed to load roles.")));
                    return;
                }
                JSONArray roles = (JSONArray) r.data;
                adminStatus.setText(L("共 ", "") + roles.length() + L(" 个角色", " roles")
                        + L("。默认角色是新用户注册后自动得到的角色。",
                                ". Default role is given to new users."));
                holder.removeAllViews();
                for (int i = 0; i < roles.length(); i++) {
                    JSONObject role = roles.optJSONObject(i);
                    if (role != null) holder.addView(adminRoleCard(role), matchWrapMargin(10));
                }
                addBtn.setOnClickListener(v -> showRoleFormDialog(null));
            });
        });
    }

    private LinearLayout adminRoleCard(JSONObject role) {
        long roleId = role.optLong("roleId", 0);
        boolean isDefault = role.optInt("isDefault", 0) == 1;
        LinearLayout card = adminCard();
        card.addView(text(optStr(role, "name")
                        + (isDefault ? L("（默认角色）", " (default)") : ""),
                18, true, C_TEXT));
        String desc = optStr(role, "description");
        if (!desc.isEmpty()) card.addView(kvText(L("说明", "Description"), desc));
        long sendCount = role.optLong("sendCount", 0);
        card.addView(kvText(L("发送额度", "Send quota"),
                sendCount <= 0 ? L("无限制", "unlimited")
                        : sendCount + ("day".equals(optStr(role, "sendType"))
                                ? L(" 封/天", "/day") : L(" 封（总数）", " total"))));
        long accountCount = role.optLong("accountCount", 0);
        card.addView(kvText(L("邮箱添加", "Mailboxes"),
                accountCount <= 0 ? L("无限制", "unlimited") : accountCount + L(" 个", "")));
        card.addView(kvText(L("文件夹数量", "Folders"),
                String.valueOf(role.optLong("folderCount", 0))));
        JSONArray ban = role.optJSONArray("banEmail");
        if (ban != null && ban.length() > 0) {
            card.addView(kvText(L("拒收名单", "Blocked senders"), joinJsonArray(ban)));
        }
        JSONArray avail = role.optJSONArray("availDomain");
        if (avail != null && avail.length() > 0) {
            card.addView(kvText(L("可用域名", "Allowed domains"), joinJsonArray(avail)));
        }
        JSONArray permIds = role.optJSONArray("permIds");
        card.addView(kvText(L("权限", "Permissions"),
                (permIds == null ? 0 : permIds.length()) + L(" 项", "")));
        Button editBtn = smallBtn(L("编辑", "Edit"), true, false);
        editBtn.setOnClickListener(v -> showRoleFormDialog(role));
        Button defBtn = smallBtn(L("设为默认", "Set default"), false, false);
        defBtn.setEnabled(!isDefault);
        defBtn.setOnClickListener(v -> confirm(
                L("设为默认角色", "Set default role"),
                L("把「" + optStr(role, "name") + "」设为默认角色？新注册用户会自动得到这个角色。",
                        "Make " + optStr(role, "name") + " the default role?"),
                L("设为默认", "Set default"), () -> {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("roleId", roleId);
                        adminApi("PUT", "/api/role/setDefault", body, r -> {
                            if (r.ok()) { toast(L("已设为默认", "Default set")); showAdminRoles(); }
                            else adminToastFail(r, L("设置失败", "Failed"));
                        });
                    } catch (Exception ignored) {}
                }));
        Button delBtn = smallBtn(L("删除角色", "Delete role"), false, true);
        delBtn.setEnabled(!isDefault);
        delBtn.setOnClickListener(v -> confirm(
                L("删除角色", "Delete role"),
                L("删除角色「" + optStr(role, "name")
                                + "」？用这个角色的用户会改成默认角色，注册密钥也会删掉。",
                        "Delete role " + optStr(role, "name") + "?"),
                L("删除", "Delete"), () ->
                        adminApi("DELETE", "/api/role/delete?roleId=" + roleId, null, r -> {
                            if (r.ok()) { toast(L("角色已删除", "Role deleted")); showAdminRoles(); }
                            else adminToastFail(r, L("删除失败", "Delete failed"));
                        })));
        addBtnRows(card, editBtn, defBtn, delBtn);
        if (isDefault) {
            card.addView(text(L("默认角色不能删除。", "Default role cannot be deleted."),
                    14, false, C_SECONDARY), matchWrapMargin(6));
        }
        return card;
    }

    private String joinJsonArray(JSONArray arr) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) parts.add(s);
        }
        return TextUtils.join(", ", parts);
    }

    private void showRoleFormDialog(JSONObject role) {
        boolean isNew = role == null;
        LinearLayout form = column();
        EditText nameEdit = formEdit(form, L("角色名字", "Role name"),
                isNew ? "" : optStr(role, "name"), "", false, false);
        EditText descEdit = formEdit(form, L("说明（可空）", "Description (optional)"),
                isNew ? "" : optStr(role, "description"), "", false, false);
        EditText sendCountEdit = formEdit(form,
                L("发送额度（0 = 无限制）", "Send quota (0 = unlimited)"),
                String.valueOf(isNew ? 0 : role.optLong("sendCount", 0)), "0", false, false);
        sendCountEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        int[] sendTypeSel = {(!isNew && "day".equals(optStr(role, "sendType"))) ? 1 : 0};
        formChoice(form, L("额度算法", "Quota type"),
                new String[]{L("总数", "Total"), L("每天", "Per day")},
                sendTypeSel[0], sendTypeSel);
        EditText accountCountEdit = formEdit(form,
                L("邮箱添加数（0 = 无限制）", "Mailboxes (0 = unlimited)"),
                String.valueOf(isNew ? 0 : role.optLong("accountCount", 0)), "0", false, false);
        accountCountEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText folderCountEdit = formEdit(form, L("文件夹数量", "Folders"),
                String.valueOf(isNew ? 5 : role.optLong("folderCount", 5)), "5", false, false);
        folderCountEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText banEdit = formEdit(form,
                L("拒收名单（邮箱或域名，逗号分开，可空；* = 全部拒收）",
                        "Blocked senders (comma separated, optional)"),
                isNew ? "" : joinJsonArray(role.optJSONArray("banEmail") == null
                        ? new JSONArray() : role.optJSONArray("banEmail")),
                "", false, true);
        EditText availEdit = formEdit(form,
                L("可用域名（逗号分开，可空 = 不限）", "Allowed domains (optional)"),
                isNew ? "" : joinJsonArray(role.optJSONArray("availDomain") == null
                        ? new JSONArray() : role.optJSONArray("availDomain")),
                "", false, true);
        EditText sortEdit = formEdit(form, L("排序（数字小的靠前）", "Sort order"),
                String.valueOf(isNew ? 0 : role.optLong("sort", 0)), "0", false, false);
        sortEdit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        form.addView(text(L("权限（勾选这个角色能用的功能）", "Permissions"),
                16, true, C_TEXT), matchWrapMargin(14));
        Set<Long> currentPerms = new HashSet<>();
        if (!isNew) {
            JSONArray ids = role.optJSONArray("permIds");
            if (ids != null) {
                for (int i = 0; i < ids.length(); i++) currentPerms.add(ids.optLong(i, 0));
            }
        }
        List<CheckBox> permChecks = new ArrayList<>();
        List<Long> permCheckIds = new ArrayList<>();
        if (adminPermFlat.isEmpty()) {
            form.addView(text(L("权限列表没读到，保存时权限保持不变。",
                    "Permission list not loaded."), 15, false, C_SECONDARY), matchWrapMargin(4));
        }
        for (JSONObject perm : adminPermFlat) {
            long permId = perm.optLong("permId", 0);
            String label = optStr(perm, "name");
            String key = optStr(perm, "permKey");
            if (!key.isEmpty() && !label.contains(key)) label = label + "（" + key + "）";
            CheckBox c = formCheck(form, label, currentPerms.contains(permId));
            permChecks.add(c);
            permCheckIds.add(permId);
        }
        formDialog(isNew ? L("新增角色", "Add role")
                        : L("编辑角色", "Edit role"), form,
                L("保存", "Save"), dialog -> {
                    String name = nameEdit.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast(L("请先写角色名字。", "Enter a role name."));
                        return;
                    }
                    try {
                        JSONObject body = new JSONObject();
                        if (!isNew) body.put("roleId", role.optLong("roleId", 0));
                        body.put("name", name);
                        body.put("key", isNew
                                ? "role" + System.currentTimeMillis()
                                : optStr(role, "key"));
                        body.put("description", descEdit.getText().toString().trim());
                        body.put("sendCount", parseIntOr(sendCountEdit, 0));
                        body.put("sendType", sendTypeSel[0] == 1 ? "day" : "count");
                        body.put("accountCount", parseIntOr(accountCountEdit, 0));
                        body.put("folderCount", parseIntOr(folderCountEdit, 5));
                        body.put("banEmail", toJsonArray(splitCsv(banEdit.getText().toString())));
                        body.put("banEmailType", isNew ? 0 : role.optInt("banEmailType", 0));
                        body.put("availDomain",
                                toJsonArray(splitCsv(availEdit.getText().toString())));
                        body.put("sort", parseIntOr(sortEdit, 0));
                        JSONArray permIds = new JSONArray();
                        if (adminPermFlat.isEmpty() && !isNew) {
                            JSONArray old = role.optJSONArray("permIds");
                            if (old != null) permIds = old;
                        } else {
                            for (int i = 0; i < permChecks.size(); i++) {
                                if (permChecks.get(i).isChecked()) {
                                    permIds.put(permCheckIds.get(i));
                                }
                            }
                        }
                        body.put("permIds", permIds);
                        confirm(isNew ? L("新增角色", "Add role") : L("保存角色", "Save role"),
                                L("保存角色「" + name + "」？用这个角色的用户的权限会马上跟着变。",
                                        "Save role " + name + "?"),
                                L("保存", "Save"), () ->
                                        adminApi(isNew ? "POST" : "PUT",
                                                isNew ? "/api/role/add" : "/api/role/set",
                                                body, r -> {
                                                    if (r.ok()) {
                                                        dialog.dismiss();
                                                        toast(L("角色已保存", "Role saved"));
                                                        showAdminRoles();
                                                    } else {
                                                        adminToastFail(r, L("保存失败", "Save failed"));
                                                    }
                                                }));
                    } catch (Exception ignored) {}
                });
    }


    // ------------------------------------------------------------- 注册密钥

    private void showAdminRegKeys() {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("注册密钥", "Invite codes"), "adminRegKeys");
        content.addView(text(L("注册密钥就是注册码：别人注册账号时填这个码才能注册（看系统设置里怎么设的）。",
                "Invite codes let people register when required."),
                15, false, C_SECONDARY));
        Button addBtn = bigButton("＋ " + L("生成注册密钥", "Create invite code"), true);
        addBtn.setOnClickListener(v -> showAddRegKeyDialog());
        content.addView(addBtn, matchWrapMargin(10));
        Button clearBtn = smallBtn(L("清理已过期/用完的密钥", "Clear expired/used codes"),
                false, false);
        clearBtn.setOnClickListener(v -> confirm(
                L("清理密钥", "Clear codes"),
                L("删掉所有已过期和次数用完的注册密钥？",
                        "Delete all expired and used-up codes?"),
                L("清理", "Clear"), () ->
                        adminApi("DELETE", "/api/regKey/clearNotUse", null, r -> {
                            if (r.ok()) { toast(L("已清理", "Cleared")); showAdminRegKeys(); }
                            else adminToastFail(r, L("清理失败", "Clear failed"));
                        })));
        content.addView(clearBtn, matchWrapMargin(8));
        adminStatus = text(L("正在读取注册密钥…", "Loading codes…"), 16, false, C_SECONDARY);
        content.addView(adminStatus, matchWrapMargin(10));
        LinearLayout holder = column();
        content.addView(holder);
        adminApi("GET", "/api/role/selectUse", null, roleResp -> {
            if (roleResp.ok() && roleResp.data instanceof JSONArray) {
                adminRoleNames.clear();
                adminRoleOptions.clear();
                JSONArray arr = (JSONArray) roleResp.data;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    adminRoleOptions.add(o);
                    adminRoleNames.put(o.optLong("roleId", 0), optStr(o, "name"));
                }
            }
            adminApi("GET", "/api/regKey/list", null, r -> {
                if (!"adminRegKeys".equals(screen)) return;
                if (!r.ok() || !(r.data instanceof JSONArray)) {
                    adminStatus.setText(plainError(r, L("注册密钥读取失败，请检查网络后再试。",
                            "Failed to load invite codes.")));
                    return;
                }
                JSONArray list = (JSONArray) r.data;
                adminStatus.setText(L("共 ", "") + list.length() + L(" 个注册密钥", " codes"));
                holder.removeAllViews();
                if (list.length() == 0) {
                    holder.addView(text(L("还没有注册密钥，点上面生成一个。",
                            "No codes yet."), 16, false, C_SECONDARY), matchWrapMargin(8));
                }
                for (int i = 0; i < list.length(); i++) {
                    JSONObject k = list.optJSONObject(i);
                    if (k != null) holder.addView(adminRegKeyCard(k), matchWrapMargin(10));
                }
            });
        });
    }

    private LinearLayout adminRegKeyCard(JSONObject k) {
        long regKeyId = k.optLong("regKeyId", 0);
        String code = optStr(k, "code");
        LinearLayout card = adminCard();
        TextView codeView = text(code, 20, true, C_TEXT);
        codeView.setTextIsSelectable(true);
        card.addView(codeView);
        String roleName = optStr(k, "roleName");
        if (roleName.isEmpty()) {
            roleName = adminRoleNames.containsKey(k.optLong("roleId", 0))
                    ? adminRoleNames.get(k.optLong("roleId", 0)) : "";
        }
        if (!roleName.isEmpty()) card.addView(kvText(L("注册后角色", "Role"), roleName));
        card.addView(kvText(L("剩余次数", "Uses left"),
                String.valueOf(k.optLong("count", 0))));
        String expire = optStr(k, "expireTime");
        card.addView(kvText(L("过期时间", "Expires"),
                expire.isEmpty() ? L("已过期", "Expired") : formatDetailDate(expire)));
        String created = optStr(k, "createTime");
        if (!created.isEmpty()) {
            card.addView(kvText(L("生成时间", "Created"), formatDetailDate(created)));
        }
        Button copyBtn = smallBtn(L("复制密钥", "Copy code"), true, false);
        copyBtn.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("regKey", code));
                toast(L("已复制：" + code, "Copied: " + code));
            }
        });
        Button historyBtn = smallBtn(L("使用记录", "Usage"), false, false);
        historyBtn.setOnClickListener(v ->
                adminApi("GET", "/api/regKey/history?regKeyId=" + regKeyId, null, r -> {
                    if (!r.ok() || !(r.data instanceof JSONArray)) {
                        adminToastFail(r, L("使用记录读取失败", "Failed to load usage"));
                        return;
                    }
                    JSONArray list = (JSONArray) r.data;
                    StringBuilder sb = new StringBuilder();
                    if (list.length() == 0) {
                        sb.append(L("还没有人用这个密钥注册。", "Nobody used this code yet."));
                    }
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject o = list.optJSONObject(i);
                        if (o == null) continue;
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(optStr(o, "email")).append("  ")
                                .append(formatDetailDate(optStr(o, "createTime")));
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(L("使用记录", "Usage") + "：" + code)
                            .setMessage(sb.toString())
                            .setPositiveButton(L("知道了", "OK"), null)
                            .show();
                }));
        Button delBtn = smallBtn(L("删除", "Delete"), false, true);
        delBtn.setOnClickListener(v -> confirm(
                L("删除注册密钥", "Delete code"),
                L("删除注册密钥 " + code + "？删掉后别人就不能再用它注册了。",
                        "Delete invite code " + code + "?"),
                L("删除", "Delete"), () ->
                        adminApi("DELETE", "/api/regKey/delete?regKeyIds=" + regKeyId, null, r -> {
                            if (r.ok()) { toast(L("已删除", "Deleted")); showAdminRegKeys(); }
                            else adminToastFail(r, L("删除失败", "Delete failed"));
                        })));
        addBtnRows(card, copyBtn, historyBtn, delBtn);
        return card;
    }

    private String randomRegCode() {
        String chars = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        for (int i = 0; i < 12; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    private void showAddRegKeyDialog() {
        LinearLayout form = column();
        EditText codeEdit = formEdit(form, L("注册密钥", "Invite code"),
                randomRegCode(), "", false, false);
        Button regenBtn = smallBtn(L("换一个随机密钥", "Random code"), false, false);
        regenBtn.setOnClickListener(v -> codeEdit.setText(randomRegCode()));
        form.addView(regenBtn, matchWrapMargin(6));
        int[] roleSel = {0};
        if (!adminRoleOptions.isEmpty()) {
            String[] labels = new String[adminRoleOptions.size()];
            int def = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] = optStr(adminRoleOptions.get(i), "name");
                if (adminRoleOptions.get(i).optInt("isDefault", 0) == 1) def = i;
            }
            formChoice(form, L("注册后角色", "Role after registering"), labels, def, roleSel);
        }
        EditText countEdit = formEdit(form, L("可用次数", "Uses"), "1", "1", false, false);
        countEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        int[] expireSel = {1};
        final int[] expireDays = {7, 30, 90, 365};
        formChoice(form, L("有效期", "Valid for"),
                new String[]{L("7 天", "7 days"), L("30 天", "30 days"),
                        L("90 天", "90 days"), L("365 天", "365 days")},
                expireSel[0], expireSel);
        formDialog(L("生成注册密钥", "Create invite code"), form,
                L("生成", "Create"), dialog -> {
                    String code = codeEdit.getText().toString().trim();
                    int count = parseIntOr(countEdit, 0);
                    if (code.isEmpty()) {
                        toast(L("请先写注册密钥。", "Enter a code."));
                        return;
                    }
                    if (count <= 0) {
                        toast(L("可用次数至少 1 次。", "Uses must be at least 1."));
                        return;
                    }
                    if (adminRoleOptions.isEmpty()) {
                        toast(L("角色列表还没读到，请稍后再试。", "Roles not loaded yet."));
                        return;
                    }
                    try {
                        JSONObject body = new JSONObject();
                        body.put("code", code);
                        body.put("roleId", adminRoleOptions.get(
                                Math.min(roleSel[0], adminRoleOptions.size() - 1))
                                .optLong("roleId", 0));
                        body.put("count", count);
                        SimpleDateFormat f = new SimpleDateFormat(
                                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
                        f.setTimeZone(TimeZone.getTimeZone("UTC"));
                        body.put("expireTime", f.format(new Date(
                                System.currentTimeMillis()
                                        + expireDays[expireSel[0]] * 86400000L)));
                        adminApi("POST", "/api/regKey/add", body, r -> {
                            if (r.ok()) {
                                dialog.dismiss();
                                toast(L("注册密钥已生成：" + code, "Code created: " + code));
                                showAdminRegKeys();
                            } else adminToastFail(r, L("生成失败", "Create failed"));
                        });
                    } catch (Exception ignored) {}
                });
    }

    // ------------------------------------------------------------- 系统设置

    static class SetField {
        String key;
        String label;
        int kind; // 0 text, 1 number, 2 switch(open=0), 3 choice int, 4 secret text
        EditText edit;
        CheckBox check;
        int[] choiceSel;
        int[] choiceValues;
        String origText = "";
        int origInt = 0;
        boolean secretSet = false;
    }

    private final List<SetField> adminSetFields = new ArrayList<>();
    private JSONObject adminSettingOrig = null;
    private final List<EditText> adminResendEdits = new ArrayList<>();
    private final List<String> adminResendDomains = new ArrayList<>();
    private EditText adminResendNewDomain;
    private EditText adminResendNewToken;

    private TextView adminSection(String title) {
        TextView t = text(title, 19, true, C_TEXT);
        t.setPadding(0, dp(20), 0, dp(2));
        return t;
    }

    private void setTextField(LinearLayout parent, JSONObject orig, String key,
                              String label, boolean multiline) {
        SetField f = new SetField();
        f.key = key; f.label = label; f.kind = 0;
        JSONArray arr = orig.optJSONArray(key);
        f.origText = arr != null ? joinJsonArray(arr) : optStr(orig, key);
        f.edit = formEdit(parent, label, f.origText, "", false, multiline);
        adminSetFields.add(f);
    }

    private void setNumberField(LinearLayout parent, JSONObject orig, String key,
                                String label) {
        SetField f = new SetField();
        f.key = key; f.label = label; f.kind = 1;
        f.origInt = orig.optInt(key, 0);
        f.edit = formEdit(parent, label, String.valueOf(f.origInt), "", false, false);
        f.edit.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        adminSetFields.add(f);
    }

    /** Server convention for these switches: 0 = open/on, 1 = closed/off. */
    private void setSwitchField(LinearLayout parent, JSONObject orig, String key,
                                String label) {
        SetField f = new SetField();
        f.key = key; f.label = label; f.kind = 2;
        f.origInt = orig.optInt(key, 1);
        f.check = formCheck(parent, label, f.origInt == 0);
        adminSetFields.add(f);
    }

    private void setChoiceField(LinearLayout parent, JSONObject orig, String key,
                                String label, String[] options, int[] values) {
        SetField f = new SetField();
        f.key = key; f.label = label; f.kind = 3;
        f.origInt = orig.optInt(key, values[0]);
        f.choiceValues = values;
        int sel = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == f.origInt) sel = i;
        }
        f.choiceSel = new int[]{sel};
        formChoice(parent, label, options, sel, f.choiceSel);
        adminSetFields.add(f);
    }

    /** Secret: never echo the stored value; blank input keeps the old secret. */
    private void setSecretField(LinearLayout parent, JSONObject orig, String key,
                                String label) {
        SetField f = new SetField();
        f.key = key; f.label = label; f.kind = 4;
        f.secretSet = !optStr(orig, key).isEmpty();
        f.edit = formEdit(parent,
                label + (f.secretSet ? L("（已设置，留空不改）", " (set; blank = keep)")
                        : L("（未设置）", " (not set)")),
                "", L("填新的才会覆盖旧的", "Fill to replace"), true, false);
        adminSetFields.add(f);
    }

    private void showAdminSettings() {
        if (!requireAdmin()) return;
        LinearLayout content = adminPage(L("系统设置", "System settings"), "adminSettings");
        adminStatus = text(L("正在读取系统设置…", "Loading settings…"), 16, false, C_SECONDARY);
        content.addView(adminStatus);
        LinearLayout holder = column();
        content.addView(holder);
        adminApi("GET", "/api/setting/query", null, r -> {
            if (!"adminSettings".equals(screen)) return;
            if (!r.ok() || !(r.data instanceof JSONObject)) {
                adminStatus.setText(plainError(r, L("系统设置读取失败，请检查网络后再试。",
                        "Failed to load settings.")));
                return;
            }
            adminStatus.setText(L("改完点最下面「保存系统设置」。密钥不会显示出来，留空就是不改。",
                    "Tap Save at the bottom. Secrets are never shown; blank keeps them."));
            buildAdminSettingsForm(holder, (JSONObject) r.data);
        });
    }

    private void buildAdminSettingsForm(LinearLayout holder, JSONObject orig) {
        holder.removeAllViews();
        adminSetFields.clear();
        adminResendEdits.clear();
        adminResendDomains.clear();
        adminSettingOrig = orig;

        holder.addView(adminSection(L("网站", "Site")));
        JSONArray domains = orig.optJSONArray("domainList");
        holder.addView(kvText(L("邮箱域名（服务器配置，不能在这里改）", "Domains (server config)"),
                domains == null || domains.length() == 0 ? L("无", "none")
                        : joinJsonArray(domains)));
        setTextField(holder, orig, "title", L("网站标题", "Site title"), false);
        setSwitchField(holder, orig, "register",
                L("公开注册（打开后任何人都能自己注册账号！）", "Public registration"));
        setChoiceField(holder, orig, "regKey", L("注册密钥", "Invite code"),
                new String[]{L("开启", "On"), L("关闭", "Off"), L("可选", "Optional")},
                new int[]{0, 1, 2});
        setNumberField(holder, orig, "minEmailPrefix",
                L("邮箱名前缀最少几个字", "Min email prefix length"));
        setTextField(holder, orig, "emailPrefixFilter",
                L("禁止注册的邮箱名前缀（逗号分开）", "Blocked prefixes"), true);

        holder.addView(adminSection(L("收发邮件", "Mail")));
        setSwitchField(holder, orig, "receive", L("接收邮件", "Receiving mail"));
        setSwitchField(holder, orig, "send", L("发送邮件", "Sending mail"));
        setSwitchField(holder, orig, "manyEmail",
                L("一个用户多个邮箱", "Multiple mailboxes per user"));
        setSwitchField(holder, orig, "addEmail", L("用户添加邮箱", "Users add mailboxes"));
        setSwitchField(holder, orig, "noRecipient",
                L("无人收件也收下", "Accept mail to unknown recipients"));
        setNumberField(holder, orig, "trashCleanDays",
                L("回收站自动清理（天，0 = 不清理）", "Trash auto-clean days"));
        setNumberField(holder, orig, "autoCleanDays",
                L("旧邮件自动清理（天，0 = 不清理）", "Old mail auto-clean days"));
        setTextField(holder, orig, "autoCleanExclude",
                L("自动清理排除的邮箱（逗号分开）", "Auto-clean exclusions"), true);
        setSwitchField(holder, orig, "syncDelete",
                L("删账户时同步删数据", "Sync-delete account data"));

        holder.addView(adminSection(L("验证码", "Verification")));
        String[] verifyOptions = {L("开启", "On"), L("关闭", "Off"),
                L("失败次数到了才开", "After failures")};
        int[] verifyValues = {0, 1, 2};
        setChoiceField(holder, orig, "registerVerify",
                L("注册验证码", "Register verification"), verifyOptions, verifyValues);
        setNumberField(holder, orig, "regVerifyCount",
                L("注册失败几次后要验证码", "Register failures before captcha"));
        setChoiceField(holder, orig, "loginVerify",
                L("登录验证码", "Login verification"), verifyOptions, verifyValues);
        setNumberField(holder, orig, "loginVerifyCount",
                L("登录失败几次后要验证码", "Login failures before captcha"));
        setChoiceField(holder, orig, "addEmailVerify",
                L("添加邮箱验证码", "Add-mailbox verification"), verifyOptions, verifyValues);
        setNumberField(holder, orig, "addVerifyCount",
                L("添加失败几次后要验证码", "Add failures before captcha"));
        setTextField(holder, orig, "siteKey",
                L("Turnstile 站点密钥（Site Key）", "Turnstile site key"), false);
        setSecretField(holder, orig, "secretKey",
                L("Turnstile 秘密密钥", "Turnstile secret key"));

        holder.addView(adminSection(L("公告", "Announcement")));
        setTextField(holder, orig, "noticeTitle", L("公告标题", "Notice title"), false);
        setTextField(holder, orig, "noticeContent", L("公告内容", "Notice content"), true);

        holder.addView(adminSection(L("转发", "Forwarding")));
        setSwitchField(holder, orig, "forwardStatus", L("转发到其他邮箱", "Forward to email"));
        setTextField(holder, orig, "forwardEmail",
                L("转发到的邮箱（逗号分开）", "Forward addresses"), true);
        setChoiceField(holder, orig, "ruleType", L("转发规则", "Forward rule"),
                new String[]{L("全部转发", "Forward all"), L("只转发名单里的用户", "Listed users only")},
                new int[]{0, 1});
        setTextField(holder, orig, "ruleEmail",
                L("转发名单（用户邮箱，逗号分开）", "Forward user list"), true);

        holder.addView(adminSection("Telegram " + L("通知", "notifications")));
        setSwitchField(holder, orig, "tgBotStatus", L("Telegram 来信通知", "Telegram alerts"));
        setSecretField(holder, orig, "tgBotToken", L("Telegram 机器人令牌", "Telegram bot token"));
        setTextField(holder, orig, "tgChatId", "Telegram Chat ID", false);
        setTextField(holder, orig, "tgMsgFrom",
                L("通知里发件人显示（only-name/show/hide）", "Sender display"), false);
        setTextField(holder, orig, "tgMsgTo",
                L("通知里收件人显示（show/hide）", "Recipient display"), false);
        setTextField(holder, orig, "tgMsgText",
                L("通知里正文显示（show/hide）", "Body display"), false);

        holder.addView(adminSection(L("发信（Resend）", "Sending (Resend)")));
        JSONObject tokens = orig.optJSONObject("resendTokens");
        if (tokens != null) {
            java.util.Iterator<String> keys = tokens.keys();
            while (keys.hasNext()) {
                String domain = keys.next();
                EditText e = formEdit(holder,
                        "Resend Token（" + domain + "）"
                                + L("（已设置，留空不改）", " (set; blank = keep)"),
                        "", L("填新的才会覆盖旧的", "Fill to replace"), true, false);
                adminResendDomains.add(domain);
                adminResendEdits.add(e);
            }
        }
        adminResendNewDomain = formEdit(holder,
                L("新增 Resend 域名（可空）", "New Resend domain (optional)"),
                "", "example.com", false, false);
        adminResendNewToken = formEdit(holder,
                L("新增 Resend Token（可空）", "New Resend token (optional)"),
                "", "", true, false);

        holder.addView(adminSection(L("附件存储（S3/R2）", "Attachment storage (S3/R2)")));
        holder.addView(kvText(L("服务器有没有 R2", "R2 available"),
                orig.optBoolean("hasR2", false) ? L("有", "Yes") : L("没有", "No")));
        setTextField(holder, orig, "bucket", "Bucket", false);
        setTextField(holder, orig, "region", "Region", false);
        setTextField(holder, orig, "endpoint", "Endpoint", false);
        setTextField(holder, orig, "customDomain", L("自定义域名", "Custom domain"), false);
        setSwitchField(holder, orig, "forcePathStyle", "Force Path Style");
        setSecretField(holder, orig, "s3AccessKey", "S3 Access Key");
        setSecretField(holder, orig, "s3SecretKey", "S3 Secret Key");

        holder.addView(adminSection(L("第三方登录", "Third-party login")));
        setSwitchField(holder, orig, "githubSwitch", "GitHub " + L("登录", "login"));
        setTextField(holder, orig, "githubClientId", "GitHub Client ID", false);
        setSecretField(holder, orig, "githubClientSecret", "GitHub Client Secret");
        setSwitchField(holder, orig, "googleSwitch", "Google " + L("登录", "login"));
        setTextField(holder, orig, "googleClientId", "Google Client ID", false);
        setSecretField(holder, orig, "googleClientSecret", "Google Client Secret");
        setSwitchField(holder, orig, "linuxdoSwitch", "LinuxDo " + L("登录", "login"));
        setTextField(holder, orig, "linuxdoClientId", "LinuxDo Client ID", false);
        setSecretField(holder, orig, "linuxdoClientSecret", "LinuxDo Client Secret");

        holder.addView(adminSection("Webhook"));
        setSwitchField(holder, orig, "webhookStatus", "Webhook " + L("通知", "alerts"));
        setTextField(holder, orig, "webhookUrl", "Webhook URL", false);
        setNumberField(holder, orig, "webhookRetry", L("失败重试次数", "Retries"));
        setSecretField(holder, orig, "webhookSecret", "Webhook Secret");

        holder.addView(adminSection(L("黑名单与 AI", "Blocklist & AI")));
        setTextField(holder, orig, "blackSubject",
                L("黑名单主题关键词（逗号分开）", "Blocked subjects"), true);
        setTextField(holder, orig, "blackContent",
                L("黑名单正文关键词（逗号分开）", "Blocked body keywords"), true);
        setTextField(holder, orig, "blackFrom",
                L("黑名单发件人（逗号分开）", "Blocked senders"), true);
        setSwitchField(holder, orig, "aiCode", L("AI 提取验证码", "AI code extraction"));
        setTextField(holder, orig, "aiCodeFilter",
                L("AI 提取过滤（逗号分开）", "AI filter"), true);

        Button saveBtn = bigButton(L("保存系统设置", "Save system settings"), true);
        saveBtn.setOnClickListener(v -> saveAdminSettings());
        holder.addView(saveBtn, matchWrapMargin(22));
        holder.addView(text(L("背景图、登录页样式等外观设置请在网页版改，App 里不做。",
                "Appearance settings are web-only."),
                14, false, C_SECONDARY), matchWrapMargin(8));
    }

    private void saveAdminSettings() {
        JSONObject body = new JSONObject();
        List<String> changed = new ArrayList<>();
        boolean registerOpening = false;
        try {
            for (SetField f : adminSetFields) {
                if (f.kind == 0) {
                    String v = f.edit.getText().toString();
                    if (!v.equals(f.origText)) {
                        body.put(f.key, v);
                        changed.add(f.label);
                    }
                } else if (f.kind == 1) {
                    int v = parseIntOr(f.edit, f.origInt);
                    if (v != f.origInt) {
                        body.put(f.key, v);
                        changed.add(f.label);
                    }
                } else if (f.kind == 2) {
                    int v = f.check.isChecked() ? 0 : 1;
                    if (v != f.origInt) {
                        body.put(f.key, v);
                        changed.add(f.label);
                        if ("register".equals(f.key) && v == 0) registerOpening = true;
                    }
                } else if (f.kind == 3) {
                    int v = f.choiceValues[f.choiceSel[0]];
                    if (v != f.origInt) {
                        body.put(f.key, v);
                        changed.add(f.label);
                    }
                } else if (f.kind == 4) {
                    String v = f.edit.getText().toString().trim();
                    if (!v.isEmpty()) {
                        body.put(f.key, v);
                        changed.add(f.label + L("（密钥）", " (secret)"));
                    }
                }
            }
            JSONObject resend = new JSONObject();
            for (int i = 0; i < adminResendEdits.size(); i++) {
                String v = adminResendEdits.get(i).getText().toString().trim();
                if (!v.isEmpty()) {
                    resend.put(adminResendDomains.get(i), v);
                    changed.add("Resend Token（" + adminResendDomains.get(i) + "）");
                }
            }
            String newDomain = adminResendNewDomain == null ? ""
                    : adminResendNewDomain.getText().toString().trim();
            String newToken = adminResendNewToken == null ? ""
                    : adminResendNewToken.getText().toString().trim();
            if (!newDomain.isEmpty() && !newToken.isEmpty()) {
                resend.put(newDomain, newToken);
                changed.add("Resend Token（" + newDomain + "）");
            } else if (!newDomain.isEmpty() || !newToken.isEmpty()) {
                toast(L("新增 Resend 要域名和 Token 都填。", "Fill both domain and token."));
                return;
            }
            if (resend.length() > 0) body.put("resendTokens", resend);
        } catch (Exception e) {
            toast(L("设置整理失败，请重试。", "Could not prepare settings."));
            return;
        }
        if (changed.isEmpty()) {
            toast(L("没有改动，不用保存。", "No changes to save."));
            return;
        }
        StringBuilder msg = new StringBuilder();
        msg.append(L("要保存这些改动：\n", "Save these changes:\n"));
        for (String c : changed) msg.append("· ").append(c).append("\n");
        if (registerOpening) {
            msg.append(L("\n⚠ 你打开了公开注册：任何人都能自己注册你域名的邮箱，"
                            + "可能被拿去发垃圾邮件。确定要打开吗？",
                    "\nWarning: public registration lets anyone sign up."));
        }
        msg.append(L("\n保存后马上生效。", "\nChanges apply immediately."));
        confirm(L("保存系统设置", "Save system settings"), msg.toString(),
                L("保存", "Save"), () ->
                        adminApi("PUT", "/api/setting/set", body, r -> {
                            if (r.ok()) {
                                toast(L("系统设置已保存", "Settings saved"));
                                showAdminSettings();
                            } else adminToastFail(r, L("保存失败", "Save failed"));
                        }));
    }


    // ------------------------------------------------------------------ small helpers

    private String optStr(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return "";
        String s = o.optString(key, "");
        return "null".equals(s) ? "" : s;
    }

    private String firstNonEmpty(String a, String b) {
        return a == null || a.isEmpty() ? b : a;
    }

    private String recipientText(JSONObject mail) {
        String raw = optStr(mail, "recipient");
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                List<String> parts = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) {
                        String addr = optStr(o, "address");
                        if (!addr.isEmpty()) parts.add(addr);
                    }
                }
                if (!parts.isEmpty()) return TextUtils.join(", ", parts);
            } catch (Exception ignored) {
            }
        }
        return optStr(mail, "toEmail");
    }

    private String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private String stripHtml(String html) {
        if (html == null) return "";
        String s = html
                .replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                .replaceAll("(?is)<br\\s*/?>", "\n")
                .replaceAll("(?is)</(p|div|li|tr|h[1-6]|blockquote)>", "\n")
                .replaceAll("(?is)</td>", " ")
                .replaceAll("(?is)<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&");
        return s.replaceAll("[ \t]+", " ")
                .replaceAll(" *\n *", "\n")
                .replaceAll("\n{3,}", "\n\n").trim();
    }

    private String formatSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", size / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", size / 1024.0 / 1024.0);
    }

    /** Server createTime is UTC "yyyy-MM-dd HH:mm:ss". */
    private Date parseServerDate(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String[] patterns = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm"};
        for (String p : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.ROOT);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                return f.parse(raw.trim());
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private String formatListDate(String raw) {
        Date d = parseServerDate(raw);
        if (d == null) return raw == null ? "" : raw;
        Calendar now = Calendar.getInstance();
        Calendar cal = Calendar.getInstance();
        cal.setTime(d);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.ROOT);
        if (sameDay(now, cal)) return time.format(d);
        Calendar yesterday = (Calendar) now.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(yesterday, cal)) return "昨天 " + time.format(d);
        if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)) {
            return new SimpleDateFormat("M月d日", Locale.ROOT).format(d);
        }
        return new SimpleDateFormat("yyyy/M/d", Locale.ROOT).format(d);
    }

    private String formatDetailDate(String raw) {
        Date d = parseServerDate(raw);
        if (d == null) return raw == null ? "" : raw;
        return new SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.ROOT).format(d);
    }

    private boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
