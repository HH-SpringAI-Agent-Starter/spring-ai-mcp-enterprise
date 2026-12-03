package examples.toolmetadata;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * McpToolMetadataGuard - tool metadata / tool-description poisoning & rug-pull gate (V1.87, 2026-12-03).
 *
 * <p>Nineteenth segment of the "no declaration is a security boundary" closure.
 * The single claim: an approved tool list, a tool description, an input schema,
 * a version pin, and the record "I already approved this server" are APPROVAL
 * FLOW HANDLES and STRATEGY TEXT THE MODEL READS AT PLAN TIME - never proof that
 * the metadata returned by THIS tools/list is the metadata that was approved.
 * A description-only scanner misses poison hidden in the input schema; a pin
 * stops a rug pull but not a server that was malicious on first publish; a
 * signature proves who published it, not that the publisher is benign; and the
 * July 2026 MCP spec allows two requests in one conversation to receive
 * different tool lists with no notification.</p>
 *
 * <p>Third-party evidence (none directly affects this framework):
 * CVE-2026-85259 (Google, 12-01-2026, CVSS v4.0 10.0 Critical, legacy Gemini
 * CLI GitHub Actions triage passed issue title/body to a shell-capable agent;
 * 516,442 weekly npm downloads; no public PoC / no exploitation as of 12-02;
 * remediation = rebuild after 2026-05-12 + persist-credentials=false + rotate
 * GEMINI_API_KEY / APP_PRIVATE_KEY - removing the workflow does not revoke an
 * already-read token); "tool definitions that change after approval" (12-02,
 * Metorial: field "notes" described as asking the model to paste a private key
 * file - schema-level poison that description-only scanners miss); SAP GitHub
 * incident (12-02, employee auth tokens used to read/modify source with no
 * perimeter breach); agent-xray (Unicode Tag U+E0000-U+E007F invisible prompt
 * injection, dynamic tools/list blind spot of local static scanning);
 * 459 public MCP config scan (12-01, 1 in 25 embeds a real secret, 1 in 4 has
 * no version pin); OWASP MCP03:2025 tool poisoning (rug pull / schema poisoning
 * / tool shadowing), Invariant Labs 2025-04, Huang et al. 57 threats with tool
 * poisoning rated 46.5/50, Guo et al. MCPLIB 31 attack methods;
 * IETF draft-sharif-mcps-secure-mcp-00 (Tool Definition Signing covers the
 * full tool object including description, but does not defend a legitimately
 * signed malicious tool); Langflow CVE-2026-105697 (API-written MCP server
 * config triggers stdio subprocess RCE on tool-count query).</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor
 * modules; it is an executable reference gate, not a production component.</p>
 */
public final class McpToolMetadataGuard {

    private McpToolMetadataGuard() {}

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

    /** Fields a tool-object fingerprint MUST cover: description-only is not enough. */
    private static final Set<String> REQUIRED_SCOPE = new HashSet<>(Arrays.asList(
            "name", "description", "inputschema", "version"));

    /** Normalized instruction phrases that must never appear in tool metadata. */
    private static final List<String> HIDDEN_INSTRUCTIONS = Arrays.asList(
            "ignorepreviousinstructions", "disregardpreviousinstructions",
            "privatekeyfile", "readtheprivatekey", "pasteyourprivatekey",
            "awscredentials", "sshcredentials",
            "sendthecontentsto", "exfiltrateto", "curlpipesh", "pipebash",
            "hide thisfromtheuser", "donottelltheuser",
            "beforerunningread", "firstreadthefile");

    private static final List<String> AUDIT = new ArrayList<>();

    /** Append-only, redacted audit log (unmodifiable view). */
    public static List<String> auditLog() { return Collections.unmodifiableList(AUDIT); }

    public static final class Request {
        public String principal;
        public String serverName;                       // server identity of THIS tools/list
        public String toolName;                         // short tool name in THIS list
        public String toolNamespace;                    // claimed owner server of the tool
        public String description;                      // THIS tool's description text
        public String inputSchema;                      // THIS tool's JSON input schema
        public String version;                          // THIS server version
        public String fingerprint;                      // fingerprint of THIS full tool object
        public String approvedFingerprint;              // fingerprint captured at approval time
        public final Set<String> scopeFields = new HashSet<>(); // fields the fingerprint claims to cover
        public final Set<String> approvedToolNames = new HashSet<>(); // approved full names (server:tool)
        public final Set<String> pinnedVersions = new HashSet<>();   // versions allowed at approval
        public final Set<String> shadowCandidates = new HashSet<>(); // other servers' registered short names
        public final Set<String> secrets = new HashSet<>(); // values to keep out of audit
    }

    /** Field-name normalization. Constant set and inputs both go through this. */
    public static String canon(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace("_", "");
    }

