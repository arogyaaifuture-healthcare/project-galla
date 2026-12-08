package app.galla.notify;

/** Branded HTML for every Galla email: table layout and inline styles only, because mail apps ignore most CSS. All values are escaped. */
final class EmailLayout {
  private EmailLayout() {}
  private static final String BRAND = "#7c5cff";

  static String esc(String s) {
    if (s == null) return "";
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
  }
  /** Only web links become buttons; anything else would be a way to smuggle in a javascript: or data: link. */
  static boolean safeUrl(String u) { return u != null && (u.startsWith("https://") || u.startsWith("http://")) && !u.contains("\"") && !u.contains("<") && !u.contains(" "); }

  /** Turns the plain-text body (paragraphs split by a blank line) into the branded layout; the trailing "Open Galla" line becomes a button. */
  static String fromText(String title, String body, String url) {
    String foot = "\n\nOpen Galla: " + url + "\n\n— Galla";
    boolean hasFoot = body.endsWith(foot);
    String main = hasFoot ? body.substring(0, body.length() - foot.length()) : body;
    StringBuilder p = new StringBuilder();
    for (String para : main.split("\n\n")) {
      if (para.isBlank()) continue;
      p.append("<p style=\"margin:0 0 16px;font-size:15px;line-height:1.65;color:#374151\">").append(esc(para).replace("\n", "<br>")).append("</p>");
    }
    return page(title, preheader(main), p.toString(), hasFoot && safeUrl(url) ? button("Open Galla", url) : "");
  }

  /** The sign-in code email: the code is the hero of the message. */
  static String code(String title, String greeting, String code, String note) {
    return code(title, greeting, code, note, "Your sign-in code", "If you did not ask for this code, ignore this email: nobody can sign in without it.");
  }
  static String code(String title, String greeting, String code, String note, String label, String footer) {
    String box = "<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px auto 22px\"><tr><td align=\"center\" style=\"background:#f3f0ff;border:1px solid #d9d2ff;border-radius:14px;padding:16px 34px\">"
        + "<div style=\"font-size:12px;letter-spacing:.14em;text-transform:uppercase;color:#6b5bd6;font-weight:700;margin-bottom:6px\">" + esc(label) + "</div>"
        + "<div style=\"font-family:'SFMono-Regular',Menlo,Consolas,monospace;font-size:38px;font-weight:800;letter-spacing:.3em;color:#1f1b3a;padding-left:.3em\">" + esc(code) + "</div></td></tr></table>";
    String p = "<p style=\"margin:0 0 16px;font-size:15px;line-height:1.65;color:#374151\">" + esc(greeting) + "</p>" + box
        + "<p style=\"margin:0 0 16px;font-size:15px;line-height:1.65;color:#374151\">" + esc(note) + "</p>"
        + "<p style=\"margin:0;font-size:13px;line-height:1.6;color:#6b7280\">" + esc(footer) + "</p>";
    return page(title, title + " is " + code, p, "");
  }

  private static String preheader(String s) { String t = s.replaceAll("\\s+", " ").trim(); return t.length() > 110 ? t.substring(0, 110) : t; }
  private static String button(String label, String url) {
    return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px 0 4px\"><tr><td bgcolor=\"" + BRAND + "\" style=\"border-radius:10px\">"
        + "<a href=\"" + esc(url) + "\" style=\"display:inline-block;padding:13px 28px;font-size:15px;font-weight:700;color:#ffffff;text-decoration:none;border-radius:10px\">" + esc(label) + "</a></td></tr></table>";
  }

  private static String page(String title, String pre, String content, String cta) {
    return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"color-scheme\" content=\"light\"><title>" + esc(title) + "</title></head>"
        + "<body style=\"margin:0;padding:0;background:#f4f3fb;font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif\">"
        + "<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;color:transparent\">" + esc(pre) + "</div>"
        + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" bgcolor=\"#f4f3fb\"><tr><td align=\"center\" style=\"padding:28px 12px\">"
        + "<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" style=\"width:100%;max-width:600px\">"
        + "<tr><td bgcolor=\"" + BRAND + "\" style=\"background:linear-gradient(135deg,#7c5cff,#22d3ee);border-radius:18px 18px 0 0;padding:26px 32px\">"
        + "<span style=\"display:inline-block;width:34px;height:34px;line-height:34px;text-align:center;border-radius:10px;background:#ffffff33;color:#fff;font-weight:800;font-size:19px;vertical-align:middle\">G</span>"
        + "<span style=\"font-size:24px;font-weight:800;color:#ffffff;letter-spacing:.01em;vertical-align:middle;margin-left:10px\">Galla</span>"
        + "<div style=\"color:#ffffffd9;font-size:13px;margin-top:6px\">Restaurant billing, made for India</div></td></tr>"
        + "<tr><td bgcolor=\"#ffffff\" style=\"background:#ffffff;padding:30px 32px 26px;border-left:1px solid #e8e5f7;border-right:1px solid #e8e5f7\">"
        + "<h1 style=\"margin:0 0 18px;font-size:22px;line-height:1.3;color:#1f1b3a\">" + esc(title) + "</h1>" + content + cta + "</td></tr>"
        + "<tr><td bgcolor=\"#ffffff\" style=\"background:#ffffff;border:1px solid #e8e5f7;border-top:0;border-radius:0 0 18px 18px;padding:16px 32px 22px;font-size:12px;line-height:1.6;color:#9ca3af\">"
        + "Sent by Galla. Please do not reply to this automatic email.</td></tr>"
        + "</table></td></tr></table></body></html>";
  }
}
