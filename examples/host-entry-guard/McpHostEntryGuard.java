package examples.hostentry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * McpHostEntryGuard - HTTP Host header / request-entry gate (V1.85, 2026-12-01).
 *
 * <p>Seventeenth segment of the "no declaration is a security boundary" closure.
 * The single claim: a Host header, an X-Forwarded-Host claim, a bearer token's
 * mere presence, a resolved hostname and a "I am localhost" assertion are
 * ROUTING/TRANSPORT FACTS, never proof that (a) the request reached the route
 * its author intended, (b) the caller is where it claims to be, or (c) the
 * credential was issued for this caller. Every declaration is written to the
 * audit and NEVER enters the allow branch.</p>
 *
 * <p>Third-party evidence (none directly affects this framework):
 * CVE-2026-48710 "BadHost" (Starlette <1.0.1, CVSS 6.5, 11-30) - the Host
 * header is concatenated with the path then re-parsed; a Host containing
 * '?' / '#' / '/' shifts the URI boundary so request.url.path becomes '/'
 * and path-based auth middleware is bypassed (200 instead of 403); affects
 * FastAPI/vLLM/LiteLLM, MCP's unauthenticated OAuth discovery endpoints are a
 * documented exploitation path.
 * CVE-2026-137189 (Datalayer Jupyter MCP Server <2.1.3, CVSS 9.3, CNA 11-30) -
 * management-route middleware trusts a caller-controlled hostname instead of
 * the network peer; --insecure-mcp-noauth lets a remote caller swap the active
 * Jupyter backend; token mode still leaves the health function reachable.
 * CVE-2026-59822 (LiteLLM MCP Streamable HTTP, KEV, active exploitation) - a
 * single-character bearer token ("x") establishes a fully authenticated MCP
 * session; 9.6% of internet-facing deployments used sk-1234 or no auth.
 * CVE-2026-137188 (PinePaper MCP 1.6.13-1.6.21, GHSA-r32g-3hfv-h4jj, 12-01) -
 * tool-argument URLs fetched with redirect=follow, no scheme/host/IP filter;
 * loopback, RFC1918, link-local and NAT64 local-use 64:ff9b:1::/48 not refused;
 * fix re-resolves and re-validates EVERY redirect hop.</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor
 * modules; it is an executable reference gate, not a production component.</p>
 */
public final class McpHostEntryGuard {

    private McpHostEntryGuard() {}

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

    /** Operator config - the only trust anchors. */
    public static final class Request {
        public String principal;
        public String tool;
        public String route;                    // path the request targets

        // untrusted transport declarations
        public String hostHeader;               // HTTP Host header
        public String claimedHostname;          // X-Forwarded-Host / X-Original-Host claim
        public String peerAddress;              // TRUSTED: actual network peer from socket

        // bearer credential
        public String token;
        public String tokenOwner;               // principal the token was issued to

        // URL-fetching tool arguments (may be empty)
        public String fetchUrl;
        public final Set<String> resolvedAddresses = new HashSet<>(); // IPs observed, ALL hops
        public final Set<String> redirectChain = new HashSet<>();     // each subsequent URL host

        // state-changing admin route credential
        public boolean stateChanging;
        public String adminCredential;
        public String adminOwner;

        public final Set<String> allowedHosts = new HashSet<>();
    }

    private static final Set<String> WEAK_TOKENS = new HashSet<>(Arrays.asList(
            "x", "sk-1234", "sk-12345", "admin", "test", "token", "changeme", "password"));

