package local.mitv.launcher;

import java.net.URI;
import java.util.Locale;

/** Pure-Java rules for the fixed GitHub Releases update source; no Android dependencies. */
final class UpdatePolicy {
    static final String LATEST_URL = "https://github.com/Carton/mitv-quiet-launcher/releases/latest";
    static final String DOWNLOAD_BASE = "https://github.com/Carton/mitv-quiet-launcher/releases/download/";
    static final String ASSET_NAME = "quiet-tv.apk";
    static final long MAX_APK_BYTES = 64L * 1024 * 1024;
    static final int MAX_REDIRECTS = 5;

    private UpdatePolicy() {}

    static boolean validTag(String tag) {
        return tag != null && tag.matches("v\\d{1,6}\\.\\d{1,6}\\.\\d{1,6}");
    }

    static String tagFromLatestLocation(String location) {
        if (location == null) return null;
        try {
            URI uri = new URI(location);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || uri.getPort() != -1 || uri.getRawQuery() != null || uri.getRawFragment() != null) return null;
            if (!"github.com".equalsIgnoreCase(uri.getHost())) return null;
            String prefix = "/Carton/mitv-quiet-launcher/releases/tag/";
            String path = uri.getRawPath();
            if (path == null || !path.startsWith(prefix)) return null;
            String tag = path.substring(prefix.length());
            return validTag(tag) ? tag : null;
        } catch (Exception error) { return null; }
    }

    static String downloadUrl(String tag) {
        if (!validTag(tag)) throw new IllegalArgumentException("Invalid release tag");
        return DOWNLOAD_BASE + tag + "/" + ASSET_NAME;
    }

    static boolean allowedHost(String host) {
        if (host == null) return false;
        String value = host.toLowerCase(Locale.ROOT);
        return value.equals("github.com") || value.equals("release-assets.githubusercontent.com")
            || value.equals("objects.githubusercontent.com");
    }

    static String redirectTarget(String location) {
        if (location == null) return null;
        try {
            URI uri = new URI(location);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null) return null;
            if (uri.getPort() != -1 && uri.getPort() != 443) return null;
            if (!allowedHost(uri.getHost())) return null;
            return uri.toASCIIString();
        } catch (Exception error) { return null; }
    }

    static int compareVersions(String left, String right) {
        long[] a = version(left), b = version(right);
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    static boolean isNewer(String latestTag, String installedVersion) {
        if (!validTag(latestTag)) return false;
        return compareVersions(latestTag.substring(1), installedVersion) > 0;
    }

    /** Compares a package archive's versionName (without a leading v) with the installed version. */
    static boolean isNewerArchive(String archiveVersion, String installedVersion) {
        if (archiveVersion == null || installedVersion == null) return false;
        try {
            return compareVersions(archiveVersion, installedVersion) > 0;
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    private static long[] version(String value) {
        if (value == null) throw new IllegalArgumentException("Missing version");
        String text = value.startsWith("v") ? value.substring(1) : value;
        String[] parts = text.split("\\.", -1);
        if (parts.length < 1 || parts.length > 4) throw new IllegalArgumentException("Invalid version");
        long[] numbers = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 6) throw new IllegalArgumentException("Invalid version");
            for (int c = 0; c < parts[i].length(); c++) {
                char digit = parts[i].charAt(c);
                if (digit < '0' || digit > '9') throw new IllegalArgumentException("Invalid version");
            }
            numbers[i] = Long.parseLong(parts[i]);
        }
        return numbers;
    }
}
