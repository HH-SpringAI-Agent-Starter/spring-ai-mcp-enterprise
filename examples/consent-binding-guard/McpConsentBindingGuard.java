package examples.consentbinding;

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
 * McpConsentBindingGuard - consent fingerprint / launch-config approval-binding gate (V1.86, 2026-12-02).
 *
 * <p>Eighteenth segment of the "no declaration is a security boundary" closure.
 * The single claim: a consent fingerprint, an approval id, a config hash, and
 * the record "I already approved this MCP server" are APPROVAL-FLOW HANDLES,
 * never proof that the launch in front of you is the very configuration that
 * was approved. A fingerprint that omits merged env vars/headers, a match that
 * accepts fingerprint OR workspace instead of AND, a reusable approval handle,
 * a shell argument built from agent-supplied paths, and a workspace check that
 * never resolves symlinks all let old approval authorize new code.</p>
 *
 * <p>Third-party evidence (none directly affects this framework): AWS Security
 * Bulletin 2026-206-AWS, 12-01-2026, five CVEs in Language Servers for AWS
 * (npm @aws/lsp-codewhisperer), the runtime behind Amazon Q Developer IDE
 * plugins; all fixed in 1.81.0 / npm 0.0.130, no workarounds available:
 * CVE-2026-137931 (consent fingerprint OMITS some merged env vars/headers ->
 * change env -> arbitrary code on dev workstation without a new prompt;
 * leftover of CVE-2026-12957);
 * CVE-2026-137932 (consent match accepts fingerprint OR workspace instead of
 * BOTH -> reuse approval by editing config in same workspace or copying an
 * approved relative-command config into another workspace);
 * CVE-2026-137933 (code-review tool passes agent-supplied file paths to a
 * shell command without neutralizing special characters -> arbitrary commands
 * as the user, no review request needed);
 * CVE-2026-137934 (shell tool workspace-boundary check does not resolve
 * symlinks -> read-only commands read files outside the workspace);
 * CVE-2026-137935 (agentic chat file tools treat an inside-workspace symlink
 * whose outside target does not yet exist as an in-workspace path -> write
 * lands outside the workspace; leftover of CVE-2026-12958).
 * Plugin version alone does not reveal the loaded runtime; offline/pinned
 * installs may not auto-update.</p>
 *
 * <p>Pure JDK 17, zero dependencies. NOT integrated into the 21 reactor
 * modules; it is an executable reference gate, not a production component.</p>
 */
public final class McpConsentBindingGuard {

    private McpConsentBindingGuard() {}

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

    /** Fields whose omission from the consent fingerprint changes what executes. */
    private static final Set<String> REQUIRED_SCOPE = new HashSet<>(Arrays.asList(
            "command", "args", "env", "headers"));

    private static final List<String> AUDIT = new ArrayList<>();

    /** Append-only, redacted audit log (unmodifiable view). */
    public static List<String> auditLog() { return Collections.unmodifiableList(AUDIT); }

    public static final class Request {
        public String principal;
        public String serverName;
        public String toolName;
        public String command;                 // command about to be launched
        public String fingerprint;             // fingerprint of THIS launch config
        public String approvedFingerprint;     // fingerprint captured at approval time
        public String workspace;               // current workspace path
        public String approvedWorkspace;       // workspace captured at approval time
        public final Set<String> scopeFields = new HashSet<>(); // fields the fingerprint claims to cover
        public String approvalId;              // approval-flow handle
        public String approvedApprovalId;      // handle bound to this config at approval time
        public boolean approvalConsumed;       // handle already spent once
        public String filePathArg;             // agent-supplied path destined for a shell command
        public String targetPath;              // read/write target (absolute)
        public String symlinkResolvedTarget;   // resolver output: real target after symlink resolution
        public boolean targetExists;           // whether the target currently exists
        public final Set<String> allowedCommands = new HashSet<>();
        public final Set<String> secrets = new HashSet<>(); // values to keep out of audit
    }

    /** Field-name normalization. Constant set and inputs both go through this. */
    public static String canon(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace("_", "");
    }

    public static Verdict evaluate(Request r) {
        Verdict v = decide(r);
        AUDIT.add(auditLine(r, v));
        return v;
    }

