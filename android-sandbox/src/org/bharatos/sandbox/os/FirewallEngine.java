package org.bharatos.sandbox.os;

import android.content.SharedPreferences;
import android.net.Uri;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Local zero-telemetry firewall and domain policy engine for Bharat-OS.
 * Actively filters every request originating from Bharat Private Browser.
 */
public final class FirewallEngine {
    public static final class FirewallEvent {
        public final String timestamp;
        public final String host;
        public final boolean blocked;
        public final String reason;

        public FirewallEvent(String timestamp, String host, boolean blocked, String reason) {
            this.timestamp = timestamp;
            this.host = host;
            this.blocked = blocked;
            this.reason = reason;
        }
    }

    private static final String[] BUILTIN_TRACKERS = {
            "doubleclick.net",
            "googlesyndication.com",
            "google-analytics.com",
            "googletagmanager.com",
            "googleadservices.com",
            "adservice.google.com",
            "facebook.net",
            "connect.facebook.net",
            "pixel.facebook.com",
            "analytics.twitter.com",
            "ads-twitter.com",
            "ads.linkedin.com",
            "scorecardresearch.com",
            "quantserve.com",
            "taboola.com",
            "outbrain.com",
            "criteo.com",
            "hotjar.com",
            "mixpanel.com",
            "segment.io",
            "amplitude.com",
            "sentry.io",
            "bugsnag.com",
            "appsflyer.com",
            "adjust.com",
            "branch.io",
            "crashlytics.com",
            "advertising.com",
            "rubiconproject.com",
            "pubmatic.com",
            "adnxs.com",
            "openx.net",
            "smartadserver.com",
            "tiktokv.com",
            "byteoversea.com",
            "telemetry.mozilla.org",
            "vortex.data.microsoft.com"
    };

    private final SharedPreferences prefs;
    private final Set<String> customBlocklist = new HashSet<>();
    private final LinkedList<FirewallEvent> log = new LinkedList<>();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private boolean networkEnabled;
    private boolean blockTrackers;
    private boolean enforceHttps;
    private boolean javascriptEnabled;
    private int blockedCount;
    private int allowedCount;

    public FirewallEngine(SharedPreferences prefs) {
        this.prefs = prefs;
        // Default-deny network stance: user explicitly enables when browsing
        this.networkEnabled = prefs.getBoolean("fw_net_enabled", false);
        this.blockTrackers = prefs.getBoolean("fw_block_trackers", true);
        this.enforceHttps = prefs.getBoolean("fw_enforce_https", true);
        this.javascriptEnabled = prefs.getBoolean("fw_js_enabled", false);
        this.blockedCount = prefs.getInt("fw_blocked_count", 0);
        this.allowedCount = prefs.getInt("fw_allowed_count", 0);
        Set<String> saved = prefs.getStringSet("fw_custom_blocks", null);
        if (saved != null) customBlocklist.addAll(saved);
    }

    public synchronized boolean isNetworkEnabled() { return networkEnabled; }
    public synchronized boolean isBlockTrackers() { return blockTrackers; }
    public synchronized boolean isEnforceHttps() { return enforceHttps; }
    public synchronized boolean isJavascriptEnabled() { return javascriptEnabled; }
    public synchronized int getBlockedCount() { return blockedCount; }
    public synchronized int getAllowedCount() { return allowedCount; }

    public synchronized void setNetworkEnabled(boolean v) {
        networkEnabled = v;
        prefs.edit().putBoolean("fw_net_enabled", v).apply();
    }

    public synchronized void setBlockTrackers(boolean v) {
        blockTrackers = v;
        prefs.edit().putBoolean("fw_block_trackers", v).apply();
    }

    public synchronized void setEnforceHttps(boolean v) {
        enforceHttps = v;
        prefs.edit().putBoolean("fw_enforce_https", v).apply();
    }

    public synchronized void setJavascriptEnabled(boolean v) {
        javascriptEnabled = v;
        prefs.edit().putBoolean("fw_js_enabled", v).apply();
    }

    public synchronized void addCustomBlock(String domain) {
        String clean = domain == null ? "" : domain.trim().toLowerCase(Locale.US);
        if (clean.startsWith("https://")) clean = clean.substring(8);
        if (clean.startsWith("http://")) clean = clean.substring(7);
        int slash = clean.indexOf('/');
        if (slash > 0) clean = clean.substring(0, slash);
        if (!clean.isEmpty() && clean.contains(".")) {
            customBlocklist.add(clean);
            prefs.edit().putStringSet("fw_custom_blocks", new HashSet<>(customBlocklist)).apply();
        }
    }

    public synchronized void removeCustomBlock(String domain) {
        customBlocklist.remove(domain);
        prefs.edit().putStringSet("fw_custom_blocks", new HashSet<>(customBlocklist)).apply();
    }

    public synchronized List<String> getCustomBlocklist() {
        List<String> list = new ArrayList<>(customBlocklist);
        java.util.Collections.sort(list);
        return list;
    }

    public int getTotalRuleCount() {
        return BUILTIN_TRACKERS.length + customBlocklist.size();
    }

    public synchronized boolean evaluateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return false;
        if (rawUrl.startsWith("data:") || rawUrl.startsWith("about:blank")) return true;

        Uri uri;
        try {
            uri = Uri.parse(rawUrl);
        } catch (Exception e) {
            record("invalid-uri", true, "Malformed URL");
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);

        if (!networkEnabled) {
            record(host.isEmpty() ? rawUrl : host, true, "Global Firewall Kill-Switch");
            return false;
        }
        if (enforceHttps && !"https".equals(scheme)) {
            record(host.isEmpty() ? scheme : host, true, "Cleartext HTTP Blocked");
            return false;
        }
        if (blockTrackers && matchesDomain(host, BUILTIN_TRACKERS)) {
            record(host, true, "Telemetry/Tracker Rule");
            return false;
        }
        if (matchesDomain(host, customBlocklist.toArray(new String[0]))) {
            record(host, true, "User Block Rule");
            return false;
        }
        record(host, false, "HTTPS Allowed");
        return true;
    }

    private boolean matchesDomain(String host, String[] rules) {
        for (String r : rules) {
            if (host.equals(r) || host.endsWith("." + r)) return true;
        }
        return false;
    }

    private void record(String host, boolean blocked, String reason) {
        if (blocked) {
            blockedCount++;
            prefs.edit().putInt("fw_blocked_count", blockedCount).apply();
        } else {
            allowedCount++;
            prefs.edit().putInt("fw_allowed_count", allowedCount).apply();
        }
        log.addFirst(new FirewallEvent(timeFmt.format(new Date()), host, blocked, reason));
        while (log.size() > 60) {
            log.removeLast();
        }
    }

    public synchronized List<FirewallEvent> getEvents() {
        return new ArrayList<>(log);
    }

    public synchronized void clearEvents() {
        log.clear();
    }

    public synchronized List<String> getSampleTrackers() {
        return Arrays.asList(Arrays.copyOfRange(BUILTIN_TRACKERS, 0, Math.min(8, BUILTIN_TRACKERS.length)));
    }
}
