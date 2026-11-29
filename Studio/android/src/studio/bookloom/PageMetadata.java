package studio.bookloom;

import org.json.*;

/** Editorial labels are separate from authored headings and publication folios. */
public final class PageMetadata {
  public static String title(JSONObject page) {
    return page.optString("metadataTitle", page.optString("title"));
  }

  public static String title(JSONObject book, JSONObject page) {
    if (page.has("metadataTitle")) {
      String custom = page.optString("metadataTitle").trim();
      return custom.isEmpty() ? defaultTitle(book, page) : custom;
    }
    String old = page.optString("title").trim();
    boolean generic =
        old.isEmpty()
            || old.matches("(?i)(?:page|story page|scene)(?:[ \t]+[0-9]+)?")
            || page.optBoolean("autoChapterLabel");
    return generic ? defaultTitle(book, page) : old;
  }

  public static String defaultTitle(JSONObject book, JSONObject page) {
    String part = page.optString("section"),
        prefix =
            part.equals(BookStructure.FRONT)
                ? "FRONT"
                : part.equals(BookStructure.BACK) ? "BACK" : "CH1";
    if (part.equals(BookStructure.BODY)) {
      int chapter = 0;
      JSONArray all = book.optJSONArray("pages");
      for (int i = 0; i < all.length(); i++) {
        JSONObject p = all.optJSONObject(i);
        if (p.optString("role").equals("chapter-title")
            || (!BookStructure.active(book) && p.optString("kind").equals("Chapter"))) chapter++;
        if (p.optString("id").equals(page.optString("id"))) break;
      }
      prefix = "CH" + Math.max(1, chapter);
    }
    String folio =
        BookStructure.active(book)
            ? (book.optBoolean("paginationPending") ? "…" : page.optString("printFolio", "?"))
            : number(book, page);
    return prefix + "_pp." + folio;
  }

  public static void title(JSONObject page, String value) {
    String name = value.trim();
    if (name.length() > 200)
      throw new IllegalArgumentException("Keep the metadata title to 200 characters.");
    Model.put(page, "metadataTitle", name);
  }

  public static String number(JSONObject book, JSONObject page) {
    if (BookStructure.active(book))
      return book.optBoolean("paginationPending") ? "Calculating…" : BookStructure.folio(page);
    JSONArray pages = book.optJSONArray("pages");
    for (int i = 0; i < pages.length(); i++)
      if (page.optString("id").equals(pages.optJSONObject(i).optString("id")))
        return Model.folio(book, i);
    return "?";
  }
}
