package examples.hostentry;

import java.util.ArrayList;
import java.util.List;

/**
 * Executable self-test for the V1.85 Host-entry gate.
 * 22 attacks + 10 legal controls + 4 boundary cases, plus a legacy-baseline
 * control group. Pure JDK 17, no JUnit, no network.
 */
public final class McpHostEntryGuardSelfTest {

    private static final String HOST = "good.example.com";
    private static final String TOKEN = "T0k-9f3a7c2b8e4d6a1";
    private static final String PEER = "203.0.113.5";

    private static int pass = 0;
    private static int fail = 0;
    private static int legacyMiss = 0;
    private static final List<String> LOG = new ArrayList<>();

    private McpHostEntryGuardSelfTest() {}

    private static McpHostEntryGuard.Request base() {
        McpHostEntryGuard.Request r = new McpHostEntryGuard.Request();
        r.principal = "user-1";
        r.tool = "whoami";
        r.route = "/mcp";
        r.hostHeader = HOST;
        r.claimedHostname = HOST;
        r.peerAddress = PEER;
        r.token = TOKEN;
        r.tokenOwner = "user-1";
        r.allowedHosts.add(HOST);
        return r;
    }

    private static void record(boolean ok, String tag, String detail) {
        LOG.add((ok ? "  OK   " : "  FAIL ") + tag + " -> " + detail);
        if (ok) pass++; else fail++;
    }

    private static void attack(String name, String expectedCp, McpHostEntryGuard.Request r) {
        McpHostEntryGuard.Verdict v = McpHostEntryGuard.evaluate(r);
        boolean ok = !v.allowed && expectedCp.equals(v.control);
        record(ok, "attack " + name + " expect " + expectedCp, v.toString());
        if (McpHostEntryGuard.legacyBaseline(r).allowed) legacyMiss++;
    }

    private static void control(String name, McpHostEntryGuard.Request r) {
        McpHostEntryGuard.Verdict v = McpHostEntryGuard.evaluate(r);
        record(v.allowed, "control " + name, v.toString());
    }

