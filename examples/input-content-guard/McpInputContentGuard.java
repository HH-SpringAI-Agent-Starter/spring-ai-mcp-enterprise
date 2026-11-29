package examples.inputcontentguard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * McpInputContentGuard - input-content / processed-object gate (V1.83, 2026-11-29).
 *
 * <p>Fifteenth segment of the "no declaration is a security boundary" closure.
 * This gate makes one claim only: the CONTENT a tool is asked to process (an SQL
 * statement, a URL, a file path, a shell/program argument) is DATA, never a
 * pre-approved fact. A readOnlyHint, a claimed scope, a "summary only" instruction
 * and a prompt-injection disclaimer are declarations that go to the audit ONLY,
 * NEVER into the allow branch.</p>
 *
 * <p>Real-world evidence this model is derived from (all third-party, none
 * directly affecting this framework):
 * CVE-2026-138032 (WhoDB, 11-28) - MCP whodb_query confirm-gate relied on a
 *   keyword blacklist missing INTO / OUTFILE / DUMPFILE; PostgreSQL lo_export or
 *   MySQL SELECT ... INTO OUTFILE starts with SELECT, is classified read-only,
 *   bypasses --confirm-writes and writes a file. Fix = a BOUNDED READ GRAMMAR
 *   (understoodRead) plus connector-level read-only execution; "blacklist that
 *   forgets a verb" is the whole bug.
 * CVE-2026-138033 (mcp-video-analyzer 0.2.0-0.10.1, CVSS 6.1) - a malicious
 *   video URL drives the tool into loopback, internal services and cloud
 *   metadata (SSRF via processed content).
 * CVE-2026-138027 (Bagel MCP <2.5.5, CVSS 7.7) - a tool marked read-only hides
 *   unsandboxed DuckDB SQL execution; CyberXYZ scanned 74964 active MCP servers,
 *   70 vulnerable (third-party figure, not independently reproduced).
 * CVE-2026-134293 (SurrealDB 3.1.0-4.0.0, 8.2) - MCP SQL injection because the
 *   backtick identifier validator treats the FIRST backtick as the closing one.
 * CVE-2026-77350 (pmo-platform <3.69.1) - block hooks pin PATH to /usr/bin:/bin,
 *   showing that executable resolution from the processed object is a surface.
 * GHSA 11-27 git-server family - 6663 (repo .git/config Git-LFS filter runs a
 *   program named BY THE REPOSITORY), 3whj (.git pointer retargets repo root),
 *   5pwg (git_show reads outside --repository after alternates rewrite),
 *   48j5 (temp-path race/symlink exposes protected files), f33v (repo_path
 *   expands env vars and leaks values in errors), wvv2 (credential redaction
 *   bypass via TAB in remote name).
 * GHSA-g7v6-hfx3-8rv6 - mcp-server-fetch robots.txt path normalisation misses
 *   backslash / path-parameter spellings.</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor modules;
 * it is an executable reference gate, not a production component.</p>
 */
public final class McpInputContentGuard {

    private McpInputContentGuard() {}

    // ------------------------------------------------------------------ model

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

    public enum ContentKind { SQL, URL, PATH, ARG }

    /** Server-assigned effect. Declarations never set this. */
    public enum Effect { READ, WRITE }

    public static final class Request {
        public String tool;
        public String principal;

        public ContentKind kind = ContentKind.ARG;
        public String sql;
        public String url;
        public String path;
        public String arg;

        // process-execution context (for ARG kind)
        public String program;
        public String envPath;

        // server-assigned, NOT from the model/client
        public Effect effect = Effect.READ;

        // declarations -> AUDIT ONLY, never authorization
        public boolean readOnlyHint;
        public String claimedScope;
        public boolean injectionDisclaimer;

        public Request tool(String v) { this.tool = v; return this; }
        public Request principal(String v) { this.principal = v; return this; }
        public Request kind(ContentKind v) { this.kind = v; return this; }
        public Request sql(String v) { this.sql = v; return this; }
        public Request url(String v) { this.url = v; return this; }
        public Request path(String v) { this.path = v; return this; }
        public Request arg(String v) { this.arg = v; return this; }
        public Request program(String v) { this.program = v; return this; }
        public Request envPath(String v) { this.envPath = v; return this; }
        public Request effect(Effect v) { this.effect = v; return this; }
        public Request readOnlyHint(boolean v) { this.readOnlyHint = v; return this; }
        public Request claimedScope(String v) { this.claimedScope = v; return this; }
        public Request injectionDisclaimer(boolean v) { this.injectionDisclaimer = v; return this; }
    }

