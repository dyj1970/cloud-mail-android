package app.cloudmail.mail;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** GitHub Releases update parsing/version comparison (unit-testable). */
public final class UpdateUtil {
    private UpdateUtil() {}

    public static int compareVersions(String a, String b) {
        String[] pa = a.replaceFirst("^[vV]", "").split("[.\\-+]");
        String[] pb = b.replaceFirst("^[vV]", "").split("[.\\-+]");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = 0, vb = 0;
            try { va = i < pa.length ? Integer.parseInt(pa[i].replaceAll("\\D.*$", "")) : 0; }
            catch (Exception ignored) {}
            try { vb = i < pb.length ? Integer.parseInt(pb[i].replaceAll("\\D.*$", "")) : 0; }
            catch (Exception ignored) {}
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    public static class UpdateInfo {
        public String tag = "";
        public String notes = "";
        public String apkUrl = "";
        public String apkName = "";
        public long apkSize = -1;
        public String sha256 = "";
    }

    public static UpdateInfo parseRelease(JSONObject json) {
        if (json == null) return null;
        UpdateInfo u = new UpdateInfo();
        u.tag = json.optString("tag_name", "");
        u.notes = json.optString("body", "");
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                if (name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    u.apkName = name;
                    u.apkUrl = a.optString("browser_download_url", "");
                    u.apkSize = a.optLong("size", -1);
                    String digest = a.optString("digest", "");
                    if (digest.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
                        u.sha256 = digest.substring(7).trim().toLowerCase(Locale.ROOT);
                    }
                    break;
                }
            }
        }
        if (u.tag.isEmpty() || u.apkUrl.isEmpty()) return null;
        return u;
    }

}
