"""Writes uz/addon/common/AddonKeys.java at build time: the AI server address, the model
names and a fresh random app token. No provider key is ever written: those stay on the server.
"""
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
    # No provider key (OpenRouter, free AI) ever goes into the APK: they live only on the owner's
    # AI server on Railway. The app gets a random app token made fresh for each build; the server
    # accepts only that token (its APP_TOKEN variable), and it can reach only that server.
    token = secrets.token_hex(32)
    out = os.environ.get("TOKEN_FILE", "").strip()
    if out:
        with open(out, "w") as f:
            f.write(token)
    vals = {
        "openrouterKey": token,
        "openrouterModel": env("OPENROUTER_MODEL"),
        "openrouterUrl": AI_SERVER + "/api/v1",
        "freeUrl": AI_SERVER + "/free",
        "freeKey": token,
        "freeModels": env("FREELLM_MODEL", "FREELLMAPI_MODEL"),
        "aiServer": AI_SERVER,
    }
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
    print("[keys] AI goes through the owner's server; no provider key in the APK.")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else ".")
