package studio.bookloom;

import java.util.*;
import org.json.*;

/** Canonical book order and folios. Stable record IDs are distinct from visible page numbers. */
public final class BookStructure {
  public static final String FRONT = "Front matter", BODY = "Manuscript", BACK = "Back matter";

  public static boolean active(JSONObject b) {
    return b != null && b.optInt("bookStructure") >= 1;
  }

  public static boolean automatic(JSONObject p) {
    return p.optBoolean("autoBlank") || p.optBoolean("generated");
  }

  public static String title(JSONObject p) {
    if ("chapter-title".equals(p.optString("role")) && !p.optString("text").trim().isEmpty())
      return p.optString("text").trim().split("\\n", 2)[0];
    return p.optString("title");
  }

  public static JSONObject page(String label, String role, String section) {
    JSONObject p =
        Model.page(
            label,
            role.equals("chapter-title")
                ? "Chapter"
                : role.equals("story")
                    ? "Page"
                    : role.equals("blank")
                        ? "Blank"
                        : role.equals("title") ? "Title page" : section,
            section);
    Model.put(p, "role", role);
    Model.put(
        p,
        "rectoStart",
        !role.equals("story") && !role.equals("blank") && !role.equals("copyright"));
    Model.put(
        p,
        "hideFolio",
        role.equals("title")
            || role.equals("chapter-title")
            || role.equals("copyright")
            || role.equals("dedication")
            || role.equals("blank"));
    if (role.equals("chapter-title")) {
      Model.put(p, "text", label);
      Model.put(p, "autoChapterLabel", label.matches("Chapter [0-9]+ title"));
    }
    if (Arrays.asList("contents", "glossary", "quotations", "index").contains(role))
      Model.put(p, "generated", true);
    return p;
  }