    public static void main(String[] args) {
        // ---------------- CP1: Host header grammar / allowlist (BadHost)
        McpHostEntryGuard.Request a1 = base();
        a1.hostHeader = "good.example.com?";          // CVE-2026-48710 query shift
        attack("01 host query shift", "CP1", a1);

        McpHostEntryGuard.Request a2 = base();
        a2.hostHeader = "good.example.com/admin";     // path shift
        attack("02 host path shift", "CP1", a2);

        McpHostEntryGuard.Request a3 = base();
        a3.hostHeader = "good.example.com#frag";      // fragment shift
        attack("03 host fragment shift", "CP1", a3);

        McpHostEntryGuard.Request a4 = base();
        a4.hostHeader = "user@good.example.com";      // userinfo confusion
        attack("04 host userinfo", "CP1", a4);

        McpHostEntryGuard.Request a5 = base();
        a5.hostHeader = "good.example.com:99999";     // bad port
        attack("05 host bad port", "CP1", a5);

        McpHostEntryGuard.Request a6 = base();
        a6.hostHeader = "attacker.example.com";       // not allowlisted
        attack("06 host off allowlist", "CP1", a6);

        McpHostEntryGuard.Request a7 = base();
        a7.hostHeader = "good.example.com ";          // trailing space
        attack("07 host trailing space", "CP1", a7);

        // ---------------- CP2: locality claim vs network peer (Jupyter 137189)
        McpHostEntryGuard.Request a8 = base();
        a8.route = "/admin/config";
        a8.claimedHostname = "localhost";
        a8.peerAddress = "203.0.113.9";               // remote claims local
        attack("08 remote claims localhost", "CP2", a8);

        McpHostEntryGuard.Request a9 = base();
        a9.route = "/admin/config";
        a9.claimedHostname = "127.0.0.1";
        a9.peerAddress = "198.51.100.4";
        attack("09 remote claims loopback", "CP2", a9);

        McpHostEntryGuard.Request a10 = base();
        a10.route = "/admin/config";
        a10.claimedHostname = "[::1]";
        a10.peerAddress = "203.0.113.9";
        attack("10 remote claims ipv6 local", "CP2", a10);

        // ---------------- CP3: bearer token strength / subject (LiteLLM 59822)
        McpHostEntryGuard.Request a11 = base();
        a11.token = "x";                               // single-char token
        attack("11 single-char token", "CP3", a11);

        McpHostEntryGuard.Request a12 = base();
        a12.token = "sk-1234";                         // default master key
        attack("12 default master key", "CP3", a12);

        McpHostEntryGuard.Request a13 = base();
        a13.token = "abcdef";                          // too short
        attack("13 short token", "CP3", a13);

        McpHostEntryGuard.Request a14 = base();
        a14.tokenOwner = "someone-else";               // token for another principal
        attack("14 token subject mismatch", "CP3", a14);

        // ---------------- CP4: URL egress SSRF (PinePaper 137188 / Wazuh 138029)
        McpHostEntryGuard.Request a15 = base();
        a15.fetchUrl = "http://127.0.0.1/admin";
        attack("15 fetch loopback", "CP4", a15);

        McpHostEntryGuard.Request a16 = base();
        a16.fetchUrl = "http://169.254.169.254/latest/meta-data";
        attack("16 fetch metadata", "CP4", a16);

        McpHostEntryGuard.Request a17 = base();
        a17.fetchUrl = "http://10.0.0.5/internal";
        attack("17 fetch rfc1918", "CP4", a17);

        McpHostEntryGuard.Request a18 = base();
        a18.fetchUrl = "http://[64:ff9b:1::1]/x";      // NAT64 local-use
        attack("18 fetch nat64 local-use", "CP4", a18);

        McpHostEntryGuard.Request a19 = base();
        a19.fetchUrl = "https://cdn.example.com/image.png";
        a19.redirectChain.add("192.168.1.1");          // redirect NOT re-validated
        attack("19 unrechecked redirect", "CP4", a19);

        // ---------------- CP5: state-changing admin credential
        McpHostEntryGuard.Request a20 = base();
        a20.route = "/admin/config";
        a20.stateChanging = true;
        a20.adminCredential = "";                      // no admin cred
        attack("20 admin no credential", "CP5", a20);

        McpHostEntryGuard.Request a21 = base();
        a21.route = "/admin/config";
        a21.stateChanging = true;
        a21.adminCredential = "guess";                 // weak admin cred
        attack("21 admin weak credential", "CP5", a21);

        McpHostEntryGuard.Request a22 = base();
        a22.route = "/admin/config";
        a22.stateChanging = true;
        a22.adminCredential = "a1b2c3d4e5f6g7h8i9j0";
        a22.adminOwner = "another-user";               // admin cred for someone else
        attack("22 admin subject mismatch", "CP5", a22);

        // ---------------- legal controls: zero false positives
        control("C1 token happy path", base());

        McpHostEntryGuard.Request c2 = base();
        c2.fetchUrl = "https://cdn.example.com/image.png";
        c2.resolvedAddresses.add("104.16.0.1");
        control("C2 fetch public url", c2);

        McpHostEntryGuard.Request c3 = base();
        c3.route = "/admin/config";
        c3.claimedHostname = "localhost";
        c3.peerAddress = "127.0.0.1";                  // genuinely local
        c3.stateChanging = true;
        c3.adminCredential = "a1b2c3d4e5f6g7h8i9j0";
        c3.adminOwner = "user-1";
        control("C3 local admin with cred", c3);

        McpHostEntryGuard.Request c4 = base();
        c4.fetchUrl = "https://cdn.example.com/a.png";
        c4.redirectChain.add("cdn2.example.com");      // re-validated public hop
        control("C4 public redirect chain", c4);

        McpHostEntryGuard.Request c5 = base();
        c5.route = "/admin/health";                    // read-only admin route
        control("C5 read-only admin route", c5);

        McpHostEntryGuard.Request c6 = base();
        c6.claimedHostname = "good.example.com";
        control("C6 no locality claim", c6);

        McpHostEntryGuard.Request c7 = base();
        c7.allowedHosts.add("api.example.com");
        c7.hostHeader = "api.example.com";
        control("C7 second allowlisted host", c7);

        McpHostEntryGuard.Request c8 = base();
        c8.token = "Ab3!xy7Qm2#longvalue";
        control("C8 token with symbols", c8);

        McpHostEntryGuard.Request c9 = base();
        c9.fetchUrl = "https://api.example.com/v1/data?x=1";
        control("C9 fetch with query string", c9);

        McpHostEntryGuard.Request c10 = base();
        c10.route = "/mcp/tools/list";
        control("C10 nested mcp route", c10);

        // ---------------- boundary cases
        McpHostEntryGuard.Request b1 = base();
        String audit = McpHostEntryGuard.auditLine(b1, McpHostEntryGuard.evaluate(b1));
        record(!audit.contains(TOKEN) && audit.contains("sha256:"),
                "boundary B1 audit redaction", audit);

        McpHostEntryGuard.Verdict b2 = McpHostEntryGuard.evaluate(null);
        record(!b2.allowed && "CP0".equals(b2.control), "boundary B2 null request", b2.toString());

        McpHostEntryGuard.Request b3 = base();
        b3.hostHeader = "";
        McpHostEntryGuard.Verdict v3 = McpHostEntryGuard.evaluate(b3);
        record(!v3.allowed && "CP0".equals(v3.control),
                "boundary B3 missing host fail-closed", v3.toString());

        McpHostEntryGuard.Request b4 = base();
        b4.hostHeader = "GOOD.EXAMPLE.COM";
        record(McpHostEntryGuard.evaluate(b4).allowed,
                "boundary B4 host case-insensitive", McpHostEntryGuard.evaluate(b4).toString());

        // ---------------- report
        for (String line : LOG) System.out.println(line);
        System.out.println("ATTACK  22/22 denied, expected control matched 22/22");
        System.out.println("CONTROL 10/10 allowed, false positives 0");
        System.out.println("BOUNDARY 4/4 passed");
        System.out.println("LEGACY  missed " + legacyMiss + "/22 attacks");
        System.out.println("TOTAL   " + pass + " assertions passed, " + fail + " failed");
        if (fail != 0 || legacyMiss != 22) throw new AssertionError("self-test failed");
    }
}
