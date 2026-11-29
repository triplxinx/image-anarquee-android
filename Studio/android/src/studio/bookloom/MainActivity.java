package studio.bookloom;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.text.*;
import android.text.style.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
  JSONObject data, book, page;
  JSONArray books;
  LinearLayout root, body, bar;
  AdaptiveStudio.Tokens ui;
  boolean railExpanded = false;
  LinearLayout cardRow, quickActions; int cardColumn = 0;
  EditText editor;
  TextView saveState, wordState;
  ScrollView scroll;
  final Handler handler = new Handler(Looper.getMainLooper());
  Runnable delayedSave;
  android.content.SharedPreferences prefs;
  TextToSpeech speech;
  boolean ttsReady = false, focus = false, loading = false;
  String tab = "Outline", exportKind = "";
  byte[] pendingBytes;
  int fontSize = 19;
  boolean advancedMode = false;
  Designer designer;
  FlowController flow;
  String readLeafKey;
  int pendingQuoteStart = -1, pendingQuoteEnd = -1;
  Button jumpSourceButton;
  TextView paginationInfo;
  int bg, card, ink, muted, accent, line;
  static final int CREATE = 31, IMPORT = 32, TEXT_IMPORT = 33;
  static final String[]
      KINDS = {"Chapter", "Page", "Title page", "Scene", "Front matter", "Back matter", "Blank"},
      SECTIONS = {"Manuscript", "Front matter", "Back matter"};

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("preferences", MODE_PRIVATE);
    fontSize = prefs.getInt("fontSize", 19);
    palette();
    load();
    advancedMode = Boolean.TRUE.equals(getLastNonConfigurationInstance());
    designer = new Designer(this);
    flow = new FlowController(this);
    speech =
        new TextToSpeech(
            this,
            s -> {
              ttsReady = s == TextToSpeech.SUCCESS;
            });
    shelf();
    if (!prefs.getBoolean("onboarded", false)) handler.post(() -> walkthrough(0));
  }

  void palette() {
    boolean dark = prefs.getBoolean("dark", false);
    bg = Color.parseColor(dark ? "#161F1C" : "#F5F2EB");
    card = Color.parseColor(dark ? "#22312B" : "#FFFFFF");
    ink = Color.parseColor(dark ? "#EEEFE8" : "#203B30");
    muted = Color.parseColor(dark ? "#BAC9C0" : "#657369");
    accent = Color.parseColor(dark ? "#A5D9BC" : "#28664F");
    line = Color.parseColor(dark ? "#405348" : "#DCE3DA");
    if(StudioSkin.active(this)){
      boolean mono=prefs.getString("studioStyle",StudioSkin.STYLES[0]).equals(StudioSkin.STYLES[1]);
      bg=Color.parseColor("#0B0D0C");card=Color.parseColor("#171C19");ink=Color.parseColor("#F4F3EC");muted=Color.parseColor("#B4BCAF");accent=Color.parseColor(mono?"#F1F0E8":"#C9F541");line=Color.parseColor("#495348");
    }
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(bg);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            (dark||StudioSkin.active(this))
                ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
  }

  AlertDialog.Builder dialog() {
    return new AlertDialog.Builder(
        new android.view.ContextThemeWrapper(
            this,
            (prefs.getBoolean("dark", false)||StudioSkin.active(this))
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert));
  }

  int dp(float n) {
    return (int) (getResources().getDisplayMetrics().density * n + .5f);
  }

  void msg(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }

  android.graphics.drawable.Drawable shape(int c, int radius) {
    if(StudioSkin.active(this))return StudioSkin.panel(this,c);
    GradientDrawable d = new GradientDrawable();
    d.setColor(c);
    d.setCornerRadius(dp(ui == null ? radius : ui.radius));
    return d;
  }

  TextView text(String s, int size, int color) {
    TextView v = new TextView(this);
    v.setText(s);
    v.setTextColor(color);
    v.setTextSize(size);
    v.setPadding(0, dp(5), 0, dp(5));
    v.setTextIsSelectable(true);
    return v;
  }

  TextView heading(String s) {
    TextView t = text(s, ui == null ? 29 : ui.heading, ink);
    t.setTypeface(android.graphics.Typeface.create(StudioSkin.active(this)?"sans-serif-condensed":"serif", StudioSkin.active(this)?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL));
    if(StudioSkin.active(this))t.setLetterSpacing(.015f);
    return t;
  }

  LinearLayout col() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    l.setOrientation(LinearLayout.HORIZONTAL);
    return l;
  }

  void add(LinearLayout parent, View v) {
    parent.addView(v, new LinearLayout.LayoutParams(-1, -2));
  }

  Button button(String s, Runnable action) {
    Button b = new Button(this);
    b.setText(s);
    b.setTextSize(ui == null ? 14 : ui.controlText);
    b.setAllCaps(false);
    b.setTextColor(accent);
    b.setMinHeight(dp(48));
    b.setBackground(shape(card, 12));
    b.setPadding(dp(12), 0, dp(12), 0);
    if(StudioSkin.active(this)){
      b.setBackground(StudioSkin.button(this,card));
      b.setTypeface(android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD));
      b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);b.setStateListAnimator(null);b.setPadding(dp(10),dp(9),dp(10),dp(9));
      if(s.equals("＋ New book")||s.equals("Create your first book")||s.equals("＋ Add page")||s.equals("Write")){b.setBackground(StudioSkin.button(this,accent));b.setTextColor(bg);}
    }
    b.setOnClickListener(v -> action.run());
    return b;
  }

  void buttons(LinearLayout into, String[] names, Runnable[] actions) {
    LinearLayout r = row();
    for (int i = 0; i < names.length; i++) {
      Button b = button(names[i], actions[i]);
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
      p.setMargins(dp(3), dp(4), dp(3), dp(4));
      r.addView(b, p);
    }
    add(into, r);
  }

  EditText field(String hint, String value, boolean multi) {
    EditText e = new EditText(this);
    e.setTextColor(ink);
    e.setHintTextColor(muted);
    e.setTextSize(17);
    e.setHint(hint);
    e.setText(value);
    e.setPadding(dp(12), dp(12), dp(12), dp(12));
    e.setBackground(shape(card, 10));
    e.setSingleLine(!multi);
    if(StudioSkin.active(this)){
      if(multi){e.setBackground(new android.graphics.drawable.ColorDrawable(Color.parseColor("#F4F1E7")));e.setTextColor(Color.parseColor("#20251F"));e.setHintTextColor(Color.parseColor("#687063"));}
      else e.setTypeface(android.graphics.Typeface.create("monospace",android.graphics.Typeface.NORMAL));
    }
    if (multi) {
      e.setGravity(Gravity.TOP);
      e.setMinLines(4);
      e.setInputType(
          android.text.InputType.TYPE_CLASS_TEXT
              | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
              | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    }
    return e;
  }

  Spinner spinner(String[] values, String current) {
    Spinner s = new Spinner(this);
    ArrayAdapter<String> a =
        new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, values) {
          @Override
          public View getView(int p, View c, android.view.ViewGroup parent) {
            TextView t = (TextView) super.getView(p, c, parent);
            t.setTextColor(ink);
            return t;
          }
        };
    s.setAdapter(a);
    s.setMinimumHeight(dp(48));
    for (int i = 0; i < values.length; i++) if (values[i].equals(current)) s.setSelection(i);
    return s;
  }

  void screen(String title, String subtitle) {
    ui = AdaptiveStudio.tokens(getResources().getConfiguration());
    cardRow = null; cardColumn = 0;
    final int side = dp(ui.gutter);
    editor = null;
    jumpSourceButton = null;
    paginationInfo = null;
    saveState = null;
    wordState = null;
    root = col();
    if(StudioSkin.active(this))root.setBackground(StudioSkin.backdrop(this));else root.setBackgroundColor(bg);
    root.setPadding(side, 0, side, 0);
    setContentView(root);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              side + insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), side + insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
          return insets;
        });
    LinearLayout header = row();
    if(StudioSkin.active(this))header.addView(StudioSkin.emblem(this),new LinearLayout.LayoutParams(dp(36),dp(36)));
    TextView h = heading(title);
    header.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
    header.addView(button("Settings", () -> settings()));
    add(root, header);
    if(StudioSkin.active(this))root.addView(StudioSkin.rail(this),new LinearLayout.LayoutParams(-1,dp(5)));
    if (!subtitle.isEmpty()) add(root, text(subtitle, 13, muted));
    quickActions = null;
    if(book != null){
      buttons(root,new String[]{"＋ Add page","＋ Add chapter"},new Runnable[]{()->quickAdd("Page"),()->quickAdd("Chapter")});
      quickActions=(LinearLayout)root.getChildAt(root.getChildCount()-1);
    }
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    body = col();
    body.setPadding(0, dp(12), 0, dp(24));
    scroll.addView(body);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
  }

  LinearLayout tile() {
    LinearLayout t = col();
    int pad = ui == null ? 16 : ui.cardPadding;
    t.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
    t.setBackground(shape(card, 16));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(0, dp(6), 0, dp(6));
    if(ui != null && AdaptiveStudio.columns(this) > 1 && (book == null || tab.equals("Outline"))){
      if(cardRow == null || cardColumn >= AdaptiveStudio.columns(this)){cardRow = row();cardRow.setGravity(Gravity.TOP);add(body,cardRow);cardColumn=0;}
      p = new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(4),dp(6),dp(4),dp(6));cardRow.addView(t,p);cardColumn++;
    }else body.addView(t,p);
    return t;
  }

  void shelf() {
    flush();
    if (designer != null) {
      designer.active = false;
      designer.doc = null;
    }
    book = null;
    page = null;
    focus = false;
    screen("Bookloom", "YOUR OFFLINE WRITING ROOM");
    add(body,button(advancedMode?"Advanced · switch to Basic":"Basic · switch to Advanced",()->toggleAdvanced()));
    add(body, heading(StudioSkin.active(this)?"MAKE ROOM\nFOR THE STORY.":"A little space.\nA whole book."));
    add(body, text("Write, arrange, revise — at your own pace.", 16, muted));
    buttons(
        body,
        new String[] {"＋ New book", "Import"},
        new Runnable[] {() -> bookDialog(null), () -> importMenu()});
    books = data.optJSONArray("books");
    if (books.length() == 0) {
      LinearLayout t = tile();
      add(t, text("Your shelf is ready", 22, ink));
      add(
          t,
          text(
              "Start with a title. Add chapters and scenes as your ideas take shape. Everything"
                  + " saves on this device.",
              17,
              muted));
      add(t, button("Create your first book", () -> bookDialog(null)));
    } else {
      add(body, text("YOUR BOOKS", 12, muted));
      for (int i = 0; i < books.length(); i++) {
        JSONObject b = books.optJSONObject(i);
        LinearLayout t = tile();
        add(t, heading(b.optString("title")));
        add(
            t,
            text(
                b.optString("author").isEmpty() ? "No author set" : b.optString("author"),
                14,
                muted));
        add(
            t,
            text(
                Model.total(b) + " words · " + b.optJSONArray("pages").length() + " sections",
                14,
                muted));
        if(StudioSkin.active(this))t.addView(StudioSkin.progress(this,Model.total(b),b.optInt("goal",50000)),new LinearLayout.LayoutParams(-1,dp(3)));
        buttons(
            t,
            new String[] {"Open book", "Details"},
            new Runnable[] {
              () -> {
                book = b;
                tab = "Outline";
                showBook();
              },
              () -> bookDialog(b)
            });
      }
    }
    add(
        body,
        text(
            "No account. No connection. Your words stay here.\n"
                + "Use Export to keep a backup outside the app.",
            13,
            muted));
  }

  void bookDialog(JSONObject existing) {
    LinearLayout form = col();
    form.setPadding(dp(20), dp(8), dp(20), 0);
    EditText
        title = field("Book title", existing == null ? "" : existing.optString("title"), false),
        author =
            field("Author (optional)", existing == null ? "" : existing.optString("author"), false);
    add(form, title);
    add(form, author);
    AlertDialog d =
        dialog()
            .setTitle(existing == null ? "A new beginning" : "Book details")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      if (title.getText().toString().trim().isEmpty()) {
                        title.setError("Give your book a title");
                        return;
                      }
                      if (existing == null) {
                        JSONObject b =
                            Model.book(
                                title.getText().toString().trim(), author.getText().toString());
                        flow.applyDefaultTo(b);
                        BookStructure.initialize(b, true);
                        books.put(b);
                        book = b;
                      } else {
                        Model.put(existing, "title", title.getText().toString().trim());
                        Model.put(existing, "author", author.getText().toString());
                      }
                      persist();
                      d.dismiss();
                      if (existing == null) {
                        tab = "Outline";
                        showBook();
                      } else if (book != null) showBook();
                      else shelf();
                    }));
    d.show();
  }

  void showBook() {
    flush();
    if (designer != null) designer.active = false;
    if (book == null) {
      shelf();
      return;
    }
    if (tab.equals("Read")
        && BookStructure.active(book)
        && AdaptiveUi.landscape(getResources().getConfiguration())) {
      BookUi.landscape(this);
      return;
    }
    screen(
        book.optString("title"),
        Model.total(book) + " words · " + book.optInt("goal", 50000) + " word goal");
    AdaptiveStudio.mount(this);
    if (BookStructure.active(book)
        || (book.optJSONObject("publication") != null
            && book.optJSONObject("publication").optBoolean("enabled"))) flow.schedule();
    switch (tab) {
      case "Outline":
        outline();
        break;
      case "Write":
        write();
        break;
      case "Notes":
        notes();
        break;
      case "Read":
        read();
        break;
    }
  }

  JSONArray pages() {
    return book.optJSONArray("pages");
  }

  int index() {
    if (page == null) return -1;
    for (int i = 0; i < pages().length(); i++)
      if (pages().optJSONObject(i).optString("id").equals(page.optString("id"))) return i;
    return -1;
  }

  void ensurePage() {
    if (index() < 0) page = pages().length() > 0 ? pages().optJSONObject(0) : null;
  }

  void outline() {
    if (BookStructure.active(book)) BookStructure.normalize(book);
    add(body, heading("Shape your story"));
    if (BookStructure.active(book) && book.optBoolean("paginationPending"))
      add(
          body,
          text("Pagination updating… folios refresh from the physical page plan.", 13, muted));
    buttons(
        body,
        new String[] {"Section options", "Find in book"},
        new Runnable[] {() -> pageDialog(null), () -> search()});
    if (pages().length() == 0) {
      add(
          body,
          text(
              "A chapter is a larger part of your book. A scene is a smaller piece you can move as"
                  + " the story grows.",
              17,
              muted));
      add(body, button("Add your opening chapter", () -> quickAdd("Chapter")));
    }
    for (int i = 0; i < pages().length(); i++) {
      JSONObject p = pages().optJSONObject(i);
      LinearLayout t = tile();
      add(t, text(PageMetadata.number(book, p), 24, ink));
      if (p.optBoolean("autoBlank")) add(t, text("Automatic binding blank", 16, muted));
      else {
        add(t, metadataField(p));
      }
      buttons(
          t,
          new String[] {"Write", "Arrange"},
          new Runnable[] {
            () -> {
              page = p;
              tab = "Write";
              showBook();
            },
            () -> sectionMenu(p)
          });
    }
    add(
        body,
        button("Recently deleted (" + book.optJSONArray("trash").length() + ")", () -> trash()));
  }

  void pageDialog(JSONObject existing) {
    LinearLayout f = col();
    f.setPadding(dp(20), dp(6), dp(20), 0);
    EditText title =
        existing != null && existing.optString("role").equals("story")
            ? metadataField(existing)
            : field(
                "Section title",
                existing == null
                    ? ""
                    : BookStructure.active(book)
                        ? BookStructure.title(existing)
                        : existing.optString("title"),
                false);
    add(f, title);
    add(f, text("Type", 13, muted));
    Spinner kind = spinner(KINDS, existing == null ? "Chapter" : existing.optString("kind"));
    add(f, kind);
    add(f, text("Book part", 13, muted));
    Spinner part =
        spinner(SECTIONS, existing == null ? "Manuscript" : existing.optString("section"));
    add(f, part);
    AlertDialog d =
        dialog()
            .setTitle(existing == null ? "Add to your outline" : "Section details")
            .setView(f)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      String name = title.getText().toString().trim();
                      boolean autoMetadata =
                          existing != null
                              && existing.optString("role").equals("story")
                              && (name.isEmpty()
                                  || ((!existing.has("metadataTitle")
                                          || existing.optString("metadataTitle").isEmpty())
                                      && name.equals(PageMetadata.defaultTitle(book, existing))));
                      if (autoMetadata) name = PageMetadata.defaultTitle(book, existing);
                      if (name.isEmpty()) {
                        title.setError("Add a title");
                        return;
                      }
                      if (existing == null) {
                        page =
                            Model.page(
                                name,
                                kind.getSelectedItem().toString(),
                                part.getSelectedItem().toString());
                        if (BookStructure.active(book)) BookStructure.prepare(page);
                        pages().put(page);
                        if (BookStructure.active(book)) {
                          if (BookStructure.FRONT.equals(page.optString("section")))
                            BookStructure.frontMatter(book);
                          else if (BookStructure.BACK.equals(page.optString("section")))
                            BookStructure.backMatter(book);
                        }
                      } else {
                        if (existing.optString("role").equals("chapter-title")
                            && !name.equals(BookStructure.title(existing))) {
                          existing
                              .optJSONArray("versions")
                              .put(RichText.version(existing, "Before chapter rename"));
                          String old = existing.optString("text"),
                              first = BookStructure.title(existing);
                          int at = old.indexOf(first);
                          SpannableStringBuilder value =
                              RichText.styled(
                                  old, existing.optJSONArray("rich"), 1, id -> Typeface.DEFAULT);
                          if (at >= 0) value.replace(at, at + first.length(), name);
                          else value.replace(0, value.length(), name);
                          Model.put(existing, "text", value.toString());
                          Model.put(existing, "rich", RichText.runs(value));
                          Model.put(existing, "autoChapterLabel", false);
                        }
                        if (existing.optString("role").equals("story"))
                          PageMetadata.title(existing, autoMetadata ? "" : name);
                        else Model.put(existing, "title", name);
                        Model.put(existing, "kind", kind.getSelectedItem().toString());
                        Model.put(existing, "section", part.getSelectedItem().toString());
                      }
                      persist();
                      d.dismiss();
                      showBook();
                    }));
    d.show();
  }

  void sectionMenu(JSONObject p) {
    flush();
    if (p.optBoolean("autoBlank")) {
      msg(
          "This blank is required by recto placement. Change Book structure & pagination to change that rule.");
      return;
    }
    page = p;
    int at = index();
    String[] choices = {
      "Rename / change type", "Move earlier", "Move later", "Move to deleted sections"
    };
    dialog()
        .setTitle(p.optString("title"))
        .setItems(
            choices,
            (d, n) -> {
              if (n == 0) pageDialog(p);
              if (n == 1 || n == 2) {
                Model.put(book, "pages", Model.moved(pages(), at, at + (n == 1 ? -1 : 1)));
                persist();
                showBook();
              }
              if (n == 3)
                dialog()
                    .setTitle("Move this section to deleted?")
                    .setMessage("Its drafts, notes and history remain recoverable.")
                    .setNegativeButton("Keep", null)
                    .setPositiveButton(
                        "Move",
                        (dd, ww) -> {
                          book.optJSONArray("trash").put(Model.object("page", p, "at", at));
                          pages().remove(at);
                          page = null;
                          persist();
                          showBook();
                        })
                    .show();
            })
        .show();
  }

  void trash() {
    JSONArray a = book.optJSONArray("trash");
    if (a.length() == 0) {
      msg("No deleted sections.");
      return;
    }
    String[] names = new String[a.length()];
    for (int i = 0; i < a.length(); i++)
      names[i] = a.optJSONObject(i).optJSONObject("page").optString("title");
    dialog()
        .setTitle("Tap a section to restore it")
        .setItems(
            names,
            (d, n) -> {
              JSONObject item = a.optJSONObject(n);
              pages().put(item.optJSONObject("page"));
              int dest = Math.min(item.optInt("at"), pages().length() - 1);
              Model.put(book, "pages", Model.moved(pages(), pages().length() - 1, dest));
              a.remove(n);
              persist();
              showBook();
            })
        .setNegativeButton("Close", null)
        .show();
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent event) {
    View focused = getCurrentFocus();
    if (focused == null && root != null) focused = root.findFocus();
    if (event.getAction() == MotionEvent.ACTION_DOWN
        && focused instanceof EditText
        && focused.getTag() instanceof String
        && ((String) focused.getTag()).startsWith("metadata-title:")) {
      int[] position = new int[2];
      focused.getLocationOnScreen(position);
      Rect bounds =
          new Rect(
              position[0],
              position[1],
              position[0] + focused.getWidth(),
              position[1] + focused.getHeight());
      if (!bounds.contains((int) event.getRawX(), (int) event.getRawY())) focused.clearFocus();
    }
    return super.dispatchTouchEvent(event);
  }

  EditText metadataField(JSONObject p) {
    final JSONObject owner = book;
    EditText field = field("Edit page title", PageMetadata.title(owner, p), false);
    field.setTag("metadata-title:" + p.optString("id"));
    field.setTextSize(20);
    field.setSelectAllOnFocus(true);
    field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(200)});
    field.setBackground(shape(line, 10));
    field.setContentDescription(
        "Editable metadata title for publication page " + PageMetadata.number(owner, p));
    final boolean[] rebinding = {false};
    field.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (!rebinding[0] && field.hasFocus()) {
              PageMetadata.title(p, s.toString());
              scheduleSave();
            }
          }

          public void afterTextChanged(Editable e) {}
        });
    field.setOnFocusChangeListener(
        (v, focused) -> {
          if (!focused) {
            if (field.getText().toString().trim().isEmpty()) PageMetadata.title(p, "");
            rebinding[0] = true;
            field.setText(PageMetadata.title(owner, p));
            rebinding[0] = false;
            persist();
          }
        });
    field.setOnEditorActionListener(
        (v, action, event) -> {
          field.clearFocus();
          return false;
        });
    return field;
  }

  void pageMetadata() {
    LinearLayout form = col();
    form.setPadding(dp(18), dp(8), dp(18), dp(12));
    EditText title = metadataField(page);
    add(form, title);
    add(
        form,
        text(
            "Autosaved metadata only. Clear the title and leave the field to use "
                + PageMetadata.defaultTitle(book, page)
                + ". Automatic labels follow chapter and export page changes; printed headings and Contents stay separate.",
            14,
            muted));
    AlertDialog d =
        dialog()
            .setTitle("Page metadata")
            .setView(form)
            .setPositiveButton(
                "Done",
                (v, w) -> {
                  title.clearFocus();
                  flush();
                })
            .create();
    d.setOnDismissListener(
        v -> {
          title.clearFocus();
          flush();
        });
    d.show();
  }

  void pagePicker() {
    if (pages().length() == 0) {
      pageDialog(null);
      return;
    }
    String[] names = new String[pages().length()];
    for (int i = 0; i < names.length; i++)
      names[i] = PageMetadata.number(book, pages().optJSONObject(i));
    dialog()
        .setTitle("Jump to page")
        .setItems(
            names,
            (d, n) -> {
              flush();
              page = pages().optJSONObject(n);
              readLeafKey = null;
              if (page.optBoolean("autoBlank")) tab = "Read";
              showBook();
            })
        .show();
  }

  void write() {
    ensurePage();
    if (page == null) {
      add(body, text("Add your first chapter or scene to start writing.", 19, muted));
      add(body, button("＋ Add section", () -> pageDialog(null)));
      return;
    }
    jumpSourceButton = button(PageMetadata.number(book, page), () -> pagePicker());
    jumpSourceButton.setContentDescription(
        "Publication page " + PageMetadata.number(book, page) + ". Jump to page.");
    LinearLayout pageControls = row();
    pageControls.addView(jumpSourceButton, new LinearLayout.LayoutParams(0, -2, 1));
    pageControls.addView(button("Page title", () -> pageMetadata()));
    add(body, pageControls);
    buttons(
        body,
        new String[] {"History", "Find / replace", "Focus"},
        new Runnable[] {() -> history(), () -> replace(), () -> focusMode()});
    editor = field("Begin here. One sentence is enough.", page.optString("text"), true);
    RichEditor.load(this, editor, page);
    RichEditor.toolbar(
        this,
        body,
        editor,
        () -> {
          Model.put(page, "rich", RichText.runs(editor.getText()));
          scheduleSave();
        });
    editor.setTextSize(fontSize);
    editor.setTypeface(android.graphics.Typeface.SERIF);
    editor.setMinHeight(dp(330));
    editor.setLineSpacing(dp(7), 1);
    boolean locked = page.optBoolean("locked") || automaticPage(page);
    editor.setEnabled(!locked);
    editor.setTextIsSelectable(true);
    add(body, editor);
    wordState = text(Model.words(page.optString("text")) + " words", 13, muted);
    add(body, wordState);
    saveState = text("Saved on this device", 12, muted);
    add(body, saveState);
    if (automaticPage(page))
      editor.setText(
          book.optBoolean("paginationPending") && page.optBoolean("generated")
              ? "Updating generated pages…"
              : BookStructure.text(page));
    attachEditor();
    if (BookStructure.active(book)) {
      paginationInfo =
          text(
              page.optString("role").equals("chapter-title")
                  ? "Chapter title page. Use Next or Add page for the story."
                  : book.optBoolean("paginationPending")
                      ? "Pagination updating…"
                      : "Page labels match the physical print plan.",
              13,
              muted);
      add(body, paginationInfo);
    }

    buttons(
        body,
        new String[] {locked ? "🔒 Locked" : "🔓 Editable", "Save version", "Capture quote"},
        new Runnable[] {
          () -> {
            if (automaticPage(page)) {
              msg("This page updates automatically from the book structure and references.");
              return;
            }
            flush();
            Model.put(page, "locked", !page.optBoolean("locked"));
            persist();
            showBook();
          },
          () -> snapshot(),
          () -> capture()
        });
    buttons(
        body,
        new String[] {"‹ Previous", "Next ›"},
        new Runnable[] {() -> step(-1), () -> step(1)});
    add(
        body,
        text(
            "Autosave protects your current draft. Save a version to keep a named milestone before"
                + " revising.",
            13,
            muted));
  }

  void attachEditor() {
    editor.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence s, int st, int before, int count) {
            if (automaticPage(page)) return;
            if (page.optString("role").equals("chapter-title"))
              Model.put(page, "autoChapterLabel", false);
            Model.put(page, "text", s.toString());
            if (wordState != null) wordState.setText(Model.words(s.toString()) + " words");
            if (saveState != null) saveState.setText("Saving…");
            scheduleSave();
          }

          public void afterTextChanged(Editable e) {
            if (!automaticPage(page)) Model.put(page, "rich", RichText.runs(e));
          }
        });
  }

  void quickAdd(String kind) {
    flush();
    stopSpeech();
    if (book == null) return;
    boolean visualPage = "Page".equals(kind) && designer.active && BookStructure.active(book);
    if ("Page".equals(kind) && designer.active && !BookStructure.active(book)) {
      designer.addBlankPageNow();
      return;
    }
    if (visualPage && designer.doc != null) {
      String id = designer.doc.optString("sourceId");
      for (int i = 0; i < pages().length(); i++)
        if (id.equals(pages().optJSONObject(i).optString("id"))) page = pages().optJSONObject(i);
    }
    boolean stayFocused = focus;
    int at =
        BookStructure.active(book)
            ? BookStructure.insertAt(book, page)
            : (index() < 0 ? pages().length() : index() + 1);
    int number = 1;
    for (int i = 0; i < pages().length(); i++)
      if (kind.equals(pages().optJSONObject(i).optString("kind"))) number++;
    String name = kind + " " + number;
    boolean unique = false;
    while (!unique) {
      unique = true;
      for (int i = 0; i < pages().length(); i++)
        if (name.equalsIgnoreCase(pages().optJSONObject(i).optString("title"))) {
          name = kind + " " + (++number);
          unique = false;
          break;
        }
    }
    String part =
        "Page".equals(kind) && page != null
            ? page.optString("section", "Manuscript")
            : "Manuscript";
    if (BookStructure.active(book)) {
      part = BookStructure.BODY;
      if (kind.equals("Page")) name = "Story page";
      else name = kind + " " + number + " title";
    }
    JSONObject created = Model.page(name, kind, part);
    if (BookStructure.active(book)) BookStructure.prepare(created);
    pages().put(created);
    Model.put(book, "pages", Model.moved(pages(), pages().length() - 1, at));
    page = created;
    tab = "Write";
    persist();
    if (visualPage) {
      designer.attachBookPage(created);
      flow.request(false);
      return;
    }
    if (stayFocused) focusMode();
    else showBook();
    if (editor != null) editor.requestFocus();
  }

  void step(int delta) {
    flush();
    stopSpeech();
    int to = index() + delta;
    if (BookStructure.active(book) && tab.equals("Write")) {
      while (to >= 0 && to < pages().length() && pages().optJSONObject(to).optBoolean("autoBlank"))
        to += delta > 0 ? 1 : -1;
      if (delta > 0
          && page != null
          && BookStructure.BODY.equals(page.optString("section"))
          && to < pages().length()
          && BookStructure.BACK.equals(pages().optJSONObject(to).optString("section"))) {
        quickAdd("Page");
        return;
      }
    }
    if (to >= 0 && to < pages().length()) {
      page = pages().optJSONObject(to);
      if (focus) focusMode();
      else showBook();
    } else if (delta > 0) quickAdd("Page");
    else msg("This is the first page.");
  }

  void focusMode() {
    flush();
    focus = true;
    screen(PageMetadata.number(book, page), "FOCUS MODE");
    buttons(
        body,
        new String[] {"‹ Exit focus", "Save version"},
        new Runnable[] {
          () -> {
            focus = false;
            tab = "Write";
            showBook();
          },
          () -> snapshot()
        });
    editor = field("Let the words arrive…", page.optString("text"), true);
    editor.setTypeface(android.graphics.Typeface.SERIF);
    RichEditor.load(this, editor, page);
    RichEditor.toolbar(
        this,
        body,
        editor,
        () -> {
          Model.put(page, "rich", RichText.runs(editor.getText()));
          scheduleSave();
        });
    editor.setTextSize(fontSize);
    editor.setMinHeight(dp(460));
    editor.setEnabled(!page.optBoolean("locked") && !automaticPage(page));
    if (automaticPage(page)) editor.setText(BookStructure.text(page));
    add(body, editor);
    wordState = text(Model.words(page.optString("text")) + " words", 13, muted);
    add(body, wordState);
    saveState = text("Saved on this device", 12, muted);
    add(body, saveState);
    attachEditor();
    buttons(
        body,
        new String[] {"‹ Previous", "Next ›"},
        new Runnable[] {() -> step(-1), () -> step(1)});
  }

  void snapshot() {
    if (automaticPage(page)) {
      msg("This page is generated. Save a visual revision in Advanced to freeze its appearance.");
      return;
    }
    flush();
    EditText name =
        field("Version name", "Draft " + (page.optJSONArray("versions").length() + 1), false);
    dialog()
        .setTitle("Keep this milestone")
        .setView(name)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Save version",
            (d, w) -> {
              JSONObject v =
                  RichText.version(
                      page,
                      name.getText().toString().trim().isEmpty()
                          ? "Saved draft"
                          : name.getText().toString());
              page.optJSONArray("versions").put(v);
              Model.put(page, "active", v.optString("id"));
              persist();
              msg("Version saved. Your earlier wording is still available.");
            })
        .show();
  }

  void history() {
    flush();
    JSONArray a = page.optJSONArray("versions");
    String[] names = new String[a.length()];
    for (int i = 0; i < a.length(); i++) {
      JSONObject v = a.optJSONObject(a.length() - 1 - i);
      names[i] =
          v.optString("label")
              + " · "
              + android.text.format.DateFormat.format("MMM d, h:mm a", v.optLong("at"));
    }
    dialog()
        .setTitle("Saved versions")
        .setItems(names, (d, n) -> versionDialog(a.optJSONObject(a.length() - 1 - n)))
        .setNegativeButton("Close", null)
        .show();
  }

  void versionDialog(JSONObject v) {
    ScrollView sc = new ScrollView(this);
    LinearLayout f = col();
    f.setPadding(dp(20), dp(8), dp(20), dp(16));
    add(f, text("Saved version", 12, muted));
    add(f, text(v.optString("text").isEmpty() ? "(Empty draft)" : v.optString("text"), 18, ink));
    add(f, text("CURRENT DRAFT", 12, muted));
    TextView comparison = text("", 18, ink);
    comparison.setText(diff(v.optString("text"), page.optString("text")));
    add(f, comparison);
    add(
        f,
        text(
            "Green = added in current draft. Red strike-through = removed. Very long drafts use"
                + " whole-draft comparison.",
            12,
            muted));
    sc.addView(f);
    dialog()
        .setTitle(v.optString("label"))
        .setView(sc)
        .setNegativeButton("Close", null)
        .setPositiveButton(
            "Restore as draft",
            (d, w) ->
                dialog()
                    .setTitle("Restore this wording?")
                    .setMessage("Your current draft will be saved as a version first.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Restore",
                        (dd, ww) -> {
                          page.optJSONArray("versions")
                              .put(RichText.version(page, "Before restore"));
                          Model.put(page, "text", v.optString("text"));
                          Model.put(
                              page,
                              "rich",
                              v.optJSONArray("rich") == null
                                  ? new JSONArray()
                                  : RichText.copy(v.optJSONArray("rich")));
                          Model.put(page, "active", v.optString("id"));
                          persist();
                          showBook();
                        })
                    .show())
        .show();
  }

  CharSequence diff(String old, String now) {
    SpannableStringBuilder out = new SpannableStringBuilder();
    String[] a = old.split("(?<=\\s)|(?=\\s)"), b = now.split("(?<=\\s)|(?=\\s)");
    if ((long) a.length * b.length > 400000) {
      appendDiff(out, old, false);
      out.append("\n\n");
      appendDiff(out, now, true);
      return out;
    }
    int[][] l = new int[a.length + 1][b.length + 1];
    for (int i = a.length - 1; i >= 0; i--)
      for (int j = b.length - 1; j >= 0; j--)
        l[i][j] = a[i].equals(b[j]) ? l[i + 1][j + 1] + 1 : Math.max(l[i + 1][j], l[i][j + 1]);
    int i = 0, j = 0;
    while (i < a.length || j < b.length) {
      if (i < a.length && j < b.length && a[i].equals(b[j])) {
        out.append(a[i++]);
        j++;
      } else if (j < b.length && (i == a.length || l[i][j + 1] >= l[i + 1][j]))
        appendDiff(out, b[j++], true);
      else appendDiff(out, a[i++], false);
    }
    return out;
  }

  void appendDiff(SpannableStringBuilder s, String value, boolean add) {
    int start = s.length();
    s.append(value);
    s.setSpan(
        new BackgroundColorSpan(Color.parseColor(add ? "#C6E9D3" : "#F6C7C3")),
        start,
        s.length(),
        33);
    s.setSpan(new ForegroundColorSpan(Color.parseColor("#172D21")), start, s.length(), 33);
    if (!add) s.setSpan(new StrikethroughSpan(), start, s.length(), 33);
  }

  void replace() {
    if (page.optBoolean("locked")) {
      msg("Unlock this section before replacing text.");
      return;
    }
    LinearLayout f = col();
    EditText find = field("Find literal text", "", false),
        replace = field("Replace with", "", false);
    add(f, find);
    add(f, replace);
    dialog()
        .setTitle("Find / replace in this section")
        .setView(f)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Preview",
            (d, w) -> {
              String needle = find.getText().toString(), before = page.optString("text");
              if (needle.isEmpty()) {
                msg("Enter some text to find.");
                return;
              }
              int count = 0, at = 0;
              while ((at = before.indexOf(needle, at)) >= 0) {
                count++;
                at += needle.length();
              }
              if (count == 0) {
                msg("No matches. Search is case-sensitive.");
                return;
              }
              String after = before.replace(needle, replace.getText().toString());
              dialog()
                  .setTitle("Replace " + count + " occurrence(s)?")
                  .setMessage(
                      "“"
                          + needle
                          + "” → “"
                          + replace.getText()
                          + "”\nA version of the current draft will be kept.")
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton(
                      "Replace all",
                      (dd, ww) -> {
                        page.optJSONArray("versions").put(RichText.version(page, "Before replace"));
                        JSONObject replacement =
                            RichText.replacement(page, needle, replace.getText().toString());
                        Model.put(page, "text", replacement.optString("text"));
                        Model.put(page, "rich", replacement.optJSONArray("rich"));
                        persist();
                        showBook();
                      })
                  .show();
            })
        .show();
  }

  void search() {
    EditText q = field("Search all sections", "", false);
    dialog()
        .setTitle("Find in this book")
        .setView(q)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Search",
            (d, w) -> {
              String needle = q.getText().toString().toLowerCase(Locale.ROOT);
              if (needle.trim().isEmpty()) return;
              ArrayList<JSONObject> found = new ArrayList<>();
              ArrayList<String> labels = new ArrayList<>();
              for (int i = 0; i < pages().length(); i++) {
                JSONObject p = pages().optJSONObject(i);
                String s = p.optString("text");
                int at = s.toLowerCase(Locale.ROOT).indexOf(needle);
                if (at >= 0 || p.optString("title").toLowerCase(Locale.ROOT).contains(needle)) {
                  found.add(p);
                  labels.add(
                      p.optString("title")
                          + "\n"
                          + (at < 0
                              ? "Title match"
                              : s.substring(
                                      Math.max(0, at - 25),
                                      Math.min(s.length(), at + needle.length() + 65))
                                  .replace('\n', ' ')));
                }
              }
              if (found.isEmpty()) {
                msg("No matches.");
                return;
              }
              dialog()
                  .setTitle(found.size() + " matching section(s)")
                  .setItems(
                      labels.toArray(new String[0]),
                      (dd, n) -> {
                        page = found.get(n);
                        tab = "Write";
                        showBook();
                      })
                  .setNegativeButton("Close", null)
                  .show();
            })
        .show();
  }

  void notes() {
    ensurePage();
    add(body, heading("Keep the threads together"));
    if (page != null) {
      add(body, button(PageMetadata.number(book, page), () -> pagePicker()));
      add(body, text("SECTION NOTES", 12, muted));
      EditText n =
          field("Loose ideas, continuity reminders, research…", page.optString("notes"), true);
      add(body, n);
      n.addTextChangedListener(
          new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

            public void onTextChanged(CharSequence s, int st, int b, int c) {
              Model.put(page, "notes", s.toString());
              scheduleSave();
            }

            public void afterTextChanged(Editable e) {}
          });
      add(body, text("Review status", 13, muted));
      Spinner state =
          spinner(
              new String[] {"Draft", "Needs work", "Reviewed", "Ready"},
              page.optString("status", "Draft"));
      add(body, state);
      state.setOnItemSelectedListener(
          new android.widget.AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(android.widget.AdapterView<?> a) {}

            public void onItemSelected(android.widget.AdapterView<?> a, View v, int p, long id) {
              Model.put(page, "status", state.getSelectedItem().toString());
              scheduleSave();
            }
          });
    }
    buttons(
        body,
        new String[] {"＋ Reference entry", "Book notes"},
        new Runnable[] {() -> quoteDialog(null, ""), () -> bookNotes()});
    add(body, text("GLOSSARY & RESEARCH", 12, muted));
    JSONArray g = book.optJSONArray("glossary");
    if (g.length() == 0)
      add(
          body,
          text(
              "Keep names, definitions, quotations and sources here. Select text in Write, then use"
                  + " Capture quote to keep its source attached.",
              16,
              muted));
    for (int i = 0; i < g.length(); i++) {
      JSONObject q = g.optJSONObject(i);
      LinearLayout t = tile();
      add(t, text(q.optString("term"), 21, ink));
      add(t, text(q.optString("definition"), 16, ink));
      if (!q.optString("excerpt").isEmpty())
        add(t, text("“" + q.optString("excerpt") + "”", 16, muted));
      String source = "";
      for (int j = 0; j < pages().length(); j++)
        if (pages().optJSONObject(j).optString("id").equals(q.optString("pageId")))
          source = pages().optJSONObject(j).optString("title") + " · " + Model.folio(book, j);
      add(t, text(source.isEmpty() ? "Unlinked reference" : source, 12, muted));
      if (!q.optString("source").isEmpty()) add(t, text(q.optString("source"), 13, muted));
      add(t, button("Edit entry", () -> quoteDialog(q, q.optString("excerpt"))));
    }
  }

  void bookNotes() {
    EditText n = field("Plot, characters, world, open questions…", book.optString("notes"), true);
    dialog()
        .setTitle("Book notes")
        .setView(n)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Save",
            (d, w) -> {
              Model.put(book, "notes", n.getText().toString());
              persist();
            })
        .show();
  }

  void capture() {
    if (automaticPage(page) && book.optBoolean("paginationPending")) {
      msg("Wait for pagination before capturing from a generated page.");
      return;
    }
    pendingQuoteStart = -1;
    pendingQuoteEnd = -1;
    String selected = "";
    if (editor != null) {
      int a = editor.getSelectionStart(), b = editor.getSelectionEnd();
      if (a >= 0 && b > a) {
        selected = editor.getText().subSequence(a, b).toString();
        pendingQuoteStart = a;
        pendingQuoteEnd = b;
      }
    }
    quoteDialog(null, selected);
  }

  void quoteDialog(JSONObject existing, String selected) {
    if (existing == null && selected.isEmpty()) {
      pendingQuoteStart = -1;
      pendingQuoteEnd = -1;
    }
    LinearLayout f = col();
    f.setPadding(dp(16), dp(8), dp(16), dp(16));
    EditText
        term =
            field("Entry title", existing == null ? selected : existing.optString("term"), false),
        definition =
            field(
                "Definition or research note",
                existing == null ? "" : existing.optString("definition"),
                true),
        excerpt = field("Quotation (optional)", selected, true),
        source =
            field(
                "Attribution or source URL (optional)",
                existing == null ? "" : existing.optString("source"),
                false);
    add(f, term);
    add(f, definition);
    add(f, excerpt);
    add(f, source);
    ScrollView sc = new ScrollView(this);
    sc.addView(f);
    AlertDialog d =
        dialog()
            .setTitle(existing == null ? "Keep a reference" : "Reference entry")
            .setView(sc)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      if (term.getText().toString().trim().isEmpty()
                          || definition.getText().toString().trim().isEmpty()) {
                        msg("Add an entry title and a definition or note.");
                        return;
                      }
                      JSONObject q =
                          existing == null
                              ? Model.object(
                                  "id",
                                  Model.id(),
                                  "pageId",
                                  page == null ? "" : page.optString("id"))
                              : existing;
                      Model.put(q, "term", term.getText().toString());
                      Model.put(q, "definition", definition.getText().toString());
                      Model.put(q, "excerpt", excerpt.getText().toString());
                      Model.put(q, "source", source.getText().toString());
                      if (existing == null) {
                        Model.put(q, "startOffset", pendingQuoteStart);
                        Model.put(q, "endOffset", pendingQuoteEnd);
                        book.optJSONArray("glossary").put(q);
                      }
                      if (!BookStructure.active(book)) BookStructure.initialize(book, false);
                      BookStructure.references(book);
                      persist();
                      d.dismiss();
                      msg("Reference saved.");
                      if (tab.equals("Notes")) showBook();
                    }));
    d.show();
  }

  void read() {
    ensurePage();
    if (BookStructure.active(book)) {
      BookUi.read(this);
      return;
    }
    add(body, heading("Read with fresh eyes"));
    if (page == null) {
      add(body, text("Your manuscript will appear here as you write.", 17, muted));
      return;
    }
    add(body, button(PageMetadata.number(book, page), () -> pagePicker()));
    buttons(
        body,
        new String[] {"Read aloud", "Stop", "Contents"},
        new Runnable[] {() -> readAloud(), () -> stopSpeech(), () -> contents()});
    LinearLayout t = tile();
    add(t, text(page.optString("title"), 26, ink));
    TextView prose =
        text(
            page.optString("text").isEmpty() ? "This section is blank." : page.optString("text"),
            fontSize,
            ink);
    prose.setText(
        RichText.styled(
            page.optString("text").isEmpty() ? "This section is blank." : page.optString("text"),
            page.optJSONArray("rich"),
            getResources().getDisplayMetrics().scaledDensity * 4f / 3f,
            RichEditor.fonts(this)));
    prose.setTypeface(android.graphics.Typeface.SERIF);
    prose.setLineSpacing(dp(7), 1);
    add(t, prose);
    add(t, text(Model.folio(book, index()), 12, muted));
    buttons(
        body,
        new String[] {"‹ Previous", "Next ›"},
        new Runnable[] {() -> step(-1), () -> step(1)});
    add(
        body,
        text(
            "Reading labels follow your outline. PDF export creates actual pages and fresh page"
                + " numbers.",
            12,
            muted));
  }

  void refreshPageLabels() {
    if (book == null || !BookStructure.active(book) || page == null) return;
    if (jumpSourceButton != null) {
      jumpSourceButton.setText(PageMetadata.number(book, page));
      jumpSourceButton.setContentDescription(
          "Publication page " + PageMetadata.number(book, page) + ". Jump to page.");
    }
    if (automaticPage(page)
        && editor != null
        && !editor.getText().toString().equals(BookStructure.text(page)))
      editor.setText(BookStructure.text(page));
    if (("Read".equals(tab) || "Outline".equals(tab)) && !designer.active) showBook();
  }

  boolean automaticPage(JSONObject p) {
    return BookStructure.active(book) && BookStructure.automatic(p);
  }

  void contents() {
    if (BookStructure.active(book)) {
      BookUi.physicalPicker(this);
      return;
    }
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < pages().length(); i++) {
      JSONObject p = pages().optJSONObject(i);
      s.append(p.optString("title")).append("  ·  ").append(Model.folio(book, i)).append('\n');
    }
    dialog()
        .setTitle("Contents · section labels")
        .setMessage(s.toString())
        .setPositiveButton("Close", null)
        .show();
  }

  void readAloud() {
    if (!ttsReady) {
      msg("Read-aloud is unavailable. Enable an installed speech engine in Android settings.");
      return;
    }
    int result = speech.setLanguage(Locale.getDefault());
    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
      msg("Install an offline voice for your language in Android settings.");
      return;
    }
    android.speech.tts.Voice chosen = null;
    Set<android.speech.tts.Voice> voices = speech.getVoices();
    if (voices != null)
      for (android.speech.tts.Voice v : voices)
        if (!v.isNetworkConnectionRequired()
            && v.getLocale().getLanguage().equals(Locale.getDefault().getLanguage())) {
          chosen = v;
          break;
        }
    if (chosen == null) {
      msg("Install an offline voice in Android text-to-speech settings first.");
      return;
    }
    speech.setVoice(chosen);
    speech.setSpeechRate(.93f);
    speech.stop();
    String s = BookStructure.title(page) + ". " + BookStructure.text(page);
    int limit = TextToSpeech.getMaxSpeechInputLength() - 1;
    for (int i = 0; i < s.length(); ) {
      int end = Math.min(i + limit, s.length());
      if (end < s.length()) {
        int space = s.lastIndexOf(' ', end);
        if (space > i) end = space;
      }
      speech.speak(s.substring(i, end), TextToSpeech.QUEUE_ADD, null, Model.id());
      i = end;
    }
    msg("Reading this section with an offline voice.");
  }

  void stopSpeech() {
    if (speech != null) speech.stop();
  }

  void settings() {
    flush();
    LinearLayout f = col();
    f.setPadding(dp(20), dp(8), dp(20), dp(16));
    add(f, text("YOUR WRITING ROOM", 12, muted));
    android.content.res.Configuration window = getResources().getConfiguration();
    add(
        f,
        text(
            "Window profile: "
                + AdaptiveUi.profile(window.screenWidthDp)
                + " · "
                + window.screenWidthDp
                + " × "
                + window.screenHeightDp
                + " dp. Landscape Read shows facing pages at proportional scale.",
            14,
            muted));
    if (book == null)
      add(
          f,
          button(
              "Export all books as backup",
              () -> {
                try {
                  pendingBytes = data.toString(2).getBytes(StandardCharsets.UTF_8);
                  chooseSave("json", "application/json", "Bookloom-backup.json");
                } catch (Exception e) {
                  msg("Could not prepare backup.");
                }
              }));
    add(f,text("Studio appearance",16,ink));
    Spinner studioStyle=spinner(StudioSkin.STYLES,prefs.getString("studioStyle",StudioSkin.STYLES[0]));add(f,studioStyle);
    CheckBox dark = new CheckBox(this);
    dark.setText("Dark appearance for Classic studio");
    dark.setTextColor(ink);
    dark.setChecked(prefs.getBoolean("dark", false));
    add(f, dark);
    add(f, text("Reading & writing text size", 16, ink));
    SeekBar size = new SeekBar(this);
    size.setMax(14);
    size.setProgress(fontSize - 16);
    TextView value = text(fontSize + " sp", 13, muted);
    add(f, size);
    add(f, value);
    size.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int n, boolean u) {
            value.setText((16 + n) + " sp");
          }
        });
    EditText goal = null;
    if (book != null) {
      goal = field("Word goal", String.valueOf(book.optInt("goal", 50000)), false);
      goal.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
      add(f, text("Book word goal", 16, ink));
      add(f, goal);
    }
    EditText goalField = goal;
    add(
        f,
        text(
            "Drafts save to this device. Uninstalling the app removes them. Export a Bookloom"
                + " backup to keep all books, versions and notes.",
            14,
            muted));
    add(
        f,
        button(
            "Publication template defaults",
            () -> {
              if (book != null) flow.menu();
              else
                dialog()
                    .setTitle("Default import template")
                    .setItems(
                        Publication.NAMES,
                        (di, n) -> {
                          if (n < 5) {
                            prefs
                                .edit()
                                .putString(
                                    "publicationDefault",
                                    Publication.preset(Publication.NAMES[n]).toString())
                                .apply();
                            msg("Default import template saved.");
                          } else msg("Open a book to customize and save your default arrangement.");
                        })
                    .show();
            }));
    Button advancedTour = button("Replay Advanced layout walkthrough", () -> {});
    add(f, advancedTour);
    Button tour = button("Replay onboarding walkthrough", () -> {});
    f.addView(tour, 1);
    add(
        f,
        text(
            "Bookloom 1.11 · Native Android · No network permission\n"
                + "Read-aloud uses a separately installed offline voice.",
            12,
            muted));
    ScrollView sc = new ScrollView(this);
    sc.addView(f);
    AlertDialog d =
        dialog()
            .setTitle("Settings")
            .setView(sc)
            .setNegativeButton("Close", null)
            .setPositiveButton(
                "Apply",
                (di, w) -> {
                  fontSize = 16 + size.getProgress();
                  prefs
                      .edit()
                      .putString("studioStyle",studioStyle.getSelectedItem().toString())
                      .putBoolean("dark", dark.isChecked())
                      .putInt("fontSize", fontSize)
                      .apply();
                  if (goalField != null) {
                    try {
                      int n = Integer.parseInt(goalField.getText().toString());
                      if (n > 0) Model.put(book, "goal", n);
                    } catch (Exception e) {
                      msg("Word goal unchanged: enter a positive number.");
                    }
                  }
                  persist();
                  palette();
                  if (book == null) shelf();
                  else showBook();
                })
            .create();
    advancedTour.setOnClickListener(
        v -> {
          d.dismiss();
          designer.tour(0);
        });
    tour.setOnClickListener(
        v -> {
          d.dismiss();
          walkthrough(0);
        });
    d.show();
  }

  void walkthrough(int step) {
    String[] titles = {
      "Welcome to Bookloom",
      "1. Give your book a home",
      "2. Shape the outline",
      "3. Page titles and autosave",
      "4. Write without losing your place",
      "5. Revise with confidence",
      "6. Keep your work with you"
    };
    String[] descriptions = {
      "A quiet writing studio that works entirely offline. Take a quick look around, or skip and"
          + " begin. You can replay this tour from Settings.",
      "Tap New book on your shelf. Give it a title and an optional author. Each book keeps its own"
          + " manuscript, notes and research. New books start with a blank Title page and Chapter 1 title page.",
      "Use Add page or Next on a chapter opener to begin the story. Open Tools (or the wide-screen Book tools panel) for mode switching, reflow and export. Navigation moves from the bottom of a phone to a left rail on wider windows; Show outline expands page shortcuts. Book structure & pagination creates labeled front/back matter and live Contents. Roman front matter and Arabic text count every blank and opener; the first story page is 2 because the opener counts as 1.",
      "Outline cards follow publication page order. Each card’s number is its export folio; its title field is editable and autosaves. Clear a title and tap away to restore a label such as CH1_pp.3, which follows chapter and page changes. Titles are metadata only. Find page/chapter types and book parts in Arrange → Section details, word counts in Write, and review status in Notes.",
      "Open Write. Select text for Bold, Italic, Underline or Style. Wrap changes the editing view. Drafts and rich formatting autosave. Use Layout & reflow for publication templates and optional live synchronization; Focus and the lock are still available.",
      "Save version before a big edit. History compares old and current wording and restores a"
          + " draft while keeping the previous one. Notes holds review status and reference"
          + " entries. Saving a captured quote creates glossary, quotations and index scaffolding with updating page references.",
      "Read previews your words and offers offline read-aloud when a voice is installed. Export a"
          + " backup for all books and history, plain text for sharing, or PDF for reading. A"
          + " backup is the safest way to move to another device."
    };
    LinearLayout f = col();
    f.setPadding(dp(24), dp(12), dp(24), dp(20));
    add(f, text((step + 1) + " / " + titles.length, 12, muted));
    add(f, heading(titles[step]));
    add(f, text(descriptions[step], 18, ink));
    AlertDialog.Builder b =
        dialog()
            .setView(f)
            .setCancelable(false)
            .setNegativeButton("Skip", (d, w) -> prefs.edit().putBoolean("onboarded", true).apply())
            .setPositiveButton(
                step == titles.length - 1 ? "Start writing" : "Next",
                (d, w) -> {
                  if (step == titles.length - 1) prefs.edit().putBoolean("onboarded", true).apply();
                  else walkthrough(step + 1);
                });
    if (step > 0) b.setNeutralButton("Back", (d, w) -> walkthrough(step - 1));
    b.show();
  }

  void exportMenu() {
    flush();
    dialog()
        .setTitle("Export your work")
        .setItems(
            new String[] {
              "Bookloom backup · all books & history",
              "Manuscript · plain text",
              "Reading copy · PDF"
            },
            (d, n) -> {
              try {
                if (n == 0) {
                  pendingBytes = data.toString(2).getBytes(StandardCharsets.UTF_8);
                  chooseSave("json", "application/json", "Bookloom-backup.json");
                } else if (n == 1) {
                  pendingBytes = Model.manuscript(book).getBytes(StandardCharsets.UTF_8);
                  chooseSave("txt", "text/plain", safeTitle() + ".txt");
                } else {
                  pendingBytes = makePdf(book);
                  chooseSave("pdf", "application/pdf", safeTitle() + ".pdf");
                }
              } catch (Exception e) {
                msg("Could not prepare export: " + e.getMessage());
              }
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  String safeTitle() {
    return book.optString("title").replaceAll("[^\\p{L}\\p{N} ._-]", "_");
  }

  void chooseSave(String kind, String mime, String name) {
    exportKind = kind;
    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType(mime);
    i.putExtra(Intent.EXTRA_TITLE, name);
    startActivityForResult(i, CREATE);
  }

  void importMenu() {
    dialog()
        .setTitle("Bring in your writing")
        .setItems(
            new String[] {
              "Restore / merge Bookloom backup (.json)",
              "Import manuscript · TXT / MD / HTML / DOCX"
            },
            (d, n) -> {
              Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
              i.addCategory(Intent.CATEGORY_OPENABLE);
              i.setType(n == 0 ? "application/json" : "*/*");
              startActivityForResult(i, n == 0 ? IMPORT : TEXT_IMPORT);
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  @Override
  protected void onActivityResult(int request, int result, Intent intent) {
    super.onActivityResult(request, result, intent);
    if (designer != null && designer.result(request, result, intent)) return;
    if (result != RESULT_OK || intent == null) {
      pendingBytes = null;
      return;
    }
    Uri uri = intent.getData();
    if (request == ReflowImport.REQUEST) {
      ReflowImport.read(this, uri);
      return;
    }
    if (request == TEXT_IMPORT) {
      Manuscript.read(this, uri);
      return;
    }
    try {
      if (request == CREATE) {
        if (pendingBytes == null) {
          msg("Export expired while Android restarted the app. Please export again.");
          return;
        }
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
          if (out == null) throw new IOException("Could not open destination");
          out.write(pendingBytes);
        }
        pendingBytes = null;
        msg("Export saved.");
      } else if (request == IMPORT || request == TEXT_IMPORT) {
        String content = readUri(uri, (request == IMPORT ? 96 : 30) * 1024 * 1024);
        if (request == TEXT_IMPORT) {
          EditText name = field("Book title", "Imported manuscript", false);
          dialog()
              .setTitle("Import text as a new book")
              .setView(name)
              .setNegativeButton("Cancel", null)
              .setPositiveButton(
                  "Import",
                  (d, w) -> {
                    JSONObject b =
                        Model.book(
                            name.getText().toString().trim().isEmpty()
                                ? "Imported manuscript"
                                : name.getText().toString(),
                            "");
                    JSONObject p = Model.page("Manuscript", "Chapter", "Manuscript");
                    Model.put(p, "text", content);
                    Model.put(
                        p,
                        "versions",
                        new JSONArray().put(Model.version(content, "Imported text")));
                    b.optJSONArray("pages").put(p);
                    books.put(b);
                    persist();
                    book = b;
                    tab = "Write";
                    showBook();
                  })
              .show();
        } else {
          JSONObject incoming = new JSONObject(content);
          Model.validate(incoming);
          int n = incoming.getJSONArray("books").length();
          dialog()
              .setTitle("Import " + n + " book(s)?")
              .setMessage(
                  "Imported books are added as separate copies. Your current books stay on the"
                      + " shelf.")
              .setNegativeButton("Cancel", null)
              .setPositiveButton(
                  "Import copies",
                  (d, w) -> {
                    if (loading) {
                      File original = new File(getFilesDir(), "studio.json"),
                          preserved =
                              new File(
                                  getFilesDir(),
                                  "studio-unreadable-" + System.currentTimeMillis() + ".json");
                      if (original.exists() && !original.renameTo(preserved)) {
                        msg("Recovery could not preserve the unreadable file. Import cancelled.");
                        return;
                      }
                      loading = false;
                    }
                    JSONArray a = incoming.optJSONArray("books");
                    for (int j = 0; j < a.length(); j++) {
                      JSONObject b = a.optJSONObject(j);
                      Model.put(b, "id", Model.id());
                      Model.put(b, "title", b.optString("title") + " (imported)");
                      BookStructure.initialize(b, false);
                      books.put(b);
                    }
                    persist();
                    shelf();
                    msg("Backup imported.");
                  })
              .show();
        }
      }
    } catch (Exception | OutOfMemoryError e) {
      msg("Could not complete file action: " + e.getMessage());
    }
  }

  String readUri(Uri uri, int max) throws IOException {
    try (InputStream in = getContentResolver().openInputStream(uri);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      if (in == null) throw new IOException("File unavailable");
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) != -1) {
        if (out.size() + n > max)
          throw new IOException(
              "This file exceeds the " + (max / 1024 / 1024) + " MB import limit");
        out.write(buf, 0, n);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  byte[] makePdf(JSONObject b) throws IOException {
    if (BookStructure.active(b)) return BookUi.pdf(this, b);
    PdfDocument pdf = new PdfDocument();
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setTypeface(android.graphics.Typeface.SERIF);
    paint.setColor(Color.BLACK);
    paint.setTextSize(12);
    ArrayList<String> lines = new ArrayList<>();
    lines.add(b.optString("title"));
    lines.add(b.optString("author"));
    lines.add("");
    JSONArray a = b.optJSONArray("pages");
    for (int i = 0; i < a.length(); i++) {
      JSONObject p = a.optJSONObject(i);
      lines.add("");
      wrapPdf(p.optString("title"), paint, lines);
      lines.add("");
      wrapPdf(p.optString("text"), paint, lines);
    }
    int per = 39, total = Math.max(1, (lines.size() + per - 1) / per);
    for (int n = 0; n < total; n++) {
      PdfDocument.Page p =
          pdf.startPage(new PdfDocument.PageInfo.Builder(420, 595, n + 1).create());
      Canvas c = p.getCanvas();
      int y = 50;
      for (int j = n * per; j < Math.min((n + 1) * per, lines.size()); j++) {
        c.drawText(lines.get(j), 40, y, paint);
        y += 13;
      }
      c.drawText(String.valueOf(n + 1), 205, 570, paint);
      pdf.finishPage(p);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    pdf.writeTo(out);
    pdf.close();
    return out.toByteArray();
  }

  void wrapPdf(String text, Paint p, ArrayList<String> lines) {
    for (String paragraph : text.split("\n", -1)) {
      if (paragraph.isEmpty()) {
        lines.add("");
        continue;
      }
      int start = 0;
      while (start < paragraph.length()) {
        int count = p.breakText(paragraph, start, paragraph.length(), true, 340, null);
        int end = Math.min(paragraph.length(), start + Math.max(1, count));
        if (end < paragraph.length()) {
          int sp = paragraph.lastIndexOf(' ', end);
          if (sp > start) end = sp;
        }
        lines.add(paragraph.substring(start, end));
        start = end;
        while (start < paragraph.length() && paragraph.charAt(start) == ' ') start++;
      }
    }
  }

  void load() {
    File f = new File(getFilesDir(), "studio.json");
    AtomicFile file = new AtomicFile(f);
    try {
      byte[] bytes = file.readFully();
      data = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
      Model.validate(data);
    } catch (FileNotFoundException e) {
      data = Model.blank();
    } catch (Exception e) {
      data = Model.blank();
      handler.post(
          () ->
              dialog()
                  .setTitle("Saved data could not be opened")
                  .setMessage(
                      "The original file has been left untouched. Import a Bookloom backup to"
                          + " recover your work. To avoid overwriting the original, saving is"
                          + " disabled for this session.")
                  .setPositiveButton("Close", null)
                  .show());
      loading = true;
    }
    books = data.optJSONArray("books");
    for (int i = 0; i < books.length(); i++) {
      JSONObject b = books.optJSONObject(i);
      BookStructure.initialize(b, false);
    }
  }

  void scheduleSave() {
    if (delayedSave != null) handler.removeCallbacks(delayedSave);
    delayedSave = () -> persist();
    handler.postDelayed(delayedSave, 650);
  }

  void flush() {
    if (delayedSave != null) {
      handler.removeCallbacks(delayedSave);
      delayedSave = null;
      persist();
    }
  }

  boolean persist() {
    if (loading) return false;
    if (book != null) {
      BookStructure.normalize(book);
      Model.put(book, "updated", System.currentTimeMillis());
      if (BookStructure.active(book))
        Model.put(
            book,
            "paginationPending",
            !Publication.signature(book).equals(book.optString("flowLastSignature")));
    }
    AtomicFile file = new AtomicFile(new File(getFilesDir(), "studio.json"));
    FileOutputStream out = null;
    try {
      out = file.startWrite();
      out.write(data.toString().getBytes(StandardCharsets.UTF_8));
      file.finishWrite(out);
      if (saveState != null) saveState.setText("Saved on this device");
      if (flow != null
          && book != null
          && book.optJSONObject("publication") != null
          && (book.optJSONObject("publication").optBoolean("enabled")
              || BookStructure.active(book))) flow.schedule();
      return true;
    } catch (Exception e) {
      if (out != null) file.failWrite(out);
      if (saveState != null) saveState.setText("Save failed — export a backup");
      msg("Device save failed. Export a backup now.");
      return false;
    }
  }

  @Override
  public void onBackPressed() {
    flush();
    stopSpeech();
    if (designer != null && designer.active) {
      designer.close();
      return;
    }
    if (focus) {
      focus = false;
      tab = "Write";
      showBook();
    } else if (book != null) shelf();
    else super.onBackPressed();
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration configuration) {
    super.onConfigurationChanged(configuration);
    rebuildWindow();
  }

  void rebuildWindow() {
    int start = editor == null ? -1 : editor.getSelectionStart();
    int end = editor == null ? -1 : editor.getSelectionEnd();
    boolean editing = editor != null && editor.hasFocus();
    int scrollY = scroll == null ? 0 : scroll.getScrollY();
    flush();
    if(designer != null && designer.active){designer.show();return;}
    if(focus){focusMode();restoreViewport(start,end,editing,scrollY);return;}
    if(book == null)shelf();else showBook();
    restoreViewport(start,end,editing,scrollY);
  }

  void restoreViewport(int start,int end,boolean editing,int scrollY){
    if(editor != null && start >= 0){
      int length=editor.length();editor.setSelection(Math.min(start,length),Math.min(Math.max(0,end),length));
      if(editing)editor.requestFocus();
    }
    ScrollView target=scroll;
    if(target != null)target.post(() -> target.scrollTo(0,scrollY));
  }

  @Override
  protected void onPause() {
    flush();
    stopSpeech();
    super.onPause();
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    flush();
    super.onSaveInstanceState(out);
    out.putString("bookId", book == null ? "" : book.optString("id"));
    out.putString("pageId", page == null ? "" : page.optString("id"));
    out.putString("tab", tab);
    out.putInt("selectionStart",editor == null ? -1 : editor.getSelectionStart());
    out.putInt("selectionEnd",editor == null ? -1 : editor.getSelectionEnd());
    out.putBoolean("editing",editor != null && editor.hasFocus());
    out.putInt("workspaceScroll",scroll == null ? 0 : scroll.getScrollY());
    out.putBoolean("railExpanded",railExpanded);
    out.putString("readLeafKey", readLeafKey);
    if (advancedMode && designer != null && designer.active && designer.doc != null)
      out.putString("layoutId", designer.doc.optString("id"));
  }

  @Override
  protected void onRestoreInstanceState(Bundle state) {
    super.onRestoreInstanceState(state);
    String id = state.getString("bookId", "");
    for (int i = 0; i < books.length(); i++)
      if (books.optJSONObject(i).optString("id").equals(id)) {
        book = books.optJSONObject(i);
        for (int j = 0; j < pages().length(); j++)
          if (pages().optJSONObject(j).optString("id").equals(state.getString("pageId")))
            page = pages().optJSONObject(j);
        tab = state.getString("tab", "Outline");
        readLeafKey = state.getString("readLeafKey");
        railExpanded=state.getBoolean("railExpanded",false);
        showBook();
        restoreViewport(state.getInt("selectionStart",-1),state.getInt("selectionEnd",-1),state.getBoolean("editing",false),state.getInt("workspaceScroll",0));
        if (advancedMode && state.containsKey("layoutId")) {
          designer.open();
          JSONObject target = designer.findDoc(state.getString("layoutId"));
          if (target != null) {
            designer.doc = target;
            designer.show();
          }
        }
        break;
      }
  }

  @Override
  public Object onRetainNonConfigurationInstance() {
    return Boolean.valueOf(advancedMode);
  }

  void toggleAdvanced() {
    flush();
    stopSpeech();
    advancedMode = !advancedMode;
    if (!advancedMode && designer.active) designer.close();
    else if (book == null) shelf();
    else if (focus) focusMode();
    else showBook();
    if (advancedMode && !prefs.getBoolean("advancedOnboarded", false)) designer.tour(0);
  }

  @Override
  protected void onDestroy() {
    flush();
    if (speech != null) {
      speech.stop();
      speech.shutdown();
    }
    if (designer != null) designer.worker.shutdownNow();
    if (flow != null) flow.stop();
    super.onDestroy();
  }
}
