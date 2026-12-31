package uk.dyj8.mail;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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
    static final String APP_VERSION_NAME = "1.3";
    private static final String UPDATE_API =
            "https://api.github.com/repos/dyj1970/cloud-mail-android/releases/latest";
    private static final String RELEASES_URL =
            "https://github.com/dyj1970/cloud-mail-android/releases";
    private static final String PREFS = "accounts";
    private static final int PAGE_SIZE = 30;
    private static final int FOLDER_INBOX = 0;
    private static final int FOLDER_SENT = 1;
    private static final int FOLDER_TRASH = 2;

    private static final int C_PRIMARY = Color.parseColor("#1565C0");
    private static final int C_PRIMARY_DARK = Color.parseColor("#0D47A1");
    private static final int C_BG = Color.WHITE;
    private static final int C_LIGHT = Color.parseColor("#EEF3F8");
    private static final int C_UNREAD_BG = Color.parseColor("#E3F0FF");
    private static final int C_TEXT = Color.parseColor("#111111");
    private static final int C_SECONDARY = Color.parseColor("#555555");
    private static final int C_DANGER = Color.parseColor("#C62828");
    private static final int C_BORDER = Color.parseColor("#C9D4E0");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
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
        loadAccounts();
        showAccountChooser();
        checkForUpdate(false);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstallFile != null && pendingInstallFile.exists()
                && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstallFile;
            pendingInstallFile = null;
            launchInstaller(f);
        }
    }

    @Override
    public void onBackPressed() {
        if ("detail".equals(screen) || "compose".equals(screen)) {
            if ("compose".equals(screen) && composeReturnToDetail && detailMail != null) {
                showDetail(detailMail, false);
            } else {
                showList(false);
            }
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
        if (r.networkError) return "没网，或者连不上邮箱服务器。请检查网络后再试。";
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
        b.setTextSize(17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setSingleLine(true);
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
        e.setTextSize(17);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(Color.parseColor("#888888"));
        e.setInputType(inputType);
        e.setMinHeight(dp(50));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable d = roundedBg(Color.WHITE, 10);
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
                Button b = bigButton(a.email + "\n" + serverHost(a.server), false);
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

        Button updBtn = bigButton("检查更新（当前 v" + APP_VERSION_NAME + "）", false);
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
            labels.add((i == currentIndex ? "● " : "○ ") + a.email
                    + "（" + serverHost(a.server) + "）");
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
        for (Account a : accounts) labels.add(a.email + "（" + serverHost(a.server) + "）");
        new AlertDialog.Builder(this)
                .setTitle("移除哪个账号？")
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    Account target = accounts.get(which);
                    confirm("移除账号",
                            "把 " + target.email + "（" + serverHost(target.server)
                                    + "）从这台手机上移除？\n邮箱本身不会被删除，以后还能重新添加。",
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
                conn.setRequestProperty("User-Agent", "CloudMailAndroid/" + APP_VERSION_NAME);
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
                if (UpdateUtil.compareVersions(fInfo.tag, APP_VERSION_NAME) > 0) {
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
                    toast("已经是最新版 v" + APP_VERSION_NAME);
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
                conn.setRequestProperty("User-Agent", "CloudMailAndroid/" + APP_VERSION_NAME);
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
        if (folder == FOLDER_SENT) return "已发送";
        if (folder == FOLDER_TRASH) return "回收站";
        return "收件箱";
    }

    private void showList(boolean reload) {
        screen = "list";
        Account acc = currentAccount();
        if (acc == null) {
            showAccountChooser();
            return;
        }
        LinearLayout root = column();

        // Top bar.
        LinearLayout top = column();
        top.setBackgroundColor(C_PRIMARY);
        top.setPadding(dp(14), dp(10), dp(14), dp(8));
        LinearLayout titleRow = row();
        TextView title = text("Cloud Mail 邮箱", 21, true, Color.WHITE);
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button refreshBtn = new Button(this);
        refreshBtn.setText("刷新");
        refreshBtn.setTextSize(16);
        refreshBtn.setSingleLine(true);
        refreshBtn.setTypeface(Typeface.DEFAULT_BOLD);
        refreshBtn.setAllCaps(false);
        refreshBtn.setTextColor(Color.WHITE);
        refreshBtn.setBackground(roundedBg(C_PRIMARY_DARK, 10));
        refreshBtn.setMinHeight(dp(44));
        refreshBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
        refreshBtn.setOnClickListener(v -> loadList(false));
        titleRow.addView(refreshBtn);
        top.addView(titleRow);

        String switchHint = "  ▾  点这里切换账号";
        SpannableString accountLabel = new SpannableString(acc.email + switchHint);
        accountLabel.setSpan(new StyleSpan(Typeface.NORMAL), acc.email.length(),
                accountLabel.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        accountLabel.setSpan(new RelativeSizeSpan(0.8f), acc.email.length(),
                accountLabel.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        accountButtonView = text("", 16, true, Color.WHITE);
        accountButtonView.setText(accountLabel);
        accountButtonView.setSingleLine(true);
        accountButtonView.setEllipsize(TextUtils.TruncateAt.END);
        accountButtonView.setPadding(0, dp(6), 0, dp(2));
        accountButtonView.setMinHeight(dp(44));
        accountButtonView.setGravity(Gravity.CENTER_VERTICAL);
        accountButtonView.setOnClickListener(v -> showAccountMenu());
        top.addView(accountButtonView);
        root.addView(top);

        // Folder tabs + compose.
        LinearLayout tabs = row();
        tabs.setPadding(dp(8), dp(8), dp(8), dp(4));
        String[] names = {"收件箱", "已发送", "回收站"};
        for (int i = 0; i < names.length; i++) {
            final int f = i;
            Button b = bigButton(names[i], folder == f);
            b.setTextSize(16);
            b.setPadding(dp(4), dp(7), dp(4), dp(7));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            p.rightMargin = dp(8);
            b.setOnClickListener(v -> {
                if (folder != f) {
                    folder = f;
                    selectedIds.clear();
                    showList(true);
                }
            });
            tabs.addView(b, p);
        }
        Button composeBtn = bigButton("写信", true);
        composeBtn.setTextSize(16);
        composeBtn.setPadding(dp(4), dp(7), dp(4), dp(7));
        composeBtn.setOnClickListener(v -> showCompose(null));
        tabs.addView(composeBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabs);

        // Search row.
        LinearLayout searchRow = row();
        searchRow.setPadding(dp(10), dp(2), dp(10), dp(4));
        EditText searchEdit = bigEdit("搜邮件",
                InputType.TYPE_CLASS_TEXT);
        searchEdit.setSingleLine(true);
        searchEdit.setText(searchText);
        searchEdit.setTextSize(16);
        searchEdit.setMinHeight(dp(48));
        searchRow.addView(searchEdit, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchBtn = bigButton("搜索", false);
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
            Button clearBtn = bigButton("清除", false);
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

        folderTitleView = text(folderName(), 17, true, C_TEXT);
        folderTitleView.setPadding(dp(14), dp(5), dp(14), dp(0));
        root.addView(folderTitleView);

        statusView = text("", 14, false, C_SECONDARY);
        statusView.setPadding(dp(14), dp(1), dp(14), dp(4));
        root.addView(statusView);
        root.addView(buildSelectionBar());

        ListView listView = new ListView(this);
        listView.setDividerHeight(dp(1));
        loadMoreButton = bigButton("加载更多", false);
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
            if (pos < mailItems.size()) openMail(mailItems.get(pos));
        });
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateSelectionBar();
        updateListStatus();
        if (reload) loadList(false);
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
        selectionBar.setBackgroundColor(Color.parseColor("#FFF3E0"));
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
        boolean unread = folder == FOLDER_INBOX && item.optInt("unread", 1) == 0;
        final long emailId = item.optLong("emailId", 0);
        final int normalBg = unread ? C_UNREAD_BG : C_BG;
        LinearLayout outer = row();
        outer.setPadding(dp(2), dp(8), dp(12), dp(8));
        outer.setBackgroundColor(selectedIds.contains(emailId)
                ? Color.parseColor("#D6E8FF") : normalBg);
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
                    ? Color.parseColor("#D6E8FF") : normalBg);
            updateSelectionBar();
        });
        outer.addView(check, new LinearLayout.LayoutParams(dp(48),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout rowLayout = column();
        rowLayout.setBackgroundColor(Color.TRANSPARENT);
        outer.addView(rowLayout, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String who;
        if (folder == FOLDER_SENT) {
            who = "发给：" + firstNonEmpty(optStr(item, "toEmail"), "（未知）");
        } else {
            String name = optStr(item, "name");
            String from = optStr(item, "sendEmail");
            who = name.isEmpty() ? from : name + " <" + from + ">";
            if (who.trim().isEmpty()) who = "（未知发件人）";
        }
        LinearLayout headRow = row();
        TextView whoView = text((unread ? "● 未读  " : "") + who, 16, unread, unread ? C_PRIMARY_DARK : C_TEXT);
        whoView.setSingleLine(true);
        whoView.setEllipsize(TextUtils.TruncateAt.END);
        headRow.addView(whoView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView dateView = text(formatListDate(optStr(item, "createTime")), 13, false, C_SECONDARY);
        headRow.addView(dateView);
        rowLayout.addView(headRow);

        String subject = optStr(item, "subject");
        if (subject.isEmpty()) subject = "（无主题）";
        TextView subjectView = text(subject, 18, true, C_TEXT);
        subjectView.setMaxLines(2);
        subjectView.setEllipsize(TextUtils.TruncateAt.END);
        rowLayout.addView(subjectView, matchWrapMargin(2));

        String code = optStr(item, "code");
        if (!code.isEmpty()) {
            rowLayout.addView(text("验证码：" + code, 18, true, C_PRIMARY_DARK), matchWrapMargin(2));
        }

        String summary = optStr(item, "summary");
        if (!summary.isEmpty()) {
            TextView sumView = text(summary, 15, false, C_SECONDARY);
            sumView.setMaxLines(2);
            sumView.setEllipsize(TextUtils.TruncateAt.END);
            rowLayout.addView(sumView, matchWrapMargin(2));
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
                    ? folderName() + "里没有邮件。点右上角「刷新」再看看。"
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
        StringBuilder p = new StringBuilder("/api/email/list?");
        try {
            if (folder == FOLDER_TRASH) {
                p.append("folder=trash");
                p.append("&emailId=").append(cursorId);
                p.append("&size=").append(PAGE_SIZE);
                if (cursorTime != null && !cursorTime.isEmpty()) {
                    p.append("&createTime=").append(URLEncoder.encode(cursorTime, "UTF-8"));
                }
            } else {
                p.append("accountId=").append(acc.accountId);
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
        executor.execute(() -> {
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
                        statusView.setText(plainError(fResult, "加载失败，请点「刷新」再试。"));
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

    private void showDetail(JSONObject mail, boolean fresh) {
        screen = "detail";
        detailMail = mail;
        Account acc = currentAccount();
        LinearLayout root = column();

        LinearLayout bar = row();
        bar.setBackgroundColor(C_PRIMARY);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        Button backBtn = barButton("← 返回");
        backBtn.setOnClickListener(v -> showList(false));
        bar.addView(backBtn);
        TextView barTitle = text(folderName(), 18, true, Color.WHITE);
        barTitle.setGravity(Gravity.CENTER);
        bar.addView(barTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(20));
        scroll.addView(body);

        String subject = optStr(mail, "subject");
        body.addView(text(subject.isEmpty() ? "（无主题）" : subject, 21, true, C_TEXT));

        String name = optStr(mail, "name");
        String from = optStr(mail, "sendEmail");
        body.addView(text("发件人：" + (name.isEmpty() ? from : name + " <" + from + ">"),
                16, false, C_TEXT), matchWrapMargin(10));
        String recipients = recipientText(mail);
        if (!recipients.isEmpty()) {
            body.addView(text("收件人：" + recipients, 16, false, C_TEXT), matchWrapMargin(4));
        }
        body.addView(text("时间：" + formatDetailDate(optStr(mail, "createTime")),
                16, false, C_SECONDARY), matchWrapMargin(4));
        String code = optStr(mail, "code");
        if (!code.isEmpty()) {
            body.addView(text("验证码：" + code, 21, true, C_PRIMARY_DARK), matchWrapMargin(10));
        }

        // Action buttons.
        LinearLayout actions = row();
        actions.setPadding(0, dp(12), 0, dp(4));
        if (folder == FOLDER_TRASH) {
            Button restoreBtn = bigButton("恢复这封邮件", true);
            restoreBtn.setOnClickListener(v -> restoreMail(mail));
            actions.addView(restoreBtn, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button purgeBtn = bigButton("彻底删除", false);
            purgeBtn.setTextColor(C_DANGER);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            pp.leftMargin = dp(10);
            purgeBtn.setOnClickListener(v -> confirm("彻底删除",
                    "彻底删除这封邮件？删了就找不回来了。", "彻底删除",
                    () -> deleteMail(mail, true)));
            actions.addView(purgeBtn, pp);
        } else {
            Button replyBtn = bigButton("回复", true);
            replyBtn.setOnClickListener(v -> showCompose(mail));
            actions.addView(replyBtn, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button deleteBtn = bigButton("删除", false);
            deleteBtn.setTextColor(C_DANGER);
            LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            dp2.leftMargin = dp(10);
            deleteBtn.setOnClickListener(v -> deleteMail(mail, false));
            actions.addView(deleteBtn, dp2);
        }
        body.addView(actions);

        // Translate button (only translates when tapped).
        final boolean[] showingTranslation = {false};
        Button translateBtn = bigButton(
                translatedForEmailId == mail.optLong("emailId", -2)
                        && !translatedBody.isEmpty() ? "看译文" : "翻译成中文", true);
        translateBtn.setTextSize(17);
        body.addView(translateBtn, matchWrapMargin(8));
        body.addView(text("英文邮件看不懂就点上面翻译。点翻译时，这封邮件的文字会发给谷歌翻译成中文；不点就不会发。",
                14, false, C_SECONDARY), matchWrapMargin(4));

        LinearLayout translationBox = column();
        translationBox.setBackgroundColor(C_LIGHT);
        translationBox.setPadding(dp(12), dp(10), dp(12), dp(12));
        translationBox.setVisibility(View.GONE);
        translationBox.addView(text("中文译文", 18, true, C_PRIMARY_DARK));
        TextView translatedSubjectView = text("", 18, true, C_TEXT);
        translationBox.addView(translatedSubjectView, matchWrapMargin(6));
        TextView translatedBodyView = text("", 18, false, C_TEXT);
        translatedBodyView.setTextIsSelectable(true);
        translationBox.addView(translatedBodyView, matchWrapMargin(8));
        body.addView(translationBox, matchWrapMargin(10));

        View divider = new View(this);
        divider.setBackgroundColor(C_BORDER);
        body.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout originalBox = column();
        body.addView(originalBox);

        String html = optStr(mail, "content");
        String plain = optStr(mail, "text");
        if (!html.trim().isEmpty()) {
            WebView web = new WebView(this);
            WebSettings ws = web.getSettings();
            ws.setJavaScriptEnabled(false);
            ws.setDomStorageEnabled(false);
            ws.setLoadWithOverviewMode(true);
            ws.setUseWideViewPort(true);
            ws.setTextZoom(115);
            ws.setDefaultFontSize(17);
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
            });
            String server = acc == null ? "" : acc.server;
            String fixed = html.replace("{{domain}}", server + "/");
            String wrapped = "<html><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                    + "<style>body{font-size:18px;line-height:1.55;color:#111;"
                    + "font-family:sans-serif;word-break:break-word;padding:4px;}"
                    + "img{max-width:100%!important;height:auto!important;}"
                    + "table{max-width:100%!important;}*{max-width:100%!important;}"
                    + "a{color:#1565C0;}</style></head><body>"
                    + fixed + "</body></html>";
            web.loadDataWithBaseURL(server + "/", wrapped, "text/html", "utf-8", null);
            LinearLayout.LayoutParams wp = matchWrapMargin(8);
            wp.height = dp(520);
            originalBox.addView(web, wp);
            originalBox.addView(text("正文可以双指放大看。点里面的链接会用浏览器打开。",
                    14, false, C_SECONDARY), matchWrapMargin(4));
        } else if (!plain.trim().isEmpty()) {
            TextView tv = text(plain, 18, false, C_TEXT);
            tv.setTextIsSelectable(true);
            originalBox.addView(tv, matchWrapMargin(10));
        } else {
            originalBox.addView(text("这封邮件没有正文。", 17, false, C_SECONDARY), matchWrapMargin(10));
        }

        JSONArray atts = mail.optJSONArray("attList");
        if (atts != null && atts.length() > 0) {
            body.addView(text("附件（" + atts.length() + " 个）", 17, true, C_TEXT),
                    matchWrapMargin(14));
            for (int i = 0; i < atts.length(); i++) {
                JSONObject att = atts.optJSONObject(i);
                if (att == null) continue;
                String fn = optStr(att, "filename");
                long size = att.optLong("size", 0);
                body.addView(text("📎 " + (fn.isEmpty() ? "附件" : fn)
                        + (size > 0 ? "（" + formatSize(size) + "）" : ""),
                        16, false, C_TEXT), matchWrapMargin(4));
            }
            body.addView(text("这一版 App 还不能下载附件，需要附件时请打开网页版邮箱。",
                    14, false, C_SECONDARY), matchWrapMargin(6));
        }

        translateBtn.setOnClickListener(v -> handleTranslateClick(mail, translateBtn,
                originalBox, translationBox, translatedSubjectView,
                translatedBodyView, showingTranslation));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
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

    private void handleTranslateClick(JSONObject mail, Button btn,
                                      LinearLayout originalBox,
                                      LinearLayout translationBox,
                                      TextView tSubjectView, TextView tBodyView,
                                      boolean[] showingTranslation) {
        long emailId = mail.optLong("emailId", -1);
        if (showingTranslation[0]) {
            showingTranslation[0] = false;
            translationBox.setVisibility(View.GONE);
            originalBox.setVisibility(View.VISIBLE);
            btn.setText("看译文");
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

    private void showTranslation(Button btn, LinearLayout originalBox,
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
        btn.setText("看原文");
    }

    private void startTranslation(JSONObject mail, Button btn,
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
        btn.setText("正在翻译…");
        executor.execute(() -> {
            googleTranslateFailed = false;
            myMemoryFailed = false;
            String[] result = translateSubjectAndBody(subject, fBody,
                    (done, total) -> mainHandler.post(() -> {
                        if (detailMail != null
                                && detailMail.optLong("emailId", -2) == emailId) {
                            btn.setText("正在翻译…（第 " + done + "/" + total + " 段）");
                        }
                    }));
            mainHandler.post(() -> {
                btn.setEnabled(true);
                if (result == null) {
                    btn.setText("翻译成中文");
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
                    btn.setText("看译文");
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
        screen = "compose";
        composeReturnToDetail = replyTo != null;
        Account acc = currentAccount();
        if (acc == null) {
            showAccountChooser();
            return;
        }
        LinearLayout root = column();
        LinearLayout bar = row();
        bar.setBackgroundColor(C_PRIMARY);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        Button backBtn = barButton("← 返回");
        backBtn.setOnClickListener(v -> onBackPressed());
        bar.addView(backBtn);
        TextView barTitle = text(replyTo == null ? "写信" : "回复", 18, true, Color.WHITE);
        barTitle.setGravity(Gravity.CENTER);
        bar.addView(barTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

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

        Button sendBtn = bigButton(replyTo == null ? "发送" : "发送回复", true);
        body.addView(sendBtn, matchWrapMargin(6));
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
                    sendBtn.setText(replyTo == null ? "发送" : "发送回复");
                    if (fr.ok()) {
                        toast("发送成功");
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
        setContentView(root);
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
