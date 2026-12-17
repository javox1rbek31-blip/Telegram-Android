"""Writes uz/addon/common/AddonKeys.java from the build's environment (GitHub
secrets). The keys are never in the source: only in the APK built for the owner.
They are stored XOR-masked (not readable as plain text in the APK), which hides
them from a quick look only: anyone with the APK and some effort can get them.

Secrets read (empty = that service is off):
  OPENROUTER_API_KEY, OPENROUTER_MODEL (default anthropic/claude-sonnet-5.5), OPENROUTER_URL
  FREELLM_URL, FREELLM_KEY, FREELLM_MODEL (default gemini-3.5-flash; several: comma separated)
  (FREELLMAPI_URL / FREELLMAPI_KEY / FREELLMAPI_MODEL are accepted too, as on the server)
"""
import hashlib
import hmac
import os
import secrets
import sys

AI_SERVER = "https://ai-server-production-6c63d86b.up.railway.app"

OUT = os.path.join("TMessagesProj", "src", "main", "java", "uz", "addon", "common", "AddonKeys.java")


def env(*names):
    for n in names:
        v = os.environ.get(n, "").strip()
        if v:
            return v
    return ""


def masked(value):
    data = value.encode("utf-8")
    mask = secrets.token_bytes(max(1, len(data)))
    enc = bytes(a ^ b for a, b in zip(data, mask))
    j = lambda bs: "{" + ", ".join(str(b - 256 if b > 127 else b) for b in bs) + "}"
    return j(enc), j(mask)


def main(root):
    vals = {
        "openrouterKey": env("OPENROUTER_API_KEY"),
        "openrouterModel": env("OPENROUTER_MODEL"),
        "openrouterUrl": env("OPENROUTER_URL"),
        "freeUrl": env("FREELLM_URL", "FREELLMAPI_URL"),
        "freeKey": env("FREELLM_KEY", "FREELLMAPI_KEY"),
        "freeModels": env("FREELLM_MODEL", "FREELLMAPI_MODEL"),
        "aiServer": "",
    }
    # The owner's AI server on Railway keeps the OpenRouter key. The app gets only a token made
    # from the key (the server makes the same one), so the key itself is not in the APK.
    if vals["openrouterKey"] and AI_SERVER:
        vals["openrouterKey"] = hmac.new(vals["openrouterKey"].encode("utf-8"), b"maxfiy-app-v1", hashlib.sha256).hexdigest()
        vals["openrouterUrl"] = AI_SERVER + "/api/v1"
        vals["aiServer"] = AI_SERVER
        # The free models go through the same server, which holds the free AI key too.
        if vals["freeKey"]:
            vals["freeUrl"] = AI_SERVER + "/free"
            vals["freeKey"] = vals["openrouterKey"]
    else:
        # No AI server: no key of any kind goes into the APK.
        vals["openrouterKey"] = vals["freeKey"] = vals["freeUrl"] = ""
    lines = ["package uz.addon.common;", "",
             "/** Written at build time by gen_keys.py from the GitHub secrets: do not edit, never commit. */",
             "public final class AddonKeys {", "", "    private AddonKeys() {", "    }", "",
             "    private static String d(byte[] e, byte[] m) {",
             "        byte[] o = new byte[e.length];",
             "        for (int i = 0; i < e.length; i++) o[i] = (byte) (e[i] ^ m[i]);",
             "        return new String(o, java.nio.charset.StandardCharsets.UTF_8);",
             "    }", ""]
    for name, value in vals.items():
        if value:
            e, m = masked(value)
            lines.append(f"    public static String {name}() {{")
            lines.append(f"        return d(new byte[]{e}, new byte[]{m});")
            lines.append("    }")
        else:
            lines.append(f"    public static String {name}() {{")
            lines.append('        return "";')
            lines.append("    }")
        lines.append("")
    lines.append("}")
    p = os.path.join(root, OUT)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    on = [n for n in ("OpenRouter" if vals["openrouterKey"] else "", "FreeLLMAPI" if vals["freeUrl"] and vals["freeKey"] else "") if n]
    if on:
        print("[keys] AI xizmatlari / AI services:", ", ".join(on))
    else:
        print("[keys] OGOHLANTIRISH: OPENROUTER_API_KEY ham, FREELLM_URL+FREELLM_KEY ham yo'q - AI ishlamaydi.",
              file=sys.stderr)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else ".")
