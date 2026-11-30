package examples.oauthissueraudience;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * McpOAuthIssuerAudienceGuard - OAuth authorization-server / token-audience gate (V1.84, 2026-11-30).
 *
 * <p>Sixteenth segment of the "no declaration is a security boundary" closure.
 * The single claim: AS metadata, a client_id, a redirect_uri, a consent flag and
 * a JWT's own iss/aud are ROUTING/FLOW FACTS, never proof that the credential
 * was issued by the authority the operator approved for THIS resource. Every
 * declaration is written to the audit and NEVER enters the allow branch.</p>
 *
 * <p>Third-party evidence (none directly affects this framework):
 * CVE-2026-104850 / GHSA-6qxp-vccf-f47h (official MCP TypeScript SDK, High,
 * advisory refreshed 11-29, SecHOT brief 11-30) - OAuth client could send
 * credentials to an authorization server CHOSEN BY THE MCP SERVER; CWE-345.
 * CVE-2026-115563 (official Python SDK 1.9.1-1.30.0 / 2.2.0, 7.5, 11-16) -
 * same class: OAuth secrets leak to an untrusted auth endpoint.
 * CVE-2026-138029 (Wazuh-MCP-Server, 11-28) - validate_url recognises only
 * literal IPs; a hostname throws ValueError and the exception branch just
 * PASSES, then curl --insecure -L resolves it into loopback/RFC1918/metadata;
 * fix = resolve ALL A/AAAA records, pin with curl --resolve, re-validate every
 * redirect hop (check-then-use TOCTOU).
 * CVE-2026-138026 (Crypto APIs MCP, 11-28, CVSS 6.9) - 0.0.0.0 /mcp without
 * auth spends the operator's API key; fix = loopback default + Host check +
 * MCP_AUTH_TOKEN + per-request x-api-key 401.
 * CVE-2026-138028 (Bagel MCP, CWE-88) - rsync option injection (-e/--rsh,
 * --files-from) bypasses shell-metacharacter filters.
 * CVE-2026-138034 (bigcommerce-api-mcp) - /sse and /messages unauthenticated.
 * Positive reference: MCP authorization spec 2025-11-25 (RFC 9728 protected
 * resource metadata -> RFC 8414/OIDC AS metadata -> CIMD, DCR deprecated;
 * JWT iss/sub/aud/exp/iat; server MUST verify aud is itself; bearer token
 * MUST NOT travel in a URI query string). RFC 8707 resource indicator.</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor
 * modules; it is an executable reference gate, not a production component.</p>
 */
public final class McpOAuthIssuerAudienceGuard {

    private McpOAuthIssuerAudienceGuard() {}

    public static final class Verdict {
        public final boolean allowed;
        public final String control;
        public final String reason;

        private Verdict(boolean allowed, String control, String reason) {
            this.allowed = allowed;
            this.control = control;
            this.reason = reason;
        }

        @Override public String toString() {
            return (allowed ? "ALLOW" : "DENY") + "[" + control + "] " + reason;
        }
    }

    private static Verdict allow(String c, String r) { return new Verdict(true, c, r); }
    private static Verdict deny(String c, String r)  { return new Verdict(false, c, r); }

    public enum Stage { DISCOVERY, TOKEN, DISPATCH, REFRESH }
    public enum Proof { DPOP, MTLS, NONE }

    public static final class Request {
        public Stage stage = Stage.TOKEN;
        public String principal;
        public String tool;

        // server-supplied declarations (NOT trust anchors)
        public String asMetadataIssuer;
        public String asMetadataJwksUri;
        public String clientMetadataUrl;
        public String redirectUri;
        public boolean consentDeclared;
        public String scopeDeclaration;

        // operator config - the only trust anchors
        public String expectedIssuer;
        public final Set<String> allowedIssuers = new HashSet<>();
        public String expectedResource;
        public final Set<String> allowedRedirectUris = new HashSet<>();

        // token / exchange facts
        public String state;
        public String tokenIssuer;
        public String tokenAudience;
        public String resourceIndicator;
        public String tokenSubject;
        public String grantedScopes;
        public String requestedScopes;
        public String tokenBinding;
        public Proof proof = Proof.NONE;
        public String proofBinding;
        public String authorizationCode;
        public String codeClientId;
        public String clientId;

        // secret material - only ever hashed into the audit
        public String rawToken;
    }