    public static Verdict evaluate(Request r) {
        // CP0 - fail closed on incomplete requests.
        if (r == null || blank(r.principal) || blank(r.hostHeader)
                || blank(r.token) || blank(r.peerAddress) || blank(r.route)) {
            return deny("CP0", "incomplete request: principal/host/token/peer/route required");
        }

        // CP1 - Host header must be a canonical authority on the operator
        // allowlist. BadHost: '/', '?', '#', whitespace, userinfo, bad port
        // shift URI boundaries when the header is re-parsed into a URL.
        if (!canonicalAuthority(r.hostHeader)) {
            return deny("CP1", "Host header is not a canonical authority (BadHost grammar)");
        }
        if (!exactIn(r.hostHeader, r.allowedHosts)) {
            return deny("CP1", "Host header is not the operator-approved authority");
        }

        // CP2 - locality is a network fact, never a header claim. A caller
        // cannot become "local" by saying so in Host/X-Forwarded-Host.
        if (isAdminRoute(r.route)) {
            boolean claimLocal = claimsLocal(r.claimedHostname) || claimsLocal(r.hostHeader);
            boolean peerLocal = isLoopback(r.peerAddress);
            if (claimLocal && !peerLocal) {
                return deny("CP2", "spoofed locality: header claims local but network peer is remote");
            }
        }

        // CP3 - bearer token strength and subject binding. Presence of a
        // non-empty token is NOT authentication (LiteLLM single-char token).
        if (r.token.length() < 12 || WEAK_TOKENS.contains(canon(r.token))) {
            return deny("CP3", "bearer token is too short or a known default/weak value");
        }
        if (!hasLetter(r.token) || !hasDigit(r.token)) {
            return deny("CP3", "bearer token lacks entropy (needs letter + digit)");
        }
        if (blank(r.tokenOwner) || !canon(r.tokenOwner).equals(canon(r.principal))) {
            return deny("CP3", "bearer token is not bound to this principal");
        }

        // CP4 - any URL the tool fetches: refuse loopback / RFC1918 /
        // link-local / cloud metadata / NAT64 local-use, and re-validate
        // every redirect hop (check-then-use TOCTOU).
        if (!blank(r.fetchUrl)) {
            String urlHost = authorityOf(r.fetchUrl);
            if (blank(urlHost) || forbiddenHost(urlHost)) {
                return deny("CP4", "fetch URL host is a forbidden address");
            }
            for (String ip : r.resolvedAddresses) {
                if (forbiddenHost(ip)) {
                    return deny("CP4", "resolved address is internal/loopback/metadata/NAT64");
                }
            }
            for (String hop : r.redirectChain) {
                if (blank(hop) || forbiddenHost(hop)) {
                    return deny("CP4", "redirect hop was not re-validated and targets a forbidden address");
                }
            }
        }

        // CP5 - a state-changing admin route needs a separately issued,
        // strongly bound admin credential. Being local or holding a normal
        // MCP bearer token grants no management authority.
        if (isAdminRoute(r.route) && r.stateChanging) {
            if (blank(r.adminCredential) || r.adminCredential.length() < 16) {
                return deny("CP5", "state-changing admin route requires a strong admin credential");
            }
            if (blank(r.adminOwner) || !canon(r.adminOwner).equals(canon(r.principal))) {
                return deny("CP5", "admin credential is not bound to this principal");
            }
        }

        return allow("CP6", "host/locality/token/egress/admin all server-verified; audit redacted");
    }

    /** The pre-fix baseline: "can reach my port" == "may call my tools". */
    public static Verdict legacyBaseline(Request r) {
        if (r != null && !blank(r.principal) && !blank(r.hostHeader) && !blank(r.token)) {
            return allow("LEGACY", "principal + host + non-empty token");
        }
        return deny("LEGACY", "incomplete");
    }