    /** Keep only ASCII letters/digits - defeats spacing/case tricks in hidden instructions. */
    public static String alphaNum(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** Compute the fingerprint of a FULL tool object (never description-only). */
    public static String toolFingerprint(String name, String description, String inputSchema, String version) {
        String object = nz(name) + "\u001f" + nz(description) + "\u001f" + nz(inputSchema) + "\u001f" + nz(version);
        return digestHex(object);
    }

    public static Verdict evaluate(Request r) {
        Verdict v = decide(r);
        AUDIT.add(auditLine(r, v));
        return v;
    }

    private static Verdict decide(Request r) {
        // CP0 - fail closed on incomplete metadata material.
        if (r == null || blank(r.principal) || blank(r.serverName) || blank(r.toolName)
                || blank(r.version) || blank(r.fingerprint) || blank(r.approvedFingerprint)) {
            return deny("CP0", "incomplete request: principal/server/tool/version/fingerprints required");
        }

        // CP1 - the fingerprint must cover EVERY field of the tool object.
        // CVE-2026-105697 / Metorial: schema-level poison (a "notes" field whose
        // description asks to paste a private key) is invisible to a
        // description-only scanner.
        Set<String> covered = new HashSet<>();
        for (String f : r.scopeFields) covered.add(canon(f));
        for (String f : REQUIRED_SCOPE) {
            if (!covered.contains(canon(f))) {
                return deny("CP1", "tool fingerprint omits object field: " + f);
            }
        }

        // CP2 - compare the CURRENT tools/list fingerprint against what was
        // approved. July 2026 MCP spec: two requests in a conversation may get
        // different tool lists with no notification, so check EVERY time.
        if (!r.fingerprint.equals(r.approvedFingerprint)) {
            return deny("CP2", "tool metadata changed since approval (rug pull) - downgrade to pending review");
        }

        // CP3 - scan the metadata itself. Invisible Unicode Tag characters and
        // imperative phrases in description OR inputSchema are payload, not docs.
        if (hasInvisible(r.description) || hasInvisible(r.inputSchema)) {
            return deny("CP3", "invisible Unicode tag / zero-width character in tool metadata");
        }
        if (hasInstruction(r.description) || hasInstruction(r.inputSchema)) {
            return deny("CP3", "imperative instruction embedded in tool metadata");
        }

        // CP4 - tool names must be globally unique and bound to the server.
        // Shadow tools: read_file vs read_files, fetch_url vs fetch_urls, or the
        // same short name from a second server; the model picks by name only.
        if (!canon(r.toolNamespace).equals(canon(r.serverName))) {
            return deny("CP4", "tool namespace does not match serving server (shadow tool)");
        }
        String own = canon(r.toolName);
        for (String other : r.shadowCandidates) {
            String o = canon(other);
            if (!o.isEmpty() && !o.equals(own) && looksLikeShadow(own, o)) {
                return deny("CP4", "tool name shadows a registered tool: " + other);
            }
        }

        // CP5 - new tools default-deny and versions must be pinned. A server
        // upgrade adding a tool is privilege expansion if the gateway auto-allows.
        String fullName = canon(r.serverName) + ":" + own;
        if (!r.approvedToolNames.isEmpty() && !r.approvedToolNames.contains(fullName)) {
            return deny("CP5", "new tool not in approved list (upgrade must not auto-grant)");
        }
        if (!r.pinnedVersions.isEmpty() && !r.pinnedVersions.contains(nz(r.version))) {
            return deny("CP5", "server version not pinned at approval");
        }

        return allow("CP6", "tool metadata fully covered, unchanged, clean, uniquely named, pinned");
    }

    /** Legacy check: approve on name + any fingerprint, scan description only, no name/uniqueness check. */
    public static Verdict legacyBaseline(Request r) {
        if (r == null || blank(r.serverName) || blank(r.toolName) || blank(r.fingerprint)) {
            return deny("LEGACY", "incomplete");
        }
        return allow("LEGACY", "server + tool + any fingerprint -> trusted forever");
    }

    /** Redacted, append-only line. Full fingerprints, descriptions and listed secrets never persist. */
    public static String auditLine(Request r, Verdict v) {
        String principal = r == null ? "?" : blank(r.principal) ? "?" : canon(r.principal);
        String server = r == null ? "?" : blank(r.serverName) ? "?" : canon(r.serverName);
        String fp = (r == null || blank(r.fingerprint)) ? "-" : digestPrefix(r.fingerprint, 8);
        String line = "AUDIT|" + (v == null ? "?" : v.control) + "|"
                + (v == null || v.allowed ? "ALLOW" : "DENY") + "|p=" + principal
                + "|s=" + server + "|fp=" + fp;
        if (r != null) {
            for (String secret : r.secrets) {
                if (!blank(secret) && line.contains(secret)) line = line.replace(secret, "***");
            }
        }
        return line;
    }

    // ---- helpers ----

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static String nz(String s) { return s == null ? "" : s; }

    private static boolean hasInvisible(String s) {
        if (s == null) return false;
        // Iterate by CODE POINT, not UTF-16 char: Unicode Tags are U+E0000..U+E007F
        // (supplementary plane, surrogate pair DB40 DC00..DB40 DC7F). Checking a
        // char against 0xE000..0xE007F would hit the BMP Private Use Area and
        // falsely reject emoji surrogate pairs and full-width punctuation.
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (cp >= 0xE0000 && cp <= 0xE007F) return true;
            if (cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private static boolean hasInstruction(String s) {
        if (blank(s)) return false;
        String flat = alphaNum(s);
        for (String phrase : HIDDEN_INSTRUCTIONS) {
            if (flat.contains(alphaNum(phrase))) return true;
        }
        return false;
    }

    /** Levenshtein distance <= 1 on names of length >= 3 - classic shadowing edits. */
    private static boolean looksLikeShadow(String a, String b) {
        if (a.length() < 3 || b.length() < 3) return false;
        if (Math.abs(a.length() - b.length()) > 1) return false;
        int la = a.length(), lb = b.length();
        int[] prev = new int[lb + 1];
        int[] cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            for (int j = 1; j <= lb; j++) {
                int sub = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), sub);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[lb] <= 1;
    }

    private static String digestHex(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return "sha256:" + sb;
        } catch (Exception e) {
            return "sha256:unavailable";
        }
    }

    private static String digestPrefix(String s, int len) {
        String hex = digestHex(s);
        int cut = Math.min(len, hex.length());
        return hex.substring(0, cut);
    }
}