    private static Verdict decide(Request r) {
        // CP0 - fail closed on incomplete approval material.
        if (r == null || blank(r.principal) || blank(r.serverName) || blank(r.command)
                || blank(r.fingerprint) || blank(r.approvedFingerprint)
                || blank(r.workspace) || blank(r.approvedWorkspace) || blank(r.approvalId)) {
            return deny("CP0", "incomplete request: principal/server/command/fingerprints/workspaces/approval required");
        }

        // CP1 - the approval fingerprint must cover EVERY field that can change
        // what executes. CVE-2026-137931: merged env vars / headers were omitted,
        // so changing env kept the fingerprint valid and skipped re-consent.
        Set<String> covered = new HashSet<>();
        for (String f : r.scopeFields) covered.add(canon(f));
        for (String f : REQUIRED_SCOPE) {
            if (!covered.contains(canon(f))) {
                return deny("CP1", "consent fingerprint omits executable field: " + f);
            }
        }

        // CP2 - AND match: fingerprint AND workspace must both match.
        // CVE-2026-137932: accepting either one let a changed config in the same
        // workspace, or a relative-command config copied elsewhere, reuse approval.
        boolean fpMatch = r.fingerprint.equals(r.approvedFingerprint);
        boolean wsMatch = canonicalPath(r.workspace).equals(canonicalPath(r.approvedWorkspace));
        if (!fpMatch || !wsMatch) {
            return deny("CP2", "consent requires BOTH fingerprint and workspace match (fp="
                    + fpMatch + ", workspace=" + wsMatch + ")");
        }

        // CP3 - a single approval handle is single-use and config-bound.
        // CVE-2026-137932 reuse: an already-spent handle, or a handle replayed
        // against a different bound handle, must not authorize a new launch.
        if (r.approvalConsumed) {
            return deny("CP3", "approval handle already consumed");
        }
        if (!blank(r.approvedApprovalId) && !r.approvalId.equals(r.approvedApprovalId)) {
            return deny("CP3", "approval handle replayed against a different config binding");
        }

        // CP4 - neutralize command and shell arguments. CVE-2026-137933: an
        // agent-supplied path was handed to a shell without neutralizing
        // metacharacters, so crafted workspace content ran arbitrary commands.
        if (!blank(r.command) && !r.allowedCommands.contains(canon(r.command))) {
            return deny("CP4", "command not on operator allowlist");
        }
        if (hasShellMeta(r.filePathArg)) {
            return deny("CP4", "agent-supplied path contains shell metacharacters");
        }

        // CP5 - workspace confinement on the RESOLVED real path. CVEs
        // 137934/137935: the boundary check never resolved symlinks, and treated
        // a dangling inside-workspace symlink as in-workspace. We always judge
        // the resolved target, and existence does NOT grant passage.
        if (!blank(r.targetPath) || !blank(r.symlinkResolvedTarget)) {
            String effective = blank(r.symlinkResolvedTarget) ? r.targetPath : r.symlinkResolvedTarget;
            String ws = canonicalPath(r.approvedWorkspace);
            String target = canonicalPath(effective);
            if (!isInside(ws, target)) {
                return deny("CP5", "resolved target outside approved workspace (existence is not authorization)");
            }
        }

        return allow("CP6", "consent fully covering, AND-matched, single-use, neutralized, confined");
    }

    /** Legacy consent check that only looked for a server name + any fingerprint + any approval. */
    public static Verdict legacyBaseline(Request r) {
        if (r == null || blank(r.serverName) || blank(r.fingerprint) || blank(r.approvalId)) {
            return deny("LEGACY", "incomplete");
        }
        return allow("LEGACY", "server + fingerprint + approval present -> approve (no re-check)");
    }

    /** Redacted, append-only line. Full fingerprints and listed secrets never persist. */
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

    private static boolean hasShellMeta(String s) {
        if (s == null) return false;
        for (char c : s.toCharArray()) {
            if (c == ';' || c == '|' || c == '$' || c == '`' || c == '&'
                    || c == '>' || c == '<' || c == '\n' || c == '\r'
                    || c == '(' || c == ')' || c == '\\' || c == '\'' || c == '"') {
                return true;
            }
        }
        return false;
    }

    /** Lexical path canonicalization: collapse '.', '..', duplicate and trailing slashes. */
    private static String canonicalPath(String p) {
        if (p == null) return "";
        String[] seg = p.trim().split("/");
        List<String> out = new ArrayList<>();
        for (String s : seg) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
            } else {
                out.add(s);
            }
        }
        return "/" + String.join("/", out);
    }

    private static boolean isInside(String root, String target) {
        String r = canonicalPath(root);
        String t = canonicalPath(target);
        if (r.equals("/")) return true;
        return t.equals(r) || t.startsWith(r + "/");
    }

    private static String digestPrefix(String s, int len) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return "sha256:" + sb.substring(0, Math.min(len, sb.length()));
        } catch (Exception e) {
            return "sha256:unavailable";
        }
    }
}