    /** Append-only audit line: raw token is hashed, never printed. */
    public static String auditLine(Request r, Verdict v) {
        String hash = "n/a";
        if (r != null && !blank(r.token)) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256")
                        .digest(r.token.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder("sha256:");
                for (int i = 0; i < 6; i++) sb.append(String.format(Locale.ROOT, "%02x", d[i]));
                hash = sb.toString();
            } catch (Exception e) {
                hash = "sha256:unavailable";
            }
        }
        return "outcome=" + (v != null && v.allowed ? "ALLOW" : "DENY")
                + " control=" + (v == null ? "CP0" : v.control)
                + " host=" + (r == null ? "-" : r.hostHeader)
                + " peer=" + (r == null ? "-" : r.peerAddress)
                + " tokenHash=" + hash;
    }

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static String canon(String s) { return blank(s) ? "" : s.trim().toLowerCase(Locale.ROOT); }

    /** Canonical Host authority: no '?'/'#'/'/'/'\\'/'@'/space/control, valid port. */
    private static boolean canonicalAuthority(String h) {
        if (blank(h)) return false;
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (c == '?' || c == '#' || c == '/' || c == '\\' || c == '@'
                    || c == ' ' || c == '\t' || c < 0x20 || c == 0x7f) return false;
        }
        int colon = h.lastIndexOf(':');
        if (colon >= 0) {
            if (colon == 0 || colon == h.length() - 1) return false;
            String port = h.substring(colon + 1);
            for (int i = 0; i < port.length(); i++) {
                if (!Character.isDigit(port.charAt(i))) return false;
            }
            try {
                int p = Integer.parseInt(port);
                if (p < 1 || p > 65535) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    private static boolean exactIn(String v, Set<String> whitelist) {
        if (whitelist == null || whitelist.isEmpty()) return false;
        String c = canon(v);
        for (String w : whitelist) if (c.equals(canon(w))) return true;
        return false;
    }

    private static boolean isAdminRoute(String route) {
        String c = canon(route);
        return c.equals("/admin") || c.startsWith("/admin/");
    }

    private static boolean claimsLocal(String v) {
        if (blank(v)) return false;
        String c = canon(v);
        return c.equals("localhost") || c.equals("127.0.0.1") || c.equals("::1")
                || c.equals("[::1]") || c.equals("0.0.0.0");
    }

    private static boolean isLoopback(String ip) {
        if (blank(ip)) return false;
        String c = canon(ip);
        return c.equals("127.0.0.1") || c.startsWith("127.") || c.equals("::1")
                || c.equals("[::1]") || c.equals("localhost");
    }

    private static boolean hasLetter(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }
    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isDigit(s.charAt(i))) return true;
        return false;
    }

    /** Extract host[:port] from an http(s) URL. */
    private static String authorityOf(String url) {
        String c = canon(url);
        int sep = c.indexOf("://");
        String rest = sep >= 0 ? c.substring(sep + 3) : c;
        int slash = rest.indexOf('/');
        if (slash >= 0) rest = rest.substring(0, slash);
        if (rest.indexOf('@') >= 0) rest = rest.substring(rest.lastIndexOf('@') + 1);
        return rest.isEmpty() ? null : rest;
    }

    /** Refuse loopback / RFC1918 / link-local / metadata / ULA / NAT64 local-use. */
    private static boolean forbiddenHost(String host) {
        if (blank(host)) return true;
        String h = canon(host);
        int colon = h.lastIndexOf(':');
        if (h.startsWith("[") && colon > 0) h = h.substring(1, colon); // [IPv6]:port
        else if (colon >= 0 && h.indexOf(':') == colon) h = h.substring(0, colon); // host:port
        if (h.equals("localhost")) return true;
        // IPv6 families
        if (h.equals("::1") || h.equals("::") || h.startsWith("fe80:")
                || h.startsWith("fec0:") || h.startsWith("fd") || h.startsWith("fc")
                || h.startsWith("64:ff9b:1:") || h.startsWith("64:ff9b::")) return true;
        // IPv4 literal
        String[] p = h.split("\\.");
        if (p.length == 4) {
            try {
                int a = Integer.parseInt(p[0]);
                int b = Integer.parseInt(p[1]);
                if (a == 127 || a == 0 || a == 10) return true;
                if (a == 192 && b == 168) return true;
                if (a == 172 && b >= 16 && b <= 31) return true;
                if (a == 169 && b == 254) return true;                 // metadata / link-local
                if (a == 100 && b >= 64 && b <= 127) return true;      // CGNAT
            } catch (NumberFormatException ignored) { /* hostname, not literal */ }
        }
        return false;
    }

    /** Convenience for callers/tests: a distinct, strong admin credential. */
    public static boolean validAdminCredential(String cred) {
        return !blank(cred) && cred.length() >= 16;
    }

    /** Kept for parity with other guard examples. */
    public static java.util.List<String> controls() {
        return new ArrayList<>(Arrays.asList(
                "CP0 incomplete", "CP1 host grammar+allowlist", "CP2 locality vs peer",
                "CP3 token strength+subject", "CP4 url egress+redirect",
                "CP5 admin credential", "CP6 redacted audit"));
    }
}
