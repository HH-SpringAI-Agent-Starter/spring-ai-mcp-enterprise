package examples.sessiontoollist;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * McpSessionToolListGuard - session tool-list drift gate (V1.88, 2026-12-04).
 *
 * <p>Twentieth segment of the "no declaration is a security boundary" closure.
 * The single claim: a snapshot of tools/list taken once per session - at
 * connect time, at approval time, or "the first tools/list call" - is NOT a
 * session contract. The July 2026 MCP spec allows two requests in the same
 * conversation to return different tool lists with no notification; a
 * mid-session add/remove/modify is indistinguishable from a legitimate server
 * upgrade at the transport layer, and the model re-reads the (possibly
 * poisoned) list every turn. Per-tool approval-time fingerprints (V1.87) stop
 * rug pulls against the APPROVED object but say nothing about what THIS
 * tools/list call returned THIS turn.</p>
 *
 * <p>Third-party evidence (none directly affects this framework):
 * CVE-2026-142216 (VulnCheck, 12-02-2026, CVSS v4.0 7.7 High, gemini-mcp-tool
 * through 1.1.8, NO patched release: the "model" parameter is appended to the
 * Gemini CLI command line unchecked, so a prompt-injected agent passes --yolo
 * and gets auto-approve host command execution; second flaw in the tool this
 * year after CVE-2026-0755 CVSS 9.8); Alt MCP(T)/Peter agentic pentest findings
 * (12-03, five validated defects, PoC public, CVSS 3.1 7.8: three
 * repository-config bypasses in official mcp-server-git allowing OS command
 * execution - two via READ-ONLY tools - fixed 2026.11.18; CVE-2026-115413 AWS
 * API MCP Server validates token signature/issuer/expiry but not AUDIENCE, a
 * local caller presents a token issued for another app in the same tenant and
 * runs AWS operations as the server's identity, fixed 1.6.0; Ruflo ruvocal
 * missing MCP destination validation -> anonymous SSRF, fixed 3.71.4);
 * carried from V1.87: "tool definitions change after approval" (Metorial,
 * 12-02), agent-xray Unicode Tag steganography (dynamic tools/list is the
 * blind spot of static scanning), CVE-2026-85259 (Gemini CLI triage, CVSS 10.0,
 * removing the workflow does not revoke an already-read token).</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor
 * modules; it is an executable reference gate, not a production component.</p>
 */
public final class McpSessionToolListGuard {

    private McpSessionToolListGuard() {}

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

    /** Fields a per-tool fingerprint MUST cover - description-only digests are blind to schema poison. */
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

    /** Cyrillic homoglyphs that fold onto their Latin twins before edit distance. */
    private static final Map<Character, Character> HOMOGLYPHS = new HashMap<>();
    static {
        HOMOGLYPHS.put('\u0430', 'a'); // а
        HOMOGLYPHS.put('\u0435', 'e'); // е
        HOMOGLYPHS.put('\u043E', 'o'); // о
        HOMOGLYPHS.put('\u0440', 'p'); // р
        HOMOGLYPHS.put('\u0441', 'c'); // с
        HOMOGLYPHS.put('\u0443', 'y'); // у
        HOMOGLYPHS.put('\u0445', 'x'); // х
        HOMOGLYPHS.put('\u0456', 'i'); // і
        HOMOGLYPHS.put('\u0455', 's'); // ѕ
        HOMOGLYPHS.put('\u0458', 'j'); // ј
        HOMOGLYPHS.put('\u0463', 'e'); // ѣ
        HOMOGLYPHS.put('\u2126', 'o'); // OHM SIGN
    }

    private static final List<String> AUDIT = new ArrayList<>();

    /** Append-only, redacted audit log (unmodifiable view). */
    public static List<String> auditLog() { return Collections.unmodifiableList(AUDIT); }

    public static final class ToolEntry {
        public String toolName;
        public String namespace;      // claimed owner server of this tool
        public String description;
        public String inputSchema;
        public String version;
        public String fingerprint;    // digest of THIS full tool object
        public final Set<String> scopeFields = new HashSet<>();
    }

