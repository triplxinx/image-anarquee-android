package studio.bookloom;

import android.text.*;
import java.util.*;
import org.json.*;

/** Plans linked frames without changing the manuscript or touching existing saved revisions. */
public final class FlowEngine {
  final MainActivity a;
  final LayoutRenderer renderer;
  final JSONObject source, c;
  final JSONArray plan = new JSONArray();
  int number = 0, bodyNumber = 0, frontNumber = 0;

  public FlowEngine(MainActivity a, JSONObject source) {
    this.a = a;
    this.source = source;
    this.c = source.optJSONObject("publication");
    renderer = new LayoutRenderer(a, source.optJSONObject("designStudio"));
  }

  public JSONArray build() {
    Publication.validate(c);
    if (BookStructure.active(source)) return new BookLayout(a, source).build();
    JSONArray sources = source.optJSONArray("pages");
    if ("Continuous".equals(c.optString("chapterPlacement"))) {
      StringBuilder text = new StringBuilder();
      JSONArray rich = new JSONArray(), chapterRanges = new JSONArray();
      for (int i = 0; i < sources.length(); i++) {
        JSONObject p = sources.optJSONObject(i);
        chapterRanges.put(
            Model.object(
                "start",
                text.length(),
                "title",
                p.optString("chapterTitle", p.optString("title"))));
        if (c.optBoolean("chapterTitles", true) && !"Page".equals(p.optString("kind"))) {
          int start = text.length();
          text.append(p.optString("title")).append("\n\n");
          rich.put(
              Model.object(
                  "start", start, "end", text.length() - 2, "type", "role", "value", "h1"));
        }
        int start = text.length();
        text.append(p.optString("text"));
        RichText.append(rich, RichText.shifted(p.optJSONArray("rich"), start));
        if (i + 1 < sources.length()) text.append("\n\n");
      }
      if (sources.length() > 0) {
        JSONObject merged =
            Model.object(
                "id",
                "continuous",
                "title",
                source.optString("title"),
                "text",
                text.toString(),
                "rich",
                rich,
                "section",
                "Manuscript",
                "kind",
                "Chapter");
        Model.put(merged, "chapterRanges", chapterRanges);
        if(sources.length()==1){Model.put(merged,"targetPages",sources.optJSONObject(0).optInt("targetPages"));Model.put(merged,"minimumPages",sources.optJSONObject(0).optInt("minimumPages"));}
        flow(merged, false);
      }
      return plan;
    }
    for (int i = 0; i < sources.length(); i++) {
      JSONObject p = sources.optJSONObject(i);
      if ("Blank".equals(p.optString("kind"))) {
        blank(p.optString("id") + ":0", p.optString("title"), p.optString("section"));
        continue;
      }
      boolean heading =
          c.optBoolean("chapterTitles", true)
              && !"Scene".equals(p.optString("kind"))
              && !"Page".equals(p.optString("kind"));
      if ("Right-hand page".equals(c.optString("chapterPlacement"))
          && "Chapter".equals(p.optString("kind"))
          && (number + 1) % 2 == 0)
        blank(p.optString("id") + ":recto", "Intentional blank", p.optString("section"));
      flow(p, heading);
    }
    return plan;
  }

  void blank(String key, String title, String part) {
    JSONObject d = newDoc(key, title, c.optJSONObject("print"));
    Model.put(d, "flowBlank", true);
    number++;
    if (part.equals("Front matter")) frontNumber++;
    else bodyNumber++;
    plan.put(d);
  }

  JSONObject newDoc(String key, String name, JSONObject settings) {
    JSONObject d = LayoutModel.doc("page", name, settings);
    Model.put(d, "flowManaged", true);
    Model.put(d, "flowKey", key);
    return d;
  }