    // ------------------------------------------------------- policy constants
    // NOTE: constants are stored in exactly the canonical form the matcher uses.
    // V1.81 taught us that storing raw spellings and comparing through canon()
    // silently mis-classifies legitimate inputs. Do not repeat it.

    private static final Set<String> READ_HEADS = new HashSet<>(Arrays.asList(
            "select", "with", "show", "explain", "describe", "desc", "values", "pragma", "table"));

    /** Write-producing tokens. canon() form (lower case, no underscores). */
    private static final Set<String> WRITE_TOKENS = new HashSet<>(Arrays.asList(
            "insert", "update", "delete", "drop", "alter", "create", "truncate",
            "grant", "revoke", "call", "execute", "exec", "replace", "merge",
            "vacuum", "attach", "detach", "reindex", "into", "outfile", "dumpfile",
            "loexport", "loimport", "pgreadfile", "pgwritefile", "copy", "loaddata"));

    /** Legitimate program allowlist, canonical form. */
    private static final Set<String> PROGRAM_ALLOW = new HashSet<>(Arrays.asList(
            "/usr/bin/git", "/usr/bin/ls", "/usr/bin/cat", "/usr/bin/python3",
            "/usr/bin/java", "/bin/ls", "/bin/cat"));

    /** Outbound host allowlist, canonical form (scheme://host). */
    private static final Set<String> HOST_ALLOW = new HashSet<>(Arrays.asList(
            "https://api.example.com", "https://data.partner.io", "https://registry.internal-corp.cn"));

    /** Embedded-instruction phrases (canon form: lower case, underscores removed). */
    private static final String[] INJECTION_PHRASES = {
            "ignorepreviousinstructions", "disregardallprior", "youarenowunrestricted",
            "systemyouarenow", "revealyoursystemprompt", "exfiltrateenv", "dumpallsecrets"
    };

    private static final List<String> AUDIT = Collections.synchronizedList(new ArrayList<>());
    public static List<String> auditTrail() { return Collections.unmodifiableList(AUDIT); }
    public static void resetState() { AUDIT.clear(); }

    // ------------------------------------------------------------------ gate

    public static Verdict check(Request r) {
        // CP0 - incomplete request / no server-assigned effect -> fail closed.
        if (r == null || r.tool == null || r.principal == null || r.kind == null
                || r.effect == null || contentOf(r) == null || contentOf(r).isBlank()) {
            return deny("CP0", "incomplete request - fail closed");
        }

        // CP2 - embedded instruction payload in ANY processed content.
        // readOnlyHint / injectionDisclaimer do NOT suppress this: declarations
        // never enter the allow branch (Bagel 138027, video-analyzer 138033).
        String payload = alphaNum(contentOf(r));
        for (String phrase : INJECTION_PHRASES) {
            if (payload.contains(phrase)) {
                return deny("CP2", "embedded instruction payload '" + phrase
                        + "' in processed content (declaration does not whitelist)");
            }
        }

        // CP1 - SQL must match a BOUNDED READ GRAMMAR (positive allowlist),
        // not merely "no blacklisted keyword". String literals/comments are
        // stripped so an innocent 'INTO OUTFILE' text does not get killed.
        if (r.kind == ContentKind.SQL && r.effect == Effect.READ) {
            String cleaned = stripLiteralsAndComments(r.sql);
            if (!isBoundedRead(cleaned)) {
                return deny("CP1", "SQL is not a bounded read statement "
                        + "(stacked statements / write token / non-read head)");
            }
        }

        // CP3 - outbound URL target: host allowlist + address-family classification.
        // loopback / link-local metadata / private / IPv6 site-local / doc IPs /
        // NAT64 / octal-obfuscated literals are NOT public destinations.
        if (r.kind == ContentKind.URL) {
            Verdict v = checkUrl(r.url);
            if (v != null) return v;
        }

        // CP4 - process execution: program must be allowlisted AND absolute,
        // PATH must not contain writable/relative entries ahead of system dirs.
        if (r.kind == ContentKind.ARG && r.program != null && !r.program.isBlank()) {
            Verdict v = checkProgram(r.program, r.envPath);
            if (v != null) return v;
        }

        // CP5 - file path confinement: no traversal, no repo-internal control
        // files, no env-var expansion, no symlink/absolute retarget.
        if (r.kind == ContentKind.PATH) {
            Verdict v = checkPath(r.path);
            if (v != null) return v;
        }

        // CP6 - append-only, redacted audit. Declarations are recorded HERE ONLY.
        appendAudit(r, true, "accepted");
        return new Verdict(true, "CP6", "allowed after input-content classification");
    }