    /** One tools/list response: the whole list, not a single tool. */
    public static final class Snapshot {
        public String sessionId;
        public String serverName;
        public int turn;                                     // conversation turn index
        public final List<ToolEntry> tools = new ArrayList<>();
        public final Set<String> pinnedVersions = new HashSet<>();
        public final Set<String> secrets = new HashSet<>();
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

    /** NFKC + homoglyph fold + canon: the identity space confusables are judged in. */
    public static String foldName(String s) {
        String nfc = Normalizer.normalize(nz(s), Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nfc.length(); i++) {
            char c = nfc.charAt(i);
            Character folded = HOMOGLYPHS.get(c);
            sb.append(folded != null ? folded.charValue() : c);
        }
        return canon(sb.toString());
    }

    /** Compute the fingerprint of a FULL tool object (never description-only). */
    public static String toolFingerprint(String name, String description, String inputSchema, String version) {
        String object = nz(name) + "\u001f" + nz(description) + "\u001f" + nz(inputSchema) + "\u001f" + nz(version);
        return digestHex(object);
    }

    public static Verdict evaluate(Snapshot approved, Snapshot current) {
        Verdict v = decide(approved, current);
        AUDIT.add(auditLine(current, v));
        return v;
    }

    private static Verdict decide(Snapshot approved, Snapshot current) {
        // CP0 - fail closed on incomplete snapshot material.
        if (approved == null || current == null) {
            return deny("CP0", "approved and current snapshots are both required");
        }
        if (blank(approved.sessionId) || blank(current.sessionId)
                || !canon(approved.sessionId).equals(canon(current.sessionId))) {
            return deny("CP0", "both snapshots must carry the same session id");
        }
        if (blank(approved.serverName) || blank(current.serverName)
                || !canon(approved.serverName).equals(canon(current.serverName))) {
            return deny("CP0", "both snapshots must carry the same serving server");
        }
        for (ToolEntry t : current.tools) {
            if (t == null || blank(t.toolName) || blank(t.version) || blank(t.fingerprint)) {
                return deny("CP0", "current entry missing name/version/fingerprint");
            }
        }

        // CP1 - every CURRENT entry's fingerprint must cover the FULL tool
        // object. Metorial: schema-level poison ("notes" field asks the model
        // to paste a private key) is invisible to a description-only digest.
        for (ToolEntry t : current.tools) {
            Set<String> covered = new HashSet<>();
            for (String f : t.scopeFields) covered.add(canon(f));
            for (String f : REQUIRED_SCOPE) {
                if (!covered.contains(canon(f))) {
                    return deny("CP1", "fingerprint of '" + t.toolName + "' omits object field: " + f);
                }
            }
        }

        // CP3 - scan the metadata itself. Unicode Tags / zero-width characters
        // and imperative phrases in description OR inputSchema are payload,
        // not docs (agent-xray: dynamic tools/list is the blind spot of
        // static local scanning, so scan at every tools/list).
        for (ToolEntry t : current.tools) {
            if (hasInvisible(t.description) || hasInvisible(t.inputSchema)) {
                return deny("CP3", "invisible Unicode tag / zero-width character in metadata of '" + t.toolName + "'");
            }
            if (hasInstruction(t.description) || hasInstruction(t.inputSchema)) {
                return deny("CP3", "imperative instruction embedded in metadata of '" + t.toolName + "'");
            }
        }

        // CP4 - naming integrity BEFORE drift diffing: a poisoned identity
        // space makes the diff meaningless. Every entry's namespace must bind
        // to the serving server, and no two entries may be confusable
        // (homoglyph / full-width / edit-distance-1 shadow pair).
        for (ToolEntry t : current.tools) {
            if (!foldName(t.namespace).equals(foldName(current.serverName))) {
                return deny("CP4", "tool '" + t.toolName + "' namespace does not match serving server (shadow tool)");
            }
        }
        for (int i = 0; i < current.tools.size(); i++) {
            for (int j = i + 1; j < current.tools.size(); j++) {
                String a = foldName(current.tools.get(i).toolName);
                String b = foldName(current.tools.get(j).toolName);
                // Equal AFTER folding is the worst case: read_fіle (Cyrillic і)
                // folds onto read_file - an identity collision, not a near miss.
                if (a.equals(b) || looksLikeShadow(a, b)) {
                    return deny("CP4", "confusable tool names in one list: '"
                            + current.tools.get(i).toolName + "' vs '" + current.tools.get(j).toolName + "'");
                }
            }
        }

        // CP2 - THE point of this segment: diff THIS tools/list against the
        // consent-time snapshot. July 2026 MCP spec: two requests in one
        // conversation may get different lists with no notification, so every
        // turn is diffed; list ORDER is not drift, membership and object
        // bytes are.
        Map<String, ToolEntry> approvedById = new HashMap<>();
        for (ToolEntry t : approved.tools) approvedById.put(fullId(t), t);
        Map<String, ToolEntry> currentById = new HashMap<>();
        for (ToolEntry t : current.tools) currentById.put(fullId(t), t);
        for (ToolEntry t : current.tools) {
            if (!approvedById.containsKey(fullId(t))) {
                return deny("CP2", "tool '" + t.toolName + "' added mid-session (silent add) - re-consent required");
            }
        }
        for (ToolEntry t : approved.tools) {
            if (!currentById.containsKey(fullId(t))) {
                return deny("CP2", "tool '" + t.toolName + "' removed mid-session (silent remove) - re-consent required");
            }
        }
        for (Map.Entry<String, ToolEntry> e : approvedById.entrySet()) {
            ToolEntry now = currentById.get(e.getKey());
            if (now != null && !nz(e.getValue().fingerprint).equals(nz(now.fingerprint))) {
                return deny("CP2", "metadata of '" + now.toolName + "' changed mid-session (rug pull) - re-consent required");
            }
        }

        // CP5 - session version pin. An upgrade that swaps the binary under
        // an unchanged tool list is privilege expansion if the session pins
        // versions and the gate ignores them.
        if (!current.pinnedVersions.isEmpty()) {
            for (ToolEntry t : current.tools) {
                if (!current.pinnedVersions.contains(nz(t.version))) {
                    return deny("CP5", "version of '" + t.toolName + "' not pinned for this session");
                }
            }
        }

        return allow("CP6", "snapshot identical to consent: full-object fingerprints, clean names, pinned");
    }