  void flow(JSONObject p, boolean heading) {
    String text = p.optString("text");
    JSONArray rich = p.optJSONArray("rich");
    int offset = 0, page = 0;
    boolean once = false;
    while (offset < text.length() || !once || page < p.optInt("minimumPages", 0)) {
      if (Thread.currentThread().isInterrupted())
        throw new IllegalStateException("Reflow interrupted.");
      if (plan.length() > 3000)
        throw new IllegalArgumentException(
            "Layout exceeds 3000 pages. Increase the text area or reduce type size.");
      once = true;
      String key = p.optString("id") + ":" + page;
      JSONObject override = c.optJSONObject("overrides").optJSONObject(key),
          print = override == null ? c.optJSONObject("print") : override.optJSONObject("settings");
      if (print == null) print = c.optJSONObject("print");
      JSONArray frames =
          override == null
              ? Publication.frames(c, print, heading && page == 0)
              : override.optJSONArray("frames");
      if (frames == null || frames.length() == 0)
        throw new IllegalArgumentException(
            "A linked page has no body frames. Restore the default frames in Reflow settings.");
      JSONObject d = newDoc(key, p.optString("title") + " · " + (page + 1), print);
      Model.put(d, "sourceId", p.optString("id"));
      Model.put(d, "flowSection", p.optString("section"));
      JSONArray layers = d.optJSONArray("layers");
      if (heading && page == 0) {
        JSONObject title =
            LayoutModel.text(
                p.optString("title"),
                0,
                0,
                print.optDouble("trimW") - 2 * c.optDouble("margin"),
                1000);
        Model.put(title, "pt", c.optDouble("chapterPt", 24));
        Model.put(title, "align", c.optString("titleAlign", "left"));
        Model.put(
            title,
            "rich",
            new JSONArray()
                .put(
                    Model.object(
                        "start", 0, "end", p.optString("title").length(), "type", "bold")));
        double titleHeight = Math.max(18, renderer.textLayout(title).getHeight() / 10.0 + 1);
        Model.put(d, "flowTitleHeight", titleHeight);
        if (override == null && !c.has("customFrames") && titleHeight > 18) {
          double extra = titleHeight - 18;
          for (int j = 0; j < frames.length(); j++) {
            JSONObject frame = frames.optJSONObject(j);
            Model.put(frame, "y", frame.optDouble("y") + extra);
            Model.put(frame, "h", frame.optDouble("h") - extra);
            if (frame.optDouble("h") < 5)
              throw new IllegalArgumentException(
                  "The chapter title leaves no body space. Reduce its type size or use a larger page.");
          }
        }
      }
      number++;
      boolean front = "Front matter".equals(p.optString("section"));
      String folio = front ? Model.roman(++frontNumber) : String.valueOf(++bodyNumber);
      JSONObject headerSource = p;
      if ("Page".equals(p.optString("kind")) && p.has("chapterTitle")) {
        headerSource = LayoutModel.copy(p);
        Model.put(headerSource, "title", p.optString("chapterTitle"));
      }
      JSONArray ranges = p.optJSONArray("chapterRanges");
      if (ranges != null) {
        headerSource = LayoutModel.copy(p);
        for (int j = 0; j < ranges.length(); j++)
          if (ranges.optJSONObject(j).optInt("start") <= offset)
            Model.put(headerSource, "title", ranges.optJSONObject(j).optString("title"));
      }
      decorate(d, headerSource, folio, heading && page == 0);
      int before = offset;
      int cap = c.optInt("maxCharsPerPage", 0);
      int remaining=text.codePointCount(offset,text.length());
      int target=p.optInt("targetPages",0);
      // A desired count balances one source, but geometry and character caps always win.
      // Targets needing empty text slices are inapplicable; legacy minimumPages pads explicitly.
      if(target>0 && target<=text.codePointCount(0,text.length()) && page<target){
        int balanced=(remaining+target-page-1)/(target-page);
        if(cap==0 || balanced<cap)cap=balanced;
      }
      int pageEnd = cap>0 ? text.offsetByCodePoints(offset,Math.min(cap,remaining)) : text.length();
      for (int i = 0; i < frames.length(); i++) {
        JSONObject box = LayoutModel.copy(frames.optJSONObject(i));
        Model.put(box, "id", Model.id());
        Model.put(box, "flowRole", "body");
        int end = offset;
        if (offset < text.length()) {
          JSONObject measurement = LayoutModel.copy(box);
          Model.put(measurement, "text", text.substring(offset, pageEnd));
          Model.put(measurement, "rich", RichText.slice(rich, offset, pageEnd));
          StaticLayout layout = renderer.textLayout(measurement);
          if (!c.optBoolean("autoFlow", true) && i == frames.length() - 1) {
            end = pageEnd;
          } else if (layout.getHeight() <= box.optDouble("h") * 10 + .1) {
            end = pageEnd;
          } else {
            int lines = 0;
            while (lines < layout.getLineCount()
                && layout.getLineBottom(lines) <= box.optDouble("h") * 10 + .1) lines++;
            if (lines == 0)
              throw new IllegalArgumentException(
                  "A body frame cannot fit one line at this type size.");
            end = offset + layout.getLineEnd(lines - 1);
            while (lines > 0) {
              JSONObject prefix = LayoutModel.copy(measurement);
              Model.put(prefix, "text", text.substring(offset, end));
              Model.put(prefix, "rich", RichText.slice(rich, offset, end));
              if (renderer.textLayout(prefix).getHeight() <= box.optDouble("h") * 10 + .1) break;
              lines--;
              if (lines == 0)
                throw new IllegalArgumentException(
                    "A frame cannot fit one complete line at this type size.");
              end = offset + layout.getLineEnd(lines - 1);
            }
          }
        }
        Model.put(box, "text", text.substring(offset, end));
        Model.put(box, "rich", RichText.slice(rich, offset, end));
        Model.put(box, "flowFrom", offset);
        Model.put(box, "flowTo", end);
        layers.put(box);
        offset = end;
      }
      plan.put(d);
      if (offset == before && offset < text.length())
        throw new IllegalArgumentException("No text fits the page frames.");
      page++;
      if (!c.optBoolean("autoFlow", true)) break;
    }
  }