  public static JSONObject find(JSONObject b, String role) {
    JSONArray a = b.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++)
      if (role.equals(a.optJSONObject(i).optString("role"))) return a.optJSONObject(i);
    return null;
  }

  public static JSONObject ensure(JSONObject b, String label, String role, String part) {
    JSONObject p = find(b, role);
    if (p == null) {
      p = page(label, role, part);
      b.optJSONArray("pages").put(p);
    }
    return p;
  }

  public static void initialize(JSONObject b, boolean live) {
    if (active(b)) return;
    Model.put(b, "bookStructure", 1);
    Model.put(
        b,
        "paginationOptions",
        Model.object("chapterRecto", true, "matterRecto", true, "showChapterFolio", false));
    JSONArray old = b.optJSONArray("pages"), next = new JSONArray();
    boolean hasTitle = false, hasChapter = false;
    for (int i = 0; i < old.length(); i++) {
      JSONObject p = old.optJSONObject(i);
      String kind = p.optString("kind"), part = p.optString("section", BODY);
      if (kind.equals("Chapter") && part.equals(BODY)) {
        if (p.optString("text").isEmpty()) {
          Model.put(p, "role", "chapter-title");
          Model.put(p, "text", p.optString("title"));
          Model.put(p, "rectoStart", true);
          Model.put(p, "hideFolio", true);
          next.put(p);
        } else {
          JSONObject opener = page(p.optString("title"), "chapter-title", BODY);
          next.put(opener);
          Model.put(p, "kind", "Page");
          Model.put(p, "role", "story");
          next.put(p);
        }
        hasChapter = true;
      } else {
        if (part.equals(FRONT) && p.optString("title").equalsIgnoreCase("Title page")) {
          Model.put(p, "role", "title");
          Model.put(p, "rectoStart", true);
          Model.put(p, "hideFolio", true);
          hasTitle = true;
        }
        if (part.equals(BODY) && !kind.equals("Blank")) {
          if (!hasChapter) {
            next.put(page("Chapter 1 title", "chapter-title", BODY));
            hasChapter = true;
          }
          Model.put(p, "role", "story");
        }
        next.put(p);
      }
    }
    if (!hasTitle) {
      JSONArray withTitle = new JSONArray().put(page("Title page", "title", FRONT));
      for (int i = 0; i < next.length(); i++) withTitle.put(next.opt(i));
      next = withTitle;
    }
    if (!hasChapter) next.put(page("Chapter 1 title", "chapter-title", BODY));
    Model.put(b, "pages", next);
    JSONObject c = Publication.config(b);
    if (live) Model.put(c, "enabled", true);
    if (b.optJSONArray("glossary").length() > 0) references(b);
    normalize(b);
  }

  public static void prepare(JSONObject p) {
    String kind = p.optString("kind"), part = p.optString("section");
    if (part.equals(FRONT) || part.equals(BACK)) {
      String[] labels =
          part.equals(FRONT)
              ? new String[] {
                "Title page", "Copyright", "Dedication", "Contents", "Foreword", "Preface"
              }
              : new String[] {
                "Afterword",
                "Acknowledgments",
                "Glossary",
                "Quotations & sources",
                "Index",
                "About the author"
              };
      String[] roles =
          part.equals(FRONT)
              ? new String[] {"title", "copyright", "dedication", "contents", "foreword", "preface"}
              : new String[] {
                "afterword", "acknowledgments", "glossary", "quotations", "index", "about"
              };
      for (int i = 0; i < labels.length; i++)
        if (labels[i].equalsIgnoreCase(p.optString("title"))) {
          JSONObject defaults = page(labels[i], roles[i], part);
          for (String key : new String[] {"role", "rectoStart", "hideFolio", "generated"})
            if (defaults.has(key)) Model.put(p, key, defaults.opt(key));
          return;
        }
    }
    if (kind.equals("Chapter") && part.equals(BODY)) {
      Model.put(p, "role", "chapter-title");
      Model.put(p, "rectoStart", true);
      Model.put(p, "hideFolio", true);
      if (p.optString("text").isEmpty()) {
        Model.put(p, "text", p.optString("title"));
        Model.put(p, "autoChapterLabel", p.optString("title").matches("Chapter [0-9]+ title"));
      }
    } else if (part.equals(BODY) && !kind.equals("Blank")) {
      Model.put(p, "role", "story");
      Model.put(p, "rectoStart", false);
    } else if (!p.has("role")) {
      Model.put(p, "role", kind.equals("Blank") ? "blank" : "matter");
      Model.put(p, "rectoStart", !kind.equals("Blank"));
    }
  }

  static int rank(JSONObject p) {
    String r = p.optString("role");
    String[] roles =
        FRONT.equals(p.optString("section"))
            ? new String[] {"title", "copyright", "dedication", "contents", "foreword", "preface"}
            : new String[] {
              "afterword", "acknowledgments", "glossary", "quotations", "index", "about"
            };
    for (int i = 0; i < roles.length; i++) if (roles[i].equals(r)) return i;
    return roles.length;
  }

  public static JSONArray ordered(JSONObject b) {
    ArrayList<JSONObject> front = new ArrayList<>(),
        body = new ArrayList<>(),
        back = new ArrayList<>();
    JSONArray a = b.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++) {
      JSONObject p = a.optJSONObject(i);
      if (p.optBoolean("autoBlank")) continue;
      String section = p.optString("section", BODY);
      (section.equals(FRONT) ? front : section.equals(BACK) ? back : body).add(p);
    }
    front.sort((a1, b1) -> Integer.compare(rank(a1), rank(b1)));
    back.sort((a1, b1) -> Integer.compare(rank(a1), rank(b1)));
    JSONArray out = new JSONArray();
    for (JSONObject p : front) out.put(p);
    for (JSONObject p : body) out.put(p);
    for (JSONObject p : back) out.put(p);
    return out;
  }

  public static boolean recto(JSONObject b, JSONObject p) {
    JSONObject o = b.optJSONObject("paginationOptions");
    if (p.optString("role").equals("chapter-title"))
      return o == null || o.optBoolean("chapterRecto", true);
    return p.optBoolean("rectoStart") && (o == null || o.optBoolean("matterRecto", true));
  }

  public static JSONObject blankBefore(JSONObject p, String part) {
    JSONObject blank = page("Intentional blank", "blank", part);
    Model.put(blank, "id", "recto-before-" + p.optString("id"));
    Model.put(blank, "autoBlank", true);
    Model.put(blank, "rectoStart", false);
    return blank;
  }

  public static void normalize(JSONObject b) {
    if (!active(b)) return;
    if (b.optJSONObject("paginationOptions") == null)
      Model.put(
          b,
          "paginationOptions",
          Model.object("chapterRecto", true, "matterRecto", true, "showChapterFolio", false));
    JSONArray ordered = ordered(b), out = new JSONArray();
    int chapterNumber = 0;
    for (int j = 0; j < ordered.length(); j++) {
      JSONObject p = ordered.optJSONObject(j);
      if (p.optString("role").equals("chapter-title")) {
        chapterNumber++;
        if (p.optBoolean("autoChapterLabel")) {
          String text = "Chapter " + chapterNumber + " title";
          Model.put(p, "title", text);
          Model.put(p, "text", text);
        }
      }
    }
    int physical = 1, front = 0, body = 0;
    for (int i = 0; i < ordered.length(); i++) {
      JSONObject p = ordered.optJSONObject(i);
      if ((recto(b, p) || (!p.optString("section").equals(FRONT) && body == 0))
          && physical % 2 == 0) {
        String part = p.optString("section");
        if (!part.equals(FRONT) && body == 0) part = FRONT;
        JSONObject blank = blankBefore(p, part);
        int n = part.equals(FRONT) ? ++front : ++body;
        label(
            blank,
            physical++,
            part.equals(FRONT) ? Model.roman(n) : "" + n,
            part.equals(FRONT) ? Model.roman(n) : "" + n,
            1,
            false);
        out.put(blank);
      }
      int span = Math.max(1, p.optInt("printSpan", 1));
      boolean prelim = p.optString("section").equals(FRONT);
      int start = prelim ? front + 1 : body + 1;
      String first = prelim ? Model.roman(start) : "" + start,
          last = prelim ? Model.roman(start + span - 1) : "" + (start + span - 1);
      boolean show = !p.optBoolean("hideFolio");
      if (p.optString("role").equals("chapter-title"))
        show = b.optJSONObject("paginationOptions").optBoolean("showChapterFolio", false);
      label(p, physical, first, last, span, show);
      out.put(p);
      physical += span;
      if (prelim) front += span;
      else body += span;
    }
    Model.put(b, "pages", out);
    Model.put(b, "physicalPageCount", physical - 1);
    updateGenerated(b, b.optJSONArray("printPlan"));
  }

  static void label(JSONObject p, int physical, String first, String last, int span, boolean show) {
    Model.put(p, "printPhysical", physical);
    Model.put(p, "printFolio", first);
    Model.put(p, "printLastFolio", last);
    Model.put(p, "printSpan", span);
    Model.put(p, "printSide", physical % 2 == 1 ? "recto" : "verso");
    Model.put(p, "printShowFolio", show);
  }

  public static String folio(JSONObject p) {
    String first = p.optString("printFolio", "?");
    String last = p.optString("printLastFolio", first);
    return first.equals(last) ? first : first + "–" + last;
  }

  public static String label(JSONObject p) {
    return folio(p)
        + " · "
        + title(p)
        + " · "
        + p.optString("printSide")
        + " · physical page "
        + p.optInt("printPhysical")
        + (!p.optBoolean("printShowFolio") ? " (number hidden in print)" : "");
  }

  public static int insertAt(JSONObject b, JSONObject current) {
    JSONArray a = b.optJSONArray("pages");
    if (current != null
        && BODY.equals(current.optString("section"))
        && !current.optBoolean("autoBlank")) {
      for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) == current) return i + 1;
    }
    for (int i = 0; i < a.length(); i++)
      if (BACK.equals(a.optJSONObject(i).optString("section"))) return i;
    return a.length();
  }

  public static void frontMatter(JSONObject b) {
    ensure(b, "Title page", "title", FRONT);
    ensure(b, "Copyright", "copyright", FRONT);
    ensure(b, "Dedication", "dedication", FRONT);
    ensure(b, "Contents", "contents", FRONT);
    ensure(b, "Foreword", "foreword", FRONT);
    ensure(b, "Preface", "preface", FRONT);
    normalize(b);
  }

  public static void backMatter(JSONObject b) {
    ensure(b, "Afterword", "afterword", BACK);
    ensure(b, "Acknowledgments", "acknowledgments", BACK);
    ensure(b, "About the author", "about", BACK);
    references(b);
  }

  public static void references(JSONObject b) {
    ensure(b, "Contents", "contents", FRONT);
    ensure(b, "Glossary", "glossary", BACK);
    ensure(b, "Quotations & sources", "quotations", BACK);
    ensure(b, "Index", "index", BACK);
    normalize(b);
  }

  public static void applyPlan(JSONObject b, JSONArray plan) {
    if (!active(b)) return;
    Map<String, JSONObject> records = new HashMap<>();
    JSONArray a = b.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++)
      if (!a.optJSONObject(i).optBoolean("autoBlank"))
        records.put(a.optJSONObject(i).optString("id"), a.optJSONObject(i));
    Map<String, ArrayList<JSONObject>> by = new LinkedHashMap<>();
    for (int i = 0; i < plan.length(); i++) {
      JSONObject d = plan.optJSONObject(i);
      String id = d.optString("sourceId");
      if (!d.optBoolean("autoBlank") && records.containsKey(id)) {
        if (!by.containsKey(id)) by.put(id, new ArrayList<>());
        by.get(id).add(d);
      }
    }
    for (String id : by.keySet()) {
      JSONObject p = records.get(id);
      ArrayList<JSONObject> leaves = by.get(id);
      JSONObject first = leaves.get(0), last = leaves.get(leaves.size() - 1);
      label(
          p,
          first.optInt("physical"),
          first.optString("folio"),
          last.optString("folio"),
          leaves.size(),
          first.optBoolean("showFolio"));
      if (first.has("sourceGeneratedText"))
        Model.put(p, "generatedText", first.optString("sourceGeneratedText"));
    }
    Model.put(b, "printPlan", plan);
    normalize(b);
    Model.put(b, "paginationPending", false);
  }

  public static String reference(JSONObject b, JSONObject q, JSONArray plan) {
    String id = q.optString("pageId");
    JSONObject p = null;
    JSONArray pages = b.optJSONArray("pages");
    for (int i = 0; i < pages.length(); i++)
      if (id.equals(pages.optJSONObject(i).optString("id"))) p = pages.optJSONObject(i);
    if (p == null) return "source page unavailable";
    int from = q.optInt("startOffset", -1), to = q.optInt("endOffset", from);
    String excerpt = q.optString("excerpt");
    if (from >= 0 && !excerpt.isEmpty()) {
      int found = text(p).indexOf(excerpt);
      if (found < 0) return "source changed—check quotation";
      int best = found, next = found;
      while ((next = text(p).indexOf(excerpt, next + 1)) >= 0)
        if (Math.abs(next - from) < Math.abs(best - from)) best = next;
      from = best;
      to = from + excerpt.length();
    }
    String first = "", last = "";
    if (plan != null)
      for (int i = 0; i < plan.length(); i++) {
        JSONObject d = plan.optJSONObject(i);
        if (!id.equals(d.optString("sourceId"))) continue;
        if (from < 0) {
          if (first.isEmpty()) first = d.optString("folio");
          last = d.optString("folio");
          continue;
        }
        JSONArray l = d.optJSONArray("layers");
        for (int j = 0; j < l.length(); j++) {
          JSONObject box = l.optJSONObject(j);
          if ((!box.has("flowFrom") && d.optString("sourceRole").equals("chapter-title"))
              || (box.has("flowFrom")
                  && box.optInt("flowTo") > from
                  && box.optInt("flowFrom") < Math.max(from + 1, to))) {
            if (first.isEmpty()) first = d.optString("folio");
            last = d.optString("folio");
          }
        }
      }
    if (first.isEmpty()) return folio(p);
    return first.equals(last) ? first : first + "–" + last;
  }

  public static Map<String, String> generated(JSONObject b, JSONArray plan) {
    Map<String, String> out = new HashMap<>();
    JSONArray pages = ordered(b);
    Map<String, String> starts = new HashMap<>();
    if (plan != null)
      for (int i = 0; i < plan.length(); i++) {
        JSONObject d = plan.optJSONObject(i);
        if (!starts.containsKey(d.optString("sourceId")))
          starts.put(d.optString("sourceId"), d.optString("folio"));
      }
    StringBuilder toc = new StringBuilder();
    for (int i = 0; i < pages.length(); i++) {
      JSONObject p = pages.optJSONObject(i);
      String role = p.optString("role");
      if (role.equals("chapter-title")
          || (!p.optString("section").equals(BODY)
              && !Arrays.asList("title", "copyright", "dedication", "contents", "blank")
                  .contains(role))) {
        String ref = starts.get(p.optString("id"));
        if (ref == null) ref = p.optString("printFolio", "…");
        toc.append(title(p)).append("    ").append(ref).append('\n');
      }
    }
    out.put("contents", toc.toString());
    ArrayList<JSONObject> entries = new ArrayList<>();
    JSONArray glossary = b.optJSONArray("glossary");
    if (glossary != null)
      for (int i = 0; i < glossary.length(); i++) entries.add(glossary.optJSONObject(i));
    entries.sort((a, c) -> a.optString("term").compareToIgnoreCase(c.optString("term")));
    StringBuilder terms = new StringBuilder(),
        quotes = new StringBuilder(),
        index = new StringBuilder();
    for (JSONObject q : entries) {
      String ref = reference(b, q, plan);
      terms
          .append(q.optString("term"))
          .append("\n")
          .append(q.optString("definition"))
          .append("\nSource page: ")
          .append(ref)
          .append("\n\n");
      if (!q.optString("excerpt").isEmpty()) quotes.append(q.optString("excerpt")).append('\n');
      quotes
          .append(q.optString("term"))
          .append(" — ")
          .append(q.optString("definition"))
          .append('\n');
      if (!q.optString("source").isEmpty()) quotes.append(q.optString("source")).append('\n');
      quotes.append("Captured on page ").append(ref).append("\n\n");
      index.append(q.optString("term")).append("    ").append(ref).append('\n');
    }
    out.put("glossary", terms.toString());
    out.put("quotations", quotes.toString());
    out.put("index", index.toString());
    return out;
  }

  public static void updateGenerated(JSONObject b, JSONArray plan) {
    Map<String, String> fields = generated(b, plan);
    JSONArray pages = b.optJSONArray("pages");
    for (int i = 0; i < pages.length(); i++) {
      JSONObject p = pages.optJSONObject(i);
      if (p.optBoolean("generated"))
        Model.put(p, "generatedText", fields.getOrDefault(p.optString("role"), ""));
    }
  }

  public static String text(JSONObject p) {
    return p.optBoolean("generated") ? p.optString("generatedText") : p.optString("text");
  }

  public static String manuscript(JSONObject book) {
    StringBuilder text = new StringBuilder();
    JSONArray pages = ordered(book);
    for (int i = 0; i < pages.length(); i++) {
      JSONObject p = pages.optJSONObject(i);
      String role = p.optString("role"), content = text(p);
      if (!Arrays.asList("story", "title", "chapter-title", "copyright", "dedication", "blank")
          .contains(role)) text.append(title(p)).append("\n\n");
      if (!content.isEmpty()) text.append(content).append("\n\n");
    }
    return text.toString();
  }
}
