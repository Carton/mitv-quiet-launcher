package local.mitv.launcher;

public final class UpdatePolicyTest {
    private static int assertions;
    private static void check(boolean value) { assertions++; if (!value) throw new AssertionError("Update assertion " + assertions); }
    public static void main(String[] args) {
        check(UpdatePolicy.validTag("v0.9.0") && UpdatePolicy.validTag("v1.2.3"));
        check(!UpdatePolicy.validTag("0.9.0") && !UpdatePolicy.validTag("v0.9") && !UpdatePolicy.validTag("v0.9.0-rc1")
            && !UpdatePolicy.validTag("../v0.9.0") && !UpdatePolicy.validTag(null));
        check(UpdatePolicy.downloadUrl("v0.9.0").equals("https://github.com/Carton/mitv-quiet-launcher/releases/download/v0.9.0/quiet-tv.apk"));
        try { UpdatePolicy.downloadUrl("bad"); throw new AssertionError("Bad tag accepted"); }
        catch (IllegalArgumentException expected) { assertions++; }
        check("v0.9.0".equals(UpdatePolicy.tagFromLatestLocation("https://github.com/Carton/mitv-quiet-launcher/releases/tag/v0.9.0")));
        check(UpdatePolicy.tagFromLatestLocation("http://github.com/Carton/mitv-quiet-launcher/releases/tag/v0.9.0") == null);
        check(UpdatePolicy.tagFromLatestLocation("https://github.com.evil.example/Carton/mitv-quiet-launcher/releases/tag/v0.9.0") == null);
        check(UpdatePolicy.tagFromLatestLocation("https://user@github.com/Carton/mitv-quiet-launcher/releases/tag/v0.9.0") == null);
        check(UpdatePolicy.tagFromLatestLocation("https://github.com/Carton/mitv-quiet-launcher/releases/tag/v0.9.0?x=1") == null);
        check(UpdatePolicy.tagFromLatestLocation("https://github.com/Carton/other/releases/tag/v0.9.0") == null);
        check(UpdatePolicy.tagFromLatestLocation("https://github.com/Carton/mitv-quiet-launcher/releases/tag/v0.9.0-rc1") == null);
        check(UpdatePolicy.tagFromLatestLocation(null) == null);
        check(UpdatePolicy.compareVersions("0.8.9", "0.8.9") == 0);
        check(UpdatePolicy.compareVersions("0.9.0", "0.8.9") > 0 && UpdatePolicy.compareVersions("0.8.9", "0.9.0") < 0);
        check(UpdatePolicy.compareVersions("1.0", "1.0.0") == 0 && UpdatePolicy.compareVersions("0.9.10", "0.9.9") > 0);
        check(UpdatePolicy.isNewer("v0.9.0", "0.8.9") && !UpdatePolicy.isNewer("v0.8.9", "0.8.9") && !UpdatePolicy.isNewer("v0.8.8", "0.8.9"));
        check(!UpdatePolicy.isNewer("0.9.0", "0.8.9"));
        check(UpdatePolicy.isNewerArchive("0.8.10", "0.8.9") && UpdatePolicy.isNewerArchive("0.9.0", "0.8.9"));
        check(!UpdatePolicy.isNewerArchive("0.8.9", "0.8.9") && !UpdatePolicy.isNewerArchive("0.8.8", "0.8.9"));
        check(!UpdatePolicy.isNewerArchive("bad", "0.8.9") && !UpdatePolicy.isNewerArchive(null, "0.8.9"));
        try { UpdatePolicy.compareVersions("0.x.0", "1.0.0"); throw new AssertionError("Bad version accepted"); }
        catch (IllegalArgumentException expected) { assertions++; }
        check(UpdatePolicy.redirectTarget("https://release-assets.githubusercontent.com/github-production-release-asset/1?a=b") != null);
        check(UpdatePolicy.redirectTarget("https://github.com/Carton/mitv-quiet-launcher/releases/download/v0.9.0/quiet-tv.apk") != null);
        check(UpdatePolicy.redirectTarget("https://objects.githubusercontent.com/x") != null);
        check(UpdatePolicy.redirectTarget("http://release-assets.githubusercontent.com/x") == null);
        check(UpdatePolicy.redirectTarget("https://evil.example/x") == null);
        check(UpdatePolicy.redirectTarget("https://user@release-assets.githubusercontent.com/x") == null);
        check(UpdatePolicy.redirectTarget("https://release-assets.githubusercontent.com:444/x") == null);
        check(UpdatePolicy.redirectTarget("https://github.com.evil.example/x") == null);
        check(UpdatePolicy.redirectTarget(null) == null);
        System.out.println("PASS: " + assertions + " update policy assertions");
    }
}