  void decorate(JSONObject d, JSONObject p, String folio, boolean heading) {
    JSONObject print = d.optJSONObject("settings");
    double b = print.optDouble("bleed"),
        w = print.optDouble("trimW"),
        h = print.optDouble("trimH"),
        m = c.optDouble("margin");
    JSONArray layers = d.optJSONArray("layers");
    if (c.optBoolean("runningHeader", true)) {
      JSONObject header =
          LayoutModel.text(
              expand(c.optString("header"), p, folio),
              b + m,
              b + c.optDouble("headerY", 4),
              w - 2 * m,
              8);
      Model.put(header, "pt", 8);
      Model.put(header, "maxLines", 1);
      Model.put(header, "flowRole", "header");
      layers.put(header);
    }
    if (heading) {
      JSONObject title =
          LayoutModel.text(
              p.optString("title"),
              b + m,
              b + c.optDouble("chapterY", m),
              w - 2 * m,
              d.optDouble("flowTitleHeight", 18));
      Model.put(title, "pt", c.optDouble("chapterPt", 24));
      Model.put(title, "align", c.optString("titleAlign", "left"));
      Model.put(
          title,
          "rich",
          new JSONArray()
              .put(Model.object("start", 0, "end", p.optString("title").length(), "type", "bold")));
      Model.put(title, "flowRole", "chapter");
      layers.put(title);
    }
    String footer = expand(c.optString("footer", "{page}"), p, folio);
    if (!footer.isEmpty()) {
      JSONObject f =
          LayoutModel.text(footer, b + m, b + h - c.optDouble("footerBottom", 4) - 7, w - 2 * m, 7);
      Model.put(f, "pt", 8);
      Model.put(f, "maxLines", 1);
      Model.put(f, "align", "center");
      Model.put(f, "flowRole", "footer");
      layers.put(f);
    }
  }

  String expand(String s, JSONObject p, String page) {
    return s.replace("{book}", source.optString("title"))
        .replace("{author}", source.optString("author"))
        .replace("{chapter}", p.optString("title"))
        .replace("{page}", page);
  }