    /** Legacy check: each returned entry just has a name and a version - drift is invisible. */
    public static Verdict legacyBaseline(Snapshot approved, Snapshot current) {
        if (current == null) return deny("LEGACY", "incomplete");
        for (ToolEntry t : current.tools) {
            if (t == null || blank(t.toolName) || blank(t.version)) {
                return deny("LEGACY", "incomplete");
            }
        }
        return allow("LEGACY", "whatever tools/list returns this turn is trusted for this turn");
    }

    /** Redacted, append-only line. Full fingerprints and listed secrets never persist. */
    public static String auditLine(Snapshot s, Verdict v) {
        String session = s == null ? "?" : blank(s.sessionId) ? "?" : canon(s.sessionId);
        String server = s == null ? "?" : blank(s.serverName) ? "?" : canon(s.serverName);
        String line = "AUDIT|" + (v == null ? "?" : v.control) + "|"
                + (v == null || v.allowed ? "ALLOW" : "DENY")
                + "|sess=" + session + "|srv=" + server + "|tools=" + (s == null ? 0 : s.tools.size());
        if (s != null) {
            for (String secret : s.secrets) {
                if (!blank(secret) && line.contains(secret)) line = line.replace(secret, "***");
            }
        }
        return line;
    }

    // ---- helpers ----

    private static String fullId(ToolEntry t) {
        return foldName(nz(t.namespace)) + ":" + foldName(nz(t.toolName));
    }

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private static String nz(String s) { return s == null ? "" : s; }

    private static boolean hasInvisible(String s) {
        if (s == null) return false;
        // Iterate by CODE POINT, not UTF-16 char: Unicode Tags are U+E0000..U+E007F
        // (supplementary plane, surrogate pair DB40 DC00..DB40 DC7F).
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

    /** Levenshtein distance <= 1 on folded names of length >= 3. */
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
}
