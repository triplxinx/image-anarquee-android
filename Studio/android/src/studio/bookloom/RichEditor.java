package studio.bookloom;

import android.app.*;
import android.graphics.*;
import android.text.*;
import android.text.style.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public final class RichEditor {
  public static RichText.Fonts fonts(MainActivity a) {
    JSONObject s = LayoutModel.studio(a.book);
    LayoutRenderer renderer = new LayoutRenderer(a, s);
    return id -> renderer.font(id);
  }

  public static void load(MainActivity a, EditText editor, JSONObject source) {
    editor.setText(
        RichText.styled(
            source.optString("text"),
            source.optJSONArray("rich"),
            a.getResources().getDisplayMetrics().scaledDensity * 4f / 3f,
            fonts(a)));
    editor.setHorizontallyScrolling(!a.prefs.getBoolean("editorWrap", true));
    editor.setHorizontalScrollBarEnabled(!a.prefs.getBoolean("editorWrap", true));
  }

  public static void toolbar(
      MainActivity a, LinearLayout parent, EditText editor, Runnable changed) {
    HorizontalScrollView scroll = new HorizontalScrollView(a);
    LinearLayout row = a.row();
    String[] labels = {
      "Bold",
      "Italic",
      "Underline",
      "Style…",
      a.prefs.getBoolean("editorWrap", true) ? "Wrap: on" : "Wrap: off"
    };
    for (int i = 0; i < labels.length; i++) {
      final int which = i;
      row.addView(
          a.button(
              labels[i],
              () -> {
                if (which < 3)
                  apply(
                      a, editor, new String[] {"bold", "italic", "underline"}[which], "", changed);
                else if (which == 3) menu(a, editor, changed);
                else {
                  boolean wrap = !a.prefs.getBoolean("editorWrap", true);
                  a.prefs.edit().putBoolean("editorWrap", wrap).apply();
                  editor.setHorizontallyScrolling(!wrap);
                  editor.setHorizontalScrollBarEnabled(!wrap);
                  ((Button) row.getChildAt(4)).setText(wrap ? "Wrap: on" : "Wrap: off");
                }
              }));
    }
    scroll.addView(row);
    a.add(parent, scroll);
  }

  static void menu(MainActivity a, EditText e, Runnable changed) {
    a.dialog()
        .setTitle("Format selected text")
        .setItems(
            new String[] {
              "Heading 1",
              "Heading 2",
              "Body / clear formatting",
              "Strikethrough",
              "Text color",
              "Point size",
              "Font"
            },
            (d, n) -> {
              if (n < 2) apply(a, e, "role", n == 0 ? "h1" : "h2", changed);
              if (n == 2) apply(a, e, "clear", "", changed);
              if (n == 3) apply(a, e, "strike", "", changed);
              if (n == 4 || n == 5) {
                EditText v =
                    a.field(n == 4 ? "#RRGGBB" : "Point size", n == 4 ? "#203B30" : "12", false);
                a.dialog()
                    .setTitle(n == 4 ? "Text color" : "Type size in points")
                    .setView(v)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Apply",
                        (dd, w) -> {
                          try {
                            String s = v.getText().toString();
                            if (n == 4) Color.parseColor(s);
                            else {
                              double size = Double.parseDouble(s);
                              if (!Double.isFinite(size) || size < 4 || size > 300)
                                throw new IllegalArgumentException();
                            }
                            apply(a, e, n == 4 ? "color" : "size", s, changed);
                          } catch (Exception ex) {
                            a.msg("Use a valid color or a point size from 4 to 300.");
                          }
                        })
                    .show();
              }
              if (n == 6) {
                ArrayList<String>
                    ids = new ArrayList<>(Arrays.asList("serif", "sans-serif", "monospace")),
                    names = new ArrayList<>(Arrays.asList("Serif", "Sans serif", "Monospace"));
                JSONObject fonts = LayoutModel.studio(a.book).optJSONObject("fonts");
                Iterator<String> it = fonts.keys();
                while (it.hasNext()) {
                  String id = it.next();
                  ids.add(id);
                  names.add(fonts.optJSONObject(id).optString("name"));
                }
                a.dialog()
                    .setTitle("Font for selection")
                    .setItems(
                        names.toArray(new String[0]),
                        (dd, w) -> apply(a, e, "font", ids.get(w), changed))
                    .show();
              }
            })
        .show();
  }

  static void apply(MainActivity a, EditText e, String type, String value, Runnable changed) {
    if (!e.isEnabled()) {
      a.msg("This text is protected. Unlock it, edit its manuscript, or turn live sync off.");
      return;
    }
    int start = e.getSelectionStart(), end = e.getSelectionEnd();
    if (start < 0 || end <= start) {
      a.msg("Select a word, sentence or paragraph first.");
      return;
    }
    SpannableStringBuilder text = new SpannableStringBuilder(e.getText());
    JSONArray runs = RichText.runs(text);
    if (type.equals("clear")) {
      JSONArray kept = new JSONArray();
      for (int i = 0; i < runs.length(); i++) {
        JSONObject r = runs.optJSONObject(i);
        int lo = r.optInt("start"), hi = r.optInt("end");
        if (hi <= start || lo >= end) kept.put(r);
        else {
          if (lo < start) {
            JSONObject left = LayoutModel.copy(r);
            Model.put(left, "end", start);
            kept.put(left);
          }
          if (hi > end) {
            JSONObject right = LayoutModel.copy(r);
            Model.put(right, "start", end);
            kept.put(right);
          }
        }
      }
      runs = kept;
    } else {
      boolean remove = false;
      if (type.equals("bold")
          || type.equals("italic")
          || type.equals("underline")
          || type.equals("strike")) {
        JSONArray kept = new JSONArray();
        for (int i = 0; i < runs.length(); i++) {
          JSONObject r = runs.optJSONObject(i);
          if (type.equals(r.optString("type"))
              && r.optInt("start") <= start
              && r.optInt("end") >= end) {
            remove = true;
            int lo = r.optInt("start"), hi = r.optInt("end");
            if (lo < start) {
              JSONObject left = LayoutModel.copy(r);
              Model.put(left, "end", start);
              kept.put(left);
            }
            if (hi > end) {
              JSONObject right = LayoutModel.copy(r);
              Model.put(right, "start", end);
              kept.put(right);
            }
          } else kept.put(r);
        }
        runs = kept;
      }
      if (!remove) runs.put(Model.object("type", type, "value", value, "start", start, "end", end));
    }
    e.setText(
        RichText.styled(
            text.toString(),
            runs,
            a.getResources().getDisplayMetrics().scaledDensity * 4f / 3f,
            fonts(a)));
    e.setSelection(start, end);
    changed.run();
  }
}