  public static void commit(JSONObject book, JSONArray planned) {
    JSONObject studio = LayoutModel.studio(book);
    JSONArray existing = studio.optJSONArray("documents"),
        next = new JSONArray(),
        archive = studio.optJSONArray("flowArchive");
    if (archive == null) {
      archive = new JSONArray();
      Model.put(studio, "flowArchive", archive);
    }
    Map<String, JSONObject> old = new LinkedHashMap<>();
    int first = -1;
    for (int i = 0; i < existing.length(); i++) {
      JSONObject d = existing.optJSONObject(i);
      if (d.optBoolean("flowManaged")) {
        if (first < 0) first = i;
        old.put(d.optString("flowKey"), d);
      }
    }
    if (first < 0) first = existing.length();
    ArrayList<JSONObject> finalPages = new ArrayList<>();
    for (int i = 0; i < planned.length(); i++) {
      JSONObject fresh = planned.optJSONObject(i), current = old.remove(fresh.optString("flowKey"));
      if (current == null) {
        for (int j = archive.length() - 1; j >= 0; j--) {
          JSONObject archived = archive.optJSONObject(j);
          if (fresh.optString("flowKey").equals(archived.optString("flowKey"))) {
            current = archived;
            archive.remove(j);
            break;
          }
        }
      }
      if (current != null) {
        JSONObject before = LayoutModel.snapshot(current, "Before latest automatic reflow", "");
        Model.put(before, "automatic", true);
        JSONArray revisions = current.optJSONArray("revisions");
        for (int j = revisions.length() - 1; j >= 0; j--)
          if (revisions.optJSONObject(j).optBoolean("automatic")) revisions.remove(j);
        revisions.put(before);
        JSONArray layers = fresh.optJSONArray("layers"), oldLayers = current.optJSONArray("layers");
        Map<String, ArrayList<String>> roleIds = new HashMap<>();
        for (int j = 0; j < oldLayers.length(); j++) {
          JSONObject layer = oldLayers.optJSONObject(j);
          String role = layer.optString("flowRole");
          if (!role.isEmpty()) {
            if (!roleIds.containsKey(role)) roleIds.put(role, new ArrayList<>());
            roleIds.get(role).add(layer.optString("id"));
          }
        }
        Map<String, Integer> used = new HashMap<>();
        for (int j = 0; j < layers.length(); j++) {
          JSONObject layer = layers.optJSONObject(j);
          String role = layer.optString("flowRole");
          int at = used.containsKey(role) ? used.get(role) : 0;
          ArrayList<String> ids = roleIds.get(role);
          if (ids != null && at < ids.size()) Model.put(layer, "id", ids.get(at));
          used.put(role, at + 1);
        }
        LinkedHashMap<String, JSONObject> freshLayers = new LinkedHashMap<>();
        for (int j = 0; j < layers.length(); j++) {
          JSONObject layer = layers.optJSONObject(j);
          freshLayers.put(layer.optString("id"), layer);
        }
        JSONArray ordered = new JSONArray();
        for (int j = 0; j < oldLayers.length(); j++) {
          JSONObject oldLayer = oldLayers.optJSONObject(j);
          if (oldLayer.optString("flowRole").isEmpty()) ordered.put(oldLayer);
          else {
            JSONObject replacement = freshLayers.remove(oldLayer.optString("id"));
            if (replacement != null) ordered.put(replacement);
          }
        }
        for (JSONObject remaining : freshLayers.values()) ordered.put(remaining);
        layers = ordered;
        Model.put(current, "name", fresh.optString("name"));
        Model.put(current, "settings", fresh.optJSONObject("settings"));
        Model.put(current, "layers", layers);
        Model.put(current, "flowBlank", fresh.optBoolean("flowBlank"));
        for (String key :
            new String[] {
              "sourceId",
              "sourceRole",
              "sourcePart",
              "sourceName",
              "chapterName",
              "sourceHideFolio",
              "sourceOpening",
              "sourceGeneratedText",
              "physical",
              "folio",
              "recto",
              "showFolio",
              "autoBlank"
            }) if (fresh.has(key)) Model.put(current, key, fresh.opt(key));
        fresh = current;
      }
      finalPages.add(fresh);
    }
    for (JSONObject orphan : old.values()) archive.put(orphan);
    for (int i = 0; i <= existing.length(); i++) {
      if (i == first) for (JSONObject d : finalPages) next.put(d);
      if (i < existing.length() && !existing.optJSONObject(i).optBoolean("flowManaged"))
        next.put(existing.optJSONObject(i));
    }
    Model.put(studio, "documents", next);
    if (BookStructure.active(book)) BookStructure.applyPlan(book, new JSONArray(finalPages));
  }
}
