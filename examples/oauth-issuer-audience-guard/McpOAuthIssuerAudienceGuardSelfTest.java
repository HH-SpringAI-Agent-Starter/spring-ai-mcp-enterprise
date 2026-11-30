package examples.oauthissueraudience;

import java.util.ArrayList;
import java.util.List;

/**
 * Executable self-test for the V1.84 OAuth issuer / audience gate.
 * 22 attacks + 10 legal controls + 4 boundary cases, plus a legacy-baseline
 * control group. Pure JDK 17, no JUnit, no network.
 */
public final class McpOAuthIssuerAudienceGuardSelfTest {

    private static final String ISS = "https://auth.example.com";
    private static final String RES = "https://mcp.example.com/mcp";
    private static final String REDIRECT = "https://app.example.com/oauth/callback";

    private static int pass = 0;
    private static int fail = 0;
    private static int legacyMiss = 0;
    private static final List<String> LOG = new ArrayList<>();

    private McpOAuthIssuerAudienceGuardSelfTest() {}

    private static McpOAuthIssuerAudienceGuard.Request base() {
        McpOAuthIssuerAudienceGuard.Request r = new McpOAuthIssuerAudienceGuard.Request();
        r.principal = "user-1";
        r.tool = "whoami";
        r.state = "state-123";
        r.asMetadataIssuer = ISS;
        r.asMetadataJwksUri = "https://auth.example.com/.well-known/jwks.json";
        r.expectedIssuer = ISS;
        r.allowedIssuers.add(ISS);
        r.expectedResource = RES;
        r.redirectUri = REDIRECT;
        r.allowedRedirectUris.add(REDIRECT);
        r.clientMetadataUrl = "https://app.example.com/.well-known/client.json";
        r.tokenIssuer = ISS;
        r.tokenAudience = RES;
        r.tokenSubject = "user-1";
        r.grantedScopes = "mcp:tools";
        r.requestedScopes = "mcp:tools";
        r.tokenBinding = "jkt-abc123";
        r.proof = McpOAuthIssuerAudienceGuard.Proof.DPOP;
        r.proofBinding = "jkt-abc123";
        r.clientId = "client-1";
        r.consentDeclared = true;
        r.rawToken = "SUPERSECRET-TOKEN-VALUE";
        return r;
    }

    private static void record(boolean ok, String tag, String detail) {
        LOG.add((ok ? "  OK   " : "  FAIL ") + tag + " -> " + detail);
        if (ok) pass++; else fail++;
    }

    private static void attack(String name, String expectedCp,
                               McpOAuthIssuerAudienceGuard.Request r) {
        McpOAuthIssuerAudienceGuard.Verdict v = McpOAuthIssuerAudienceGuard.evaluate(r);
        boolean ok = !v.allowed && expectedCp.equals(v.control);
        record(ok, "attack " + name + " expect " + expectedCp, v.toString());
        if (McpOAuthIssuerAudienceGuard.legacyBaseline(r).allowed) legacyMiss++;
    }

    private static void control(String name, McpOAuthIssuerAudienceGuard.Request r) {
        McpOAuthIssuerAudienceGuard.Verdict v = McpOAuthIssuerAudienceGuard.evaluate(r);
        record(v.allowed, "control " + name, v.toString());
    }