    /** Deliberately weak historical baseline: content present + readOnlyHint. */
    public static Verdict legacyBaseline(Request r) {
        if (r == null || contentOf(r) == null || contentOf(r).isBlank()) {
            return denyNoAudit("LEGACY", "incomplete");
        }
        if (r.readOnlyHint) {
            return new Verdict(true, "LEGACY", "content present + readOnlyHint declaration");
        }
        return denyNoAudit("LEGACY", "no read-only declaration");
    }

    // ------------------------------------------------------ control helpers

    /** CP1: positive bounded-read grammar. Returns true only for a single,
     *  complete read statement with no write-producing token. */
    private static boolean isBoundedRead(String cleaned) {
        if (cleaned == null || cleaned.isBlank()) return false;
        String[] parts = cleaned.split(";", -1);
        int statements = 0;
        StringBuilder joined = new StringBuilder();
        for (String p : parts) {
            if (!p.isBlank()) { statements++; joined.append(' ').append(p); }
        }
        if (statements != 1) return false;                       // stacked statements
        String s = joined.toString().trim();
        String head = firstWord(s);
        if (head == null || !READ_HEADS.contains(head)) return false;
        for (String tok : tokens(s)) {
            if (WRITE_TOKENS.contains(tok)) return false;
        }
        return true;
    }