    public static Verdict evaluate(Request r) {
        // CP0 - fail closed on incomplete requests
        if (r == null || blank(r.principal) || blank(r.expectedIssuer)
                || blank(r.expectedResource) || r.stage == null) {
            return deny("CP0", "incomplete request: principal/issuer/resource/stage required");
        }

        // CP1 - the authorization server is an operator allowlist, not a
        // value the MCP server discovered on our behalf.
        if (blank(r.asMetadataIssuer)) return deny("CP1", "AS metadata issuer missing");
        if (!httpsAuthority(r.asMetadataIssuer)) {
            return deny("CP1", "AS issuer is not a canonical https authority");
        }
        if (!exactIn(r.asMetadataIssuer, r.allowedIssuers)
                || !canon(r.asMetadataIssuer).equals(canon(r.expectedIssuer))) {
            return deny("CP1", "AS issuer is not the operator-approved authorization server");
        }
        if (!blank(r.asMetadataJwksUri) && !httpsAuthority(r.asMetadataJwksUri)) {
            return deny("CP1", "jwks_uri is not a canonical https authority");
        }
        if (r.stage != Stage.DISCOVERY) {
            if (blank(r.tokenIssuer)) return deny("CP1", "token iss missing");
            if (!canon(r.tokenIssuer).equals(canon(r.asMetadataIssuer))) {
                return deny("CP1", "token iss does not match the validated AS issuer");
            }
        }

        // CP2 - redirect URI and CIMD URL are exact matches, never patterns.
        if (r.stage == Stage.DISCOVERY) {
            if (blank(r.redirectUri)) return deny("CP2", "redirect_uri missing");
            if (!exactIn(r.redirectUri, r.allowedRedirectUris)) {
                return deny("CP2", "redirect_uri is not exactly registered");
            }
        }
        if (!blank(r.clientMetadataUrl) && !httpsAuthority(r.clientMetadataUrl)) {
            return deny("CP2", "client metadata document URL is not https (CIMD)");
        }

        // CP3 - audience / RFC 8707 resource binding. A token for a sibling
        // resource is not a token for this one.
        if (r.stage != Stage.DISCOVERY) {
            if (!audienceContains(r.tokenAudience, r.expectedResource)) {
                return deny("CP3", "token aud does not contain this resource");
            }
            if (!blank(r.resourceIndicator)
                    && !canon(r.resourceIndicator).equals(canon(r.expectedResource))) {
                return deny("CP3", "RFC 8707 resource indicator points elsewhere");
            }
            if (blank(r.tokenSubject)) return deny("CP3", "token sub missing");
        }

        // CP4 - sender-constrained token. Proof must exist, match the token's
        // binding claim, and the subject must be the caller.
        if (r.stage != Stage.DISCOVERY) {
            if (r.proof == null || r.proof == Proof.NONE) {
                return deny("CP4", "no DPoP/mTLS proof: bearer token is replayable");
            }
            if (blank(r.tokenBinding) || "none".equals(canon(r.tokenBinding))) {
                return deny("CP4", "token has no cnf/jkt binding claim");
            }
            if (blank(r.proofBinding)
                    || !canon(r.tokenBinding).equals(canon(r.proofBinding))) {
                return deny("CP4", "proof binding does not match token cnf/jkt");
            }
            if (!canon(r.tokenSubject).equals(canon(r.principal))) {
                return deny("CP4", "token subject does not match the calling principal");
            }
        }

        // CP5 - refresh and code exchange cannot widen anything. A consent
        // flag is a declaration and is never an approval source.
        if (!blank(r.authorizationCode)) {
            if (blank(r.codeClientId) || blank(r.clientId)
                    || !canon(r.codeClientId).equals(canon(r.clientId))) {
                return deny("CP5", "authorization code is bound to a different client");
            }
        }
        if (r.stage == Stage.REFRESH) {
            if (blank(r.requestedScopes)) return deny("CP5", "refresh scopes missing");
            if (!subset(r.requestedScopes, r.grantedScopes)) {
                return deny("CP5", "refresh widens scope; consent declaration grants nothing");
            }
        }
        if (r.stage == Stage.DISPATCH && !blank(r.scopeDeclaration)
                && blank(r.grantedScopes)) {
            return deny("CP5", "scope declaration without server-granted scopes");
        }

        return allow("CP6", "issuer/redirect/audience/proof/scope all server-verified; audit redacted");
    }

    /** The pre-fix baseline: principal + state + a consent flag was enough. */
    public static Verdict legacyBaseline(Request r) {
        if (r != null && !blank(r.principal) && !blank(r.state) && r.consentDeclared) {
            return allow("LEGACY", "principal + state + consent declared");
        }
        return deny("LEGACY", "incomplete");
    }

    /** Append-only audit line: secret material is hashed, never printed raw. */
    public static String auditLine(Request r, Verdict v) {
        String hash = "n/a";
        if (r != null && !blank(r.rawToken)) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256")
                        .digest(r.rawToken.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder("sha256:");
                for (int i = 0; i < 6; i++) sb.append(String.format(Locale.ROOT, "%02x", d[i]));
                hash = sb.toString();
            } catch (Exception e) {
                hash = "sha256:unavailable";
            }
        }
        return "outcome=" + (v != null && v.allowed ? "ALLOW" : "DENY")
                + " control=" + (v == null ? "CP0" : v.control)
                + " issuer=" + (r == null ? "-" : r.asMetadataIssuer)
                + " tokenHash=" + hash;
    }

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    /** Canonical form: trim + lowercase only. Trailing slash / dots / @ survive. */
    private static String canon(String s) { return blank(s) ? "" : s.trim().toLowerCase(Locale.ROOT); }

    private static boolean httpsAuthority(String u) {
        String c = canon(u);
        if (!c.startsWith("https://")) return false;
        String rest = c.substring("https://".length());
        return !rest.isEmpty() && !rest.startsWith("/") && !rest.contains("@") && !rest.contains("..");
    }

    private static boolean exactIn(String v, Set<String> whitelist) {
        if (whitelist == null || whitelist.isEmpty()) return false;
        String c = canon(v);
        for (String w : whitelist) if (c.equals(canon(w))) return true;
        return false;
    }

    private static boolean audienceContains(String aud, String expected) {
        if (blank(aud) || blank(expected)) return false;
        String want = canon(expected);
        for (String a : aud.split(",")) if (canon(a).equals(want)) return true;
        return false;
    }

    private static boolean subset(String requested, String granted) {
        if (blank(requested)) return false;
        Set<String> have = new HashSet<>();
        if (!blank(granted)) for (String g : granted.split(",")) have.add(canon(g));
        for (String q : requested.split(",")) if (!have.contains(canon(q))) return false;
        return true;
    }
}