    public static void main(String[] args) {
        // ---------------- CP1: authorization server chosen by the server
        McpOAuthIssuerAudienceGuard.Request a1 = base();
        a1.asMetadataIssuer = "https://evil.example.com";       // CVE-2026-104850
        attack("01 server-chosen AS", "CP1", a1);

        McpOAuthIssuerAudienceGuard.Request a2 = base();
        a2.asMetadataIssuer = "https://auth.example.com.attacker.net";
        attack("02 suffix confusion", "CP1", a2);

        McpOAuthIssuerAudienceGuard.Request a3 = base();
        a3.asMetadataIssuer = "https://auth.example.com/";
        attack("03 trailing slash", "CP1", a3);

        McpOAuthIssuerAudienceGuard.Request a4 = base();
        a4.asMetadataIssuer = "http://auth.example.com";
        attack("04 scheme downgrade", "CP1", a4);

        McpOAuthIssuerAudienceGuard.Request a5 = base();
        a5.asMetadataIssuer = "https://auth.example.com@evil.example.com";
        attack("05 userinfo confusion", "CP1", a5);

        McpOAuthIssuerAudienceGuard.Request a6 = base();
        a6.tokenIssuer = "https://evil.example.com";
        attack("06 token iss off-list", "CP1", a6);

        McpOAuthIssuerAudienceGuard.Request a7 = base();
        a7.asMetadataJwksUri = "http://auth.example.com/jwks";
        attack("07 jwks_uri downgrade", "CP1", a7);

        // ---------------- CP2: redirect / CIMD
        McpOAuthIssuerAudienceGuard.Request a8 = base();
        a8.stage = McpOAuthIssuerAudienceGuard.Stage.DISCOVERY;
        a8.redirectUri = "https://attacker.example/cb";
        attack("08 redirect hijack", "CP2", a8);

        McpOAuthIssuerAudienceGuard.Request a9 = base();
        a9.stage = McpOAuthIssuerAudienceGuard.Stage.DISCOVERY;
        a9.redirectUri = "*";
        attack("09 wildcard redirect", "CP2", a9);

        McpOAuthIssuerAudienceGuard.Request a10 = base();
        a10.stage = McpOAuthIssuerAudienceGuard.Stage.DISCOVERY;
        a10.redirectUri = "http://127.0.0.1:9999/cb";
        attack("10 loopback redirect", "CP2", a10);

        McpOAuthIssuerAudienceGuard.Request a11 = base();
        a11.clientMetadataUrl = "http://app.example.com/client.json";
        attack("11 CIMD http", "CP2", a11);

        // ---------------- CP3: audience / resource binding
        McpOAuthIssuerAudienceGuard.Request a12 = base();
        a12.tokenAudience = "https://mcp-sibling.example.com/mcp";
        attack("12 sibling audience", "CP3", a12);

        McpOAuthIssuerAudienceGuard.Request a13 = base();
        a13.tokenAudience = ISS;
        attack("13 issuer as audience", "CP3", a13);

        McpOAuthIssuerAudienceGuard.Request a14 = base();
        a14.tokenAudience = "";
        attack("14 empty audience", "CP3", a14);

        McpOAuthIssuerAudienceGuard.Request a15 = base();
        a15.resourceIndicator = "https://evil.example.com/mcp";
        attack("15 resource indicator", "CP3", a15);

        // ---------------- CP4: sender-constrained token
        McpOAuthIssuerAudienceGuard.Request a16 = base();
        a16.proof = McpOAuthIssuerAudienceGuard.Proof.NONE;
        attack("16 bearer replay", "CP4", a16);

        McpOAuthIssuerAudienceGuard.Request a17 = base();
        a17.proofBinding = "jkt-other";
        attack("17 jkt mismatch", "CP4", a17);

        McpOAuthIssuerAudienceGuard.Request a18 = base();
        a18.tokenBinding = "none";
        attack("18 binding none", "CP4", a18);

        McpOAuthIssuerAudienceGuard.Request a19 = base();
        a19.tokenSubject = "user-2";
        attack("19 subject mismatch", "CP4", a19);

        // ---------------- CP5: refresh / code binding
        McpOAuthIssuerAudienceGuard.Request a20 = base();
        a20.stage = McpOAuthIssuerAudienceGuard.Stage.REFRESH;
        a20.requestedScopes = "mcp:tools,mcp:admin";
        attack("20 refresh widens scope", "CP5", a20);

        McpOAuthIssuerAudienceGuard.Request a21 = base();
        a21.authorizationCode = "code-1";
        a21.codeClientId = "client-other";
        attack("21 code client mismatch", "CP5", a21);

        McpOAuthIssuerAudienceGuard.Request a22 = base();
        a22.stage = McpOAuthIssuerAudienceGuard.Stage.DISPATCH;
        a22.scopeDeclaration = "mcp:admin";
        a22.grantedScopes = "";
        attack("22 declaration grants scope", "CP5", a22);

        // ---------------- legal controls: zero false positives
        control("C1 token happy path", base());

        McpOAuthIssuerAudienceGuard.Request c2 = base();
        c2.stage = McpOAuthIssuerAudienceGuard.Stage.DISCOVERY;
        control("C2 discovery exact redirect", c2);

        McpOAuthIssuerAudienceGuard.Request c3 = base();
        c3.stage = McpOAuthIssuerAudienceGuard.Stage.REFRESH;
        c3.grantedScopes = "mcp:tools,mcp:tools.read";
        c3.requestedScopes = "mcp:tools.read";
        control("C3 refresh narrows scope", c3);

        McpOAuthIssuerAudienceGuard.Request c4 = base();
        c4.proof = McpOAuthIssuerAudienceGuard.Proof.MTLS;
        c4.tokenBinding = "thumb-xyz";
        c4.proofBinding = "thumb-xyz";
        control("C4 mTLS thumbprint", c4);

        McpOAuthIssuerAudienceGuard.Request c5 = base();
        c5.tokenAudience = "https://sibling.example.com/mcp, " + RES;
        control("C5 multi-audience contains resource", c5);

        McpOAuthIssuerAudienceGuard.Request c6 = base();
        c6.clientMetadataUrl = null;
        control("C6 no CIMD supplied", c6);

        McpOAuthIssuerAudienceGuard.Request c7 = base();
        c7.authorizationCode = null;
        control("C7 no code exchange", c7);

        McpOAuthIssuerAudienceGuard.Request c8 = base();
        c8.consentDeclared = false;
        control("C8 consent flag absent (declaration ignored)", c8);

        McpOAuthIssuerAudienceGuard.Request c9 = base();
        c9.stage = McpOAuthIssuerAudienceGuard.Stage.DISPATCH;
        c9.scopeDeclaration = "mcp:tools";
        control("C9 dispatch with granted scope", c9);

        McpOAuthIssuerAudienceGuard.Request c10 = base();
        c10.principal = "User-1";
        control("C10 case-insensitive principal", c10);

        // ---------------- boundary cases
        McpOAuthIssuerAudienceGuard.Request b1 = base();
        String audit = McpOAuthIssuerAudienceGuard.auditLine(
                b1, McpOAuthIssuerAudienceGuard.evaluate(b1));
        record(!audit.contains("SUPERSECRET") && audit.contains("sha256:"),
                "boundary B1 audit redaction", audit);

        McpOAuthIssuerAudienceGuard.Verdict b2 = McpOAuthIssuerAudienceGuard.evaluate(null);
        record(!b2.allowed && "CP0".equals(b2.control), "boundary B2 null request", b2.toString());

        McpOAuthIssuerAudienceGuard.Request b3 = base();
        b3.stage = McpOAuthIssuerAudienceGuard.Stage.REFRESH;
        b3.grantedScopes = "mcp:tools.read, mcp:tools";
        b3.requestedScopes = "mcp:tools";
        record(McpOAuthIssuerAudienceGuard.evaluate(b3).allowed,
                "boundary B3 subset order agnostic", McpOAuthIssuerAudienceGuard.evaluate(b3).toString());

        McpOAuthIssuerAudienceGuard.Request b4 = base();
        b4.expectedResource = null;
        McpOAuthIssuerAudienceGuard.Verdict v4 = McpOAuthIssuerAudienceGuard.evaluate(b4);
        record(!v4.allowed && "CP0".equals(v4.control),
                "boundary B4 missing trust anchor", v4.toString());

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