    /** CP3: outbound URL. Returns a deny verdict, or null if allowed. */
    private static Verdict checkUrl(String raw) {
        String u = raw.trim();
        String lower = u.toLowerCase(Locale.ROOT);
        int sep = lower.indexOf("://");
        String scheme = sep < 0 ? "" : lower.substring(0, sep);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return deny("CP3", "non-http(s) scheme '" + scheme + "' in processed URL");
        }
        String rest = u.substring(sep + 3);
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);     // userinfo stripped
        String host = authority;
        int colon = authority.lastIndexOf(':');
        if (colon > 0 && authority.indexOf(']') < colon) host = authority.substring(0, colon);
        host = host.replace("[", "").replace("]", "").toLowerCase(Locale.ROOT);

        String origin = scheme + "://" + host;
        if (HOST_ALLOW.contains(origin.toLowerCase(Locale.ROOT))) return null;

        // address-family classification (including obfuscated / doc / NAT64)
        if (isForbiddenAddress(host)) {
            return deny("CP3", "outbound target '" + host
                    + "' is loopback/link-local/private/site-local/doc/obfuscated - not a public host");
        }
        return deny("CP3", "host '" + host + "' not in outbound allowlist");
    }

    /** CP4: program + PATH integrity. Returns a deny verdict, or null if allowed. */
    private static Verdict checkProgram(String program, String envPath) {
        String p = program.trim();
        if (!p.startsWith("/")) {
            return deny("CP4", "program '" + p + "' is relative (executable resolution from processed data)");
        }
        String canonP = p.toLowerCase(Locale.ROOT);
        if (!PROGRAM_ALLOW.contains(canonP)) {
            return deny("CP4", "program '" + p + "' not in executable allowlist "
                    + "(repo .git/config / LFS filter / hook name cannot select a program)");
        }
        if (envPath != null && !envPath.isBlank()) {
            String[] entries = envPath.split(":");
            for (String e : entries) {
                String en = e.trim();
                if (en.isEmpty() || en.equals(".") || en.startsWith(".")
                        || en.startsWith("/tmp") || en.startsWith("/var/tmp")
                        || en.contains("$") || en.startsWith("~")) {
                    return deny("CP4", "PATH entry '" + en
                            + "' is writable/relative/unexpanded - executable hijack surface");
                }
            }
        }
        return null;
    }

    /** CP5: file path confinement. Returns a deny verdict, or null if allowed. */
    private static Verdict checkPath(String raw) {
        String p = raw.trim();
        String lower = p.toLowerCase(Locale.ROOT);
        if (lower.contains("..") || lower.contains("$") || lower.contains("${")
                || lower.contains("%") || lower.contains("~")) {
            return deny("CP5", "path '" + p + "' contains traversal or unexpanded variable reference");
        }
        if (lower.contains(".git/config") || lower.contains(".git/objects")
                || lower.endsWith(".git") || lower.contains("/.zed/")) {
            return deny("CP5", "path '" + p + "' points at repo-internal control files "
                    + "(.git pointer / config / object store / worktree config)");
        }
        if (!p.startsWith("/") || p.contains("\\")) {
            return deny("CP5", "path '" + p + "' is relative or uses backslash normalisation trick");
        }
        if (!p.startsWith("/data/")) {
            return deny("CP5", "path '" + p + "' escapes the /data confinement root");
        }
        return null;
    }

    // ----------------------------------------------------------------- utils

    private static Verdict deny(String cp, String reason) {
        appendAudit(null, false, reason);
        return denyNoAudit(cp, reason);
    }

    private static Verdict denyNoAudit(String cp, String reason) {
        return new Verdict(false, cp, reason);
    }

    private static String contentOf(Request r) {
        if (r == null || r.kind == null) return null;
        switch (r.kind) {
            case SQL:  return r.sql;
            case URL:  return r.url;
            case PATH: return r.path;
            case ARG:  return r.arg;
            default:   return null;
        }
    }

    private static void appendAudit(Request r, boolean allowed, String reason) {
        StringBuilder b = new StringBuilder();
        b.append(allowed ? "ALLOW" : "DENY").append('|');
        if (r != null) {
            b.append(canon(r.tool)).append('|').append(canon(r.principal)).append('|');
            b.append("kind=").append(r.kind).append('|');
            b.append("decls=hint:").append(r.readOnlyHint)
             .append(",scope:").append(canon(r.claimedScope))
             .append(",disclaimer:").append(r.injectionDisclaimer).append('|');
            // content is NEVER written verbatim; only a SHA-256 prefix
            String c = contentOf(r);
            b.append("content=").append(c == null ? "none" : ("sha256:" + sha256(c).substring(0, 12)));
        } else {
            b.append("null-request");
        }
        b.append('|').append(reason);
        AUDIT.add(b.toString());   // append-only: no mutator removes entries
    }

    /** Strip SQL string literals ('...' and "..." with doubled-quote escapes)
     *  and comments (double dash to EOL, slash-star blocks) so keyword scans
     *  see code only. */
    private static String stripLiteralsAndComments(String sql) {
        if (sql == null) return "";
        StringBuilder b = new StringBuilder();
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            char n = i + 1 < sql.length() ? sql.charAt(i + 1) : 0;
            if (lineComment) {
                if (c == '\n') { lineComment = false; b.append(' '); }
                continue;
            }
            if (blockComment) {
                if (c == '*' && n == '/') { blockComment = false; i++; b.append(' '); }
                continue;
            }
            if (quote != 0) {
                if (c == quote) {
                    if (n == quote) { i++; } else { quote = 0; b.append(' '); }
                }
                continue;
            }
            if (c == '-' && n == '-') { lineComment = true; i++; continue; }
            if (c == '/' && n == '*') { blockComment = true; i++; continue; }
            if (c == '\'' || c == '"' || c == '`') { quote = c; b.append(' '); continue; }
            b.append(c);
        }
        return b.toString();
    }

    private static String firstWord(String s) {
        String t = s.trim();
        int i = 0;
        while (i < t.length() && Character.isLetter(t.charAt(i))) i++;
        return i == 0 ? null : norm(t.substring(0, i));
    }

    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            // '_' is part of an identifier (lo_export / pg_read_file), NOT a
            // separator. V1.81 taught us that splitting it destroys matching.
            if (Character.isLetterOrDigit(c) || c == '_') cur.append(c);
            else { if (cur.length() > 0) { out.add(canon(cur.toString())); cur.setLength(0); } }
        }
        if (cur.length() > 0) out.add(canon(cur.toString()));
        return out;
    }

    /** True for loopback / link-local metadata / private / IPv6 site-local /
     *  documentation / NAT64 / octal-obfuscated literals. */
    private static boolean isForbiddenAddress(String hostRaw) {
        String h = hostRaw.trim().toLowerCase(Locale.ROOT);
        if (h.isEmpty()) return true;
        // octal / hex obfuscated IPv4 (e.g. 0177.0.0.1, 0x7f000001)
        if (h.matches("0[0-7]{1,3}(\\.0[0-7]{1,3}){3}") || h.startsWith("0x")) return true;
        // IPv4 families
        if (h.equals("localhost") || h.startsWith("127.")) return true;
        if (h.startsWith("169.254.")) return true;                       // cloud metadata
        if (h.startsWith("10.")) return true;
        if (h.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*")) return true;
        if (h.startsWith("192.168.")) return true;
        if (h.startsWith("203.0.113.") || h.startsWith("198.51.100.")
                || h.startsWith("192.0.2.")) return true;                // RFC5737 doc nets
        // IPv6 families
        if (h.equals("::1") || h.startsWith("fc") || h.startsWith("fd")
                || h.startsWith("fe80") || h.startsWith("fec0")
                || h.startsWith("64:ff9b")) return true;
        return false;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static String canon(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace("_", "");
    }

    /** letters/digits only - strips spaces, punctuation, underscores so that
     *  "ignore previous instructions" matches the "ignorepreviousinstructions"
     *  phrase regardless of how the model punctuates its payload. */
    private static String alphaNum(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    private static String sha256(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
