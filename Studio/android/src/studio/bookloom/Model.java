package studio.bookloom;

import java.util.*;
import org.json.*;

/** Native data layer. Stable IDs keep quotes attached when the outline moves. */
public final class Model {
  public static String id() {
    return UUID.randomUUID().toString();
  }

  public static JSONObject object(Object... pairs) {
    JSONObject o = new JSONObject();
    try {
      for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
    } catch (JSONException e) {
      throw new IllegalArgumentException(e);
    }
    return o;
  }

  public static JSONObject blank() {
    return object("format", "bookloom", "schema", 1, "books", new JSONArray());
  }

  public static JSONObject book(String title, String author) {
    return object(
        "id",
        id(),
        "title",
        title,
        "author",
        author,
        "goal",
        50000,
        "pages",
        new JSONArray(),
        "glossary",
        new JSONArray(),
        "trash",
        new JSONArray(),
        "updated",
        System.currentTimeMillis());
  }

  public static JSONObject page(String title, String kind, String section) {
    JSONArray versions = new JSONArray();
    JSONObject v = version("", "First draft");
    versions.put(v);
    return object(
        "id",
        id(),
        "title",
        title,
        "kind",
        kind,
        "section",
        section,
        "text",
        "",
        "notes",
        "",
        "locked",
        false,
        "status",
        "Draft",
        "versions",
        versions,
        "active",
        v.optString("id"));
  }

  public static JSONObject version(String text, String label) {
    return object("id", id(), "text", text, "label", label, "at", System.currentTimeMillis());
  }

  public static int words(String text) {
    String t = text.trim();
    return t.isEmpty() ? 0 : t.split("\\s+").length;
  }

  public static int total(JSONObject book) {
    int n = 0;
    JSONArray a = book.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++) n += words(a.optJSONObject(i).optString("text"));
    return n;
  }

  public static String manuscript(JSONObject book) {
    if (BookStructure.active(book)) return BookStructure.manuscript(book);
    StringBuilder s =
        new StringBuilder(book.optString("title"))
            .append('\n')
            .append(book.optString("author"))
            .append("\n\n");
    JSONArray a = book.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++) {
      JSONObject p = a.optJSONObject(i);
      s.append(p.optString("title")).append("\n\n").append(p.optString("text")).append("\n\n");
    }
    return s.toString();
  }

  public static void put(JSONObject o, String key, Object value) {
    try {
      o.put(key, value);
    } catch (JSONException e) {
      throw new IllegalArgumentException(e);
    }
  }

  public static JSONArray moved(JSONArray a, int from, int to) {
    if (from < 0 || to < 0 || from >= a.length() || to >= a.length()) return a;
    ArrayList<Object> l = new ArrayList<>();
    for (int i = 0; i < a.length(); i++) l.add(a.opt(i));
    Object p = l.remove(from);
    l.add(to, p);
    return new JSONArray(l);
  }

  public static void validate(JSONObject root) throws JSONException {
    if (!"bookloom".equals(root.optString("format"))
        || root.optInt("schema") != 1
        || !root.has("books")) throw new JSONException("Choose a Bookloom backup (schema 1).");
    JSONArray books = root.getJSONArray("books");
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < books.length(); i++) {
      JSONObject b = books.getJSONObject(i);
      required(b, "id");
      required(b, "title");
      if (!ids.add(b.getString("id"))) throw new JSONException("Duplicate book ID.");
      if (b.has("publication"))
        try {
          Publication.validate(b.getJSONObject("publication"));
        } catch (Exception e) {
          throw new JSONException("Invalid publication template: " + e.getMessage());
        }
      if (b.has("designStudio")) LayoutModel.validateStudio(b.getJSONObject("designStudio"));
      b.getJSONArray("glossary");
      b.getJSONArray("trash");
      JSONArray pages = b.getJSONArray("pages");
      Set<String> pids = new HashSet<>();
      for (int j = 0; j < pages.length(); j++) {
        JSONObject p = pages.getJSONObject(j);
        required(p, "id");
        required(p, "title");
        p.getString("text");
        if (!pids.add(p.getString("id"))) throw new JSONException("Duplicate page ID.");
        JSONArray vv = p.getJSONArray("versions");
        if (vv.length() == 0) throw new JSONException("Missing text history.");
        for (int k = 0; k < vv.length(); k++) {
          JSONObject v = vv.getJSONObject(k);
          required(v, "id");
          v.getString("text");
        }
      }
    }
  }

  private static void required(JSONObject o, String k) throws JSONException {
    if (o.getString(k).trim().isEmpty()) throw new JSONException("Missing " + k);
  }

  public static String roman(int value) {
    String[] s = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
    int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    StringBuilder r = new StringBuilder();
    for (int i = 0; i < v.length; i++)
      while (value >= v[i]) {
        r.append(s[i]);
        value -= v[i];
      }
    return r.toString().toLowerCase(Locale.ROOT);
  }

  public static String folio(JSONObject book, int index) {
    JSONArray a = book.optJSONArray("pages");
    if (BookStructure.active(book)) return BookStructure.folio(a.optJSONObject(index));
    int front = 0, body = 0;
    for (int i = 0; i <= index; i++) {
      JSONObject p = a.optJSONObject(i);
      if ("Front matter".equals(p.optString("section"))) front++;
      else body++;
    }
    return "Front matter".equals(a.optJSONObject(index).optString("section"))
        ? roman(front)
        : String.valueOf(body);
  }
}
