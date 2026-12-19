package com.a1decoration.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A1 Decoration Admin - fully native Android app.
 * No WebView: every screen is built with native views and talks to the
 * Cloudflare Worker API over HttpURLConnection.
 */
public class MainActivity extends Activity {

    private static final String API_BASE = "https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev";
    private static final String IMAGE_BASE = "https://a1-decoration.pages.dev";
    private static final int REQ_PICK_PHOTO = 41;

    private boolean dark;
    private int cPrimary, cPrimaryDark, cBg, cCard, cText, cMuted, cBorder, cSoft, cGreen, cRed;

    private void palette() {
        cPrimary = Color.parseColor("#E0218A");
        cPrimaryDark = Color.parseColor("#B8126E");
        cGreen = Color.parseColor("#1B9E57");
        cRed = Color.parseColor("#D92D20");
        if (dark) {
            cBg = Color.parseColor("#1D0F18");
            cCard = Color.parseColor("#2C1724");
            cText = Color.parseColor("#FFF3F9");
            cMuted = Color.parseColor("#D8A9C4");
            cBorder = Color.parseColor("#4A2439");
            cSoft = Color.parseColor("#3A1D2E");
        } else {
            cBg = Color.parseColor("#FFF5FA");
            cCard = Color.WHITE;
            cText = Color.parseColor("#2B1220");
            cMuted = Color.parseColor("#8A5A72");
            cBorder = Color.parseColor("#F6CFE2");
            cSoft = Color.parseColor("#FFE7F2");
        }
    }

    private SharedPreferences prefs;
    private String token = "";
    private JSONObject user;
    private final List<JSONObject> products = new ArrayList<>();
    private final List<JSONObject> categories = new ArrayList<>();
    private final List<JSONObject> customers = new ArrayList<>();
    private JSONObject stats;
    private String currentTab = "dashboard";
    private String categoryFilter = null;
    private String productSearch = "";
    private String sectionFilter = "all";
    private String editorSection = "product";
    private boolean inEditor = false;
    private JSONObject editingProduct;
    private String editorImageData = "";
    private ImageView editorPreview;
    private FrameLayout root;
    private FrameLayout loadingOverlay;
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> imageCache = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("a1_admin", MODE_PRIVATE);
        dark = prefs.getBoolean("dark", false);
        palette();
        token = prefs.getString("token", "");
        String savedUser = prefs.getString("user", "");
        if (!savedUser.isEmpty()) {
            try { user = new JSONObject(savedUser); } catch (Exception ignored) { }
        }
        root = new FrameLayout(this);
        setContentView(root);
        if (!token.isEmpty() && user != null) {
            showMain("dashboard");
            refreshAll(true);
        } else {
            showLogin();
        }
    }

    // ================= helpers =================
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable cardBg() {
        GradientDrawable d = rounded(cCard, 20);
        d.setStroke(dp(1), cBorder);
        return d;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams lpMargins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private Button primaryButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{cPrimary, cPrimaryDark});
        d.setCornerRadius(dp(16));
        b.setBackground(d);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        return b;
    }

    private Button softButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        GradientDrawable d = rounded(cSoft, 16);
        d.setStroke(dp(1), cBorder);
        b.setBackground(d);
        b.setPadding(dp(16), dp(11), dp(16), dp(11));
        return b;
    }

    private EditText input(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(cMuted);
        e.setTextColor(cText);
        e.setTextSize(16);
        e.setInputType(inputType);
        GradientDrawable d = rounded(cCard, 16);
        d.setStroke(dp(1), cBorder);
        e.setBackground(d);
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        e.setSingleLine(true);
        return e;
    }

    private void styleChoiceButton(Button b, boolean active) {
        if (active) {
            GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{cPrimary, cPrimaryDark});
            d.setCornerRadius(dp(16));
            b.setBackground(d);
            b.setTextColor(Color.WHITE);
        } else {
            GradientDrawable d = rounded(cSoft, 16);
            d.setStroke(dp(1), cBorder);
            b.setBackground(d);
            b.setTextColor(dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        }
    }

    private TextView label(String s) {
        TextView t = text(s, 13, cMuted, true);
        t.setPadding(dp(2), dp(14), 0, dp(6));
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void setLoading(boolean show, String message) {
        if (loadingOverlay != null) root.removeView(loadingOverlay);
        loadingOverlay = null;
        if (!show) return;
        loadingOverlay = new FrameLayout(this);
        loadingOverlay.setBackgroundColor(Color.argb(90, 40, 5, 25));
        loadingOverlay.setClickable(true);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(cCard, 22));
        box.setPadding(dp(28), dp(24), dp(28), dp(24));
        ProgressBar bar = new ProgressBar(this);
        box.addView(bar, lp(dp(44), dp(44)));
        TextView t = text(message, 15, cText, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        loadingOverlay.addView(box, p);
        root.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private String money(int v) { return "\u20B9" + String.format("%,d", v); }

    private String initials(String name) {
        if (name == null || name.trim().isEmpty()) return "A";
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(2, parts.length); i++) {
            if (!parts[i].isEmpty()) sb.append(Character.toUpperCase(parts[i].charAt(0)));
        }
        return sb.length() == 0 ? "A" : sb.toString();
    }

    // ================= API =================
    private interface ApiCallback {
        void onOk(JSONObject json);
        void onError(String message, int code);
    }

    private void api(final String method, final String path, final JSONObject body, final ApiCallback cb) {
        io.execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(API_BASE + path);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(method);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("Accept", "application/json");
                    conn.setRequestProperty("User-Agent", "A1DecorationAdminNative/3.0");
                    if (!token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
                    if (body != null) {
                        conn.setDoOutput(true);
                        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                        OutputStream os = conn.getOutputStream();
                        os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                        os.close();
                    }
                    int code = conn.getResponseCode();
                    InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                    String text = readAll(is);
                    JSONObject json;
                    try { json = new JSONObject(text); }
                    catch (Exception e) { json = new JSONObject(); }
                    final JSONObject result = json;
                    final int fcode = code;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (fcode >= 200 && fcode < 300 && result.optBoolean("ok", true)) {
                                cb.onOk(result);
                            } else {
                                String err = result.optString("error", "Something went wrong. Please try again.");
                                cb.onError(err, fcode);
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            cb.onError("No internet connection. Please check your network and try again.", 0);
                        }
                    });
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    // ================= images =================
    private void loadImage(final ImageView view, final String imageData) {
        if (imageData == null || imageData.isEmpty()) {
            view.setImageDrawable(null);
            view.setBackground(rounded(cSoft, 14));
            return;
        }
        final String key = imageData.length() > 120 ? imageData.substring(0, 120) + imageData.length() : imageData;
        view.setTag(key);
        Bitmap cached = imageCache.get(key);
        if (cached != null) { view.setImageBitmap(cached); return; }
        view.setImageDrawable(null);
        view.setBackground(rounded(cSoft, 14));
        io.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = null;
                try {
                    if (imageData.startsWith("data:image")) {
                        int comma = imageData.indexOf(',');
                        byte[] bytes = Base64.decode(imageData.substring(comma + 1), Base64.DEFAULT);
                        bmp = decodeSampled(bytes, 360);
                    } else {
                        String url = imageData.startsWith("http") ? imageData
                                : IMAGE_BASE + (imageData.startsWith("/") ? imageData : "/" + imageData);
                        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                        conn.setConnectTimeout(12000);
                        conn.setReadTimeout(15000);
                        InputStream is = conn.getInputStream();
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                        is.close();
                        conn.disconnect();
                        bmp = decodeSampled(bos.toByteArray(), 360);
                    }
                } catch (Exception ignored) { }
                final Bitmap result = bmp;
                if (result != null) imageCache.put(key, result);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (result != null && key.equals(view.getTag())) {
                            view.setBackground(null);
                            view.setImageBitmap(result);
                        }
                    }
                });
            }
        });
    }

    private Bitmap decodeSampled(byte[] bytes, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    // ================= native vector icons =================
    private static class IconView extends View {
        static final int DASHBOARD = 0, FOLDER = 1, BOX = 2, USERS = 3, GEAR = 4, EYE = 5, EYE_OFF = 6;
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(android.content.Context ctx, int kind, int color) {
            super(ctx);
            this.kind = kind;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float u = Math.min(w, h) / 24f;
            paint.setStrokeWidth(2f * u);
            Path p = new Path();
            switch (kind) {
                case DASHBOARD:
                    canvas.drawRoundRect(new RectF(3*u,3*u,10*u,10*u), 2*u, 2*u, paint);
                    canvas.drawRoundRect(new RectF(14*u,3*u,21*u,10*u), 2*u, 2*u, paint);
                    canvas.drawRoundRect(new RectF(3*u,14*u,10*u,21*u), 2*u, 2*u, paint);
                    canvas.drawRoundRect(new RectF(14*u,14*u,21*u,21*u), 2*u, 2*u, paint);
                    break;
                case FOLDER:
                    p.moveTo(3*u, 7*u); p.lineTo(3*u, 19*u); p.lineTo(21*u, 19*u); p.lineTo(21*u, 8*u);
                    p.lineTo(12*u, 8*u); p.lineTo(9.5f*u, 5*u); p.lineTo(4*u, 5*u); p.close();
                    canvas.drawPath(p, paint);
                    break;
                case BOX:
                    p.moveTo(12*u, 3*u); p.lineTo(21*u, 7.5f*u); p.lineTo(21*u, 16.5f*u);
                    p.lineTo(12*u, 21*u); p.lineTo(3*u, 16.5f*u); p.lineTo(3*u, 7.5f*u); p.close();
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(3*u, 7.5f*u); p.lineTo(12*u, 12*u); p.lineTo(21*u, 7.5f*u);
                    p.moveTo(12*u, 12*u); p.lineTo(12*u, 21*u);
                    canvas.drawPath(p, paint);
                    break;
                case USERS:
                    canvas.drawCircle(9*u, 8*u, 3.6f*u, paint);
                    p.moveTo(2.5f*u, 20*u);
                    p.cubicTo(2.5f*u, 15.5f*u, 5.5f*u, 13.5f*u, 9*u, 13.5f*u);
                    p.cubicTo(12.5f*u, 13.5f*u, 15.5f*u, 15.5f*u, 15.5f*u, 20*u);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(16*u, 5.2f*u);
                    p.cubicTo(18.6f*u, 5.8f*u, 20*u, 8*u, 19.4f*u, 10.6f*u);
                    p.moveTo(17.5f*u, 14*u);
                    p.cubicTo(19.8f*u, 14.8f*u, 21.5f*u, 16.8f*u, 21.5f*u, 20*u);
                    canvas.drawPath(p, paint);
                    break;
                case GEAR:
                    canvas.drawCircle(12*u, 12*u, 3.2f*u, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        float x1 = (float) (12*u + Math.cos(a) * 6.2f * u);
                        float y1 = (float) (12*u + Math.sin(a) * 6.2f * u);
                        float x2 = (float) (12*u + Math.cos(a) * 9f * u);
                        float y2 = (float) (12*u + Math.sin(a) * 9f * u);
                        canvas.drawLine(x1, y1, x2, y2, paint);
                    }
                    break;
                case EYE:
                case EYE_OFF:
                    p.moveTo(2.5f*u, 12*u);
                    p.cubicTo(6*u, 5.5f*u, 18*u, 5.5f*u, 21.5f*u, 12*u);
                    p.cubicTo(18*u, 18.5f*u, 6*u, 18.5f*u, 2.5f*u, 12*u);
                    canvas.drawPath(p, paint);
                    canvas.drawCircle(12*u, 12*u, 3f*u, paint);
                    if (kind == EYE_OFF) canvas.drawLine(4*u, 20*u, 20*u, 4*u, paint);
                    break;
            }
        }
    }

    // ================= login =================
    private void showLogin() {
        inEditor = false;
        root.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.parseColor("#3A0F2A"), cBg}
                     : new int[]{Color.parseColor("#FFD6EC"), cBg});
        scroll.setBackground(bg);
        LinearLayout page = column();
        page.setPadding(dp(22), dp(48), dp(22), dp(32));
        page.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        page.addView(logo, lp(dp(104), dp(104)));

        TextView title = text("A1 Decoration", 30, cText, true);
        title.setGravity(Gravity.CENTER);
        page.addView(title, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        TextView sub = text("Admin Panel - sign in to manage your store", 15, cMuted, false);
        sub.setGravity(Gravity.CENTER);
        page.addView(sub, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 24));

        LinearLayout card = column();
        card.setBackground(cardBg());
        card.setPadding(dp(20), dp(8), dp(20), dp(22));
        card.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(label("Username"));
        final EditText username = input("Enter admin username", InputType.TYPE_CLASS_TEXT);
        card.addView(username, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(label("Password"));
        LinearLayout passRow = row();
        final EditText password = input("Enter password",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams pp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.weight = 1;
        passRow.addView(password, pp);
        final FrameLayout eyeBtn = new FrameLayout(this);
        eyeBtn.setBackground(rounded(cSoft, 14));
        final IconView[] eyeIcon = {new IconView(this, IconView.EYE, cPrimaryDark)};
        eyeBtn.addView(eyeIcon[0], new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        LinearLayout.LayoutParams ep = lp(dp(52), dp(52));
        ep.setMargins(dp(10), 0, 0, 0);
        passRow.addView(eyeBtn, ep);
        card.addView(passRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final boolean[] showing = {false};
        eyeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showing[0] = !showing[0];
                password.setInputType(InputType.TYPE_CLASS_TEXT |
                        (showing[0] ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
                password.setSelection(password.getText().length());
                eyeBtn.removeAllViews();
                eyeIcon[0] = new IconView(MainActivity.this,
                        showing[0] ? IconView.EYE_OFF : IconView.EYE, cPrimaryDark);
                eyeBtn.addView(eyeIcon[0], new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            }
        });

        final TextView error = text("", 14, cRed, true);
        error.setPadding(dp(2), dp(12), 0, 0);
        card.addView(error);

        Button signIn = primaryButton("Sign In");
        card.addView(signIn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 18, 0, 0));
        signIn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String id = username.getText().toString().trim();
                final String pass = password.getText().toString();
                if (id.isEmpty() || pass.isEmpty()) {
                    error.setText("Enter username and password.");
                    return;
                }
                error.setText("");
                setLoading(true, "Signing in...");
                JSONObject body = new JSONObject();
                try {
                    body.put("identifier", id);
                    body.put("password", pass);
                } catch (Exception ignored) { }
                api("POST", "/api/auth/login", body, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        setLoading(false, "");
                        JSONObject u = json.optJSONObject("user");
                        if (u == null || !"admin".equals(u.optString("role"))) {
                            error.setText("This account is not an admin account.");
                            return;
                        }
                        token = json.optString("token", "");
                        user = u;
                        prefs.edit().putString("token", token).putString("user", u.toString()).apply();
                        toast("Welcome, " + displayName() + ".");
                        showMain("dashboard");
                        refreshAll(true);
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        error.setText(message);
                    }
                });
            }
        });
        page.addView(card);
        scroll.addView(page);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private boolean isDeveloper() {
        return user != null && user.optBoolean("is_developer", false);
    }

    private String displayName() {
        if (isDeveloper()) return "A1 Decoration";
        return user != null ? user.optString("name", "Admin") : "Admin";
    }

    private String accountType() {
        if (isDeveloper()) return "Owner";
        return user != null ? user.optString("account_type", "Shop Admin") : "Shop Admin";
    }

    // ================= main shell =================
    private LinearLayout contentBox;

    private void showMain(String tab) {
        inEditor = false;
        currentTab = tab;
        root.removeAllViews();
        LinearLayout shell = column();
        shell.setBackgroundColor(cBg);

        // header
        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        ImageView logo = new ImageView(this);
        try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        header.addView(logo, lp(dp(46), dp(46)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text("A1 Decoration", 19, cText, true));
        titles.addView(text("Admin Panel", 13, cMuted, false));
        LinearLayout.LayoutParams tp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1;
        header.addView(titles, tp);
        Button refresh = softButton("Refresh");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshAll(true); }
        });
        header.addView(refresh, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        contentBox = column();
        contentBox.setPadding(dp(16), dp(6), dp(16), dp(24));
        scroll.addView(contentBox);
        LinearLayout.LayoutParams sp = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        sp.weight = 1;
        shell.addView(scroll, sp);

        shell.addView(bottomNav(), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        renderTab();
    }

    private View bottomNav() {
        LinearLayout nav = row();
        nav.setBackground(rounded(cCard, 0));
        nav.setPadding(dp(6), dp(8), dp(6), dp(10));
        String[][] tabs = {
                {"dashboard", "Dashboard"}, {"folders", "Folders"}, {"products", "Products"},
                {"customers", "Customers"}, {"settings", "Settings"}};
        int[] icons = {IconView.DASHBOARD, IconView.FOLDER, IconView.BOX, IconView.USERS, IconView.GEAR};
        for (int i = 0; i < tabs.length; i++) {
            final String tab = tabs[i][0];
            boolean active = tab.equals(currentTab) || (tab.equals("products") && categoryFilter != null && currentTab.equals("products"));
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(7), dp(4), dp(7));
            if (active) item.setBackground(rounded(cPrimary, 18));
            IconView icon = new IconView(this, icons[i], active ? Color.WHITE : cMuted);
            item.addView(icon, lp(dp(24), dp(24)));
            TextView labelView = text(tabs[i][1], 11, active ? Color.WHITE : cMuted, true);
            labelView.setGravity(Gravity.CENTER);
            item.addView(labelView, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 3, 0, 0));
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1;
            p.setMargins(dp(2), 0, dp(2), 0);
            item.setLayoutParams(p);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    categoryFilter = null;
                    showMain(tab);
                    refreshAll(false);
                }
            });
            nav.addView(item);
        }
        return nav;
    }

    private void renderTab() {
        if (contentBox == null) return;
        contentBox.removeAllViews();
        if ("dashboard".equals(currentTab)) renderDashboard();
        else if ("folders".equals(currentTab)) renderFolders();
        else if ("products".equals(currentTab)) renderProducts();
        else if ("customers".equals(currentTab)) renderCustomers();
        else renderSettings();
    }

    private TextView heading(String s) {
        TextView t = text(s, 26, cText, true);
        t.setPadding(0, dp(8), 0, dp(4));
        return t;
    }

    private TextView subHeading(String s) {
        TextView t = text(s, 14, cMuted, false);
        t.setPadding(0, 0, 0, dp(14));
        return t;
    }

    private View emptyCard(String message) {
        LinearLayout card = column();
        card.setBackground(cardBg());
        card.setPadding(dp(20), dp(26), dp(20), dp(26));
        TextView t = text(message, 15, cMuted, false);
        t.setGravity(Gravity.CENTER);
        card.addView(t);
        return card;
    }

    // ================= data refresh =================
    private void refreshAll(final boolean showSpinner) {
        if (showSpinner) setLoading(true, "Loading store data...");
        final int[] pending = {4};
        final boolean[] failed = {false};
        ApiCallback done = new ApiCallback() {
            @Override public void onOk(JSONObject json) { finish(); }
            @Override public void onError(String message, int code) {
                if (code == 401) { sessionExpired(); return; }
                if (!failed[0]) { failed[0] = true; toast(message); }
                finish();
            }
            private void finish() {
                pending[0]--;
                if (pending[0] <= 0) {
                    setLoading(false, "");
                    if (!inEditor) renderTab();
                }
            }
        };
        api("GET", "/api/admin/stats", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                stats = json.optJSONObject("stats");
                JSONObject admin = json.optJSONObject("admin");
                if (admin != null) {
                    user = admin;
                    prefs.edit().putString("user", admin.toString()).apply();
                }
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
        api("GET", "/api/admin/products", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                products.clear();
                JSONArray arr = json.optJSONArray("products");
                if (arr != null) for (int i = 0; i < arr.length(); i++) products.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
        api("GET", "/api/categories", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                categories.clear();
                JSONArray arr = json.optJSONArray("categories");
                if (arr != null) for (int i = 0; i < arr.length(); i++) categories.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
        api("GET", "/api/admin/customers", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                customers.clear();
                JSONArray arr = json.optJSONArray("customers");
                if (arr != null) for (int i = 0; i < arr.length(); i++) customers.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
    }

    private void sessionExpired() {
        setLoading(false, "");
        token = "";
        user = null;
        prefs.edit().remove("token").remove("user").apply();
        toast("Session expired. Please sign in again.");
        showLogin();
    }

    // ================= dashboard =================
    private void renderDashboard() {
        contentBox.addView(heading("Store Dashboard"));
        contentBox.addView(subHeading("Welcome back, " + displayName() + ". Here is your store at a glance."));

        int total = stats != null ? stats.optInt("total_products", products.size()) : products.size();
        int active = stats != null ? stats.optInt("active_products", 0) : 0;
        int outStock = stats != null ? stats.optInt("out_of_stock", 0) : 0;
        int cust = stats != null ? stats.optInt("customers", customers.size()) : customers.size();

        LinearLayout row1 = row();
        row1.addView(statCard("Total Products", String.valueOf(total)), weightedCard(0, 0, 8, 0));
        row1.addView(statCard("Live Products", String.valueOf(active)), weightedCard(0, 0, 0, 0));
        contentBox.addView(row1, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row2 = row();
        row2.addView(statCard("Categories", String.valueOf(categories.size())), weightedCard(0, 12, 8, 0));
        row2.addView(statCard("Customers", String.valueOf(cust)), weightedCard(0, 12, 0, 0));
        contentBox.addView(row2, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int decorationCount = stats != null ? stats.optInt("decoration_products", 0) : 0;
        int productCount = stats != null ? stats.optInt("product_items", total - decorationCount) : total - decorationCount;
        LinearLayout row3 = row();
        row3.addView(statCard("Products Section", String.valueOf(productCount)), weightedCard(0, 12, 8, 0));
        row3.addView(statCard("Decoration Items", String.valueOf(decorationCount)), weightedCard(0, 12, 0, 0));
        contentBox.addView(row3, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (outStock > 0) {
            LinearLayout warn = column();
            warn.setBackground(rounded(dark ? Color.parseColor("#4A2439") : Color.parseColor("#FFF1E5"), 18));
            warn.setPadding(dp(16), dp(13), dp(16), dp(13));
            warn.addView(text(outStock + " product(s) are out of stock.", 14,
                    dark ? Color.parseColor("#FFC9A3") : Color.parseColor("#9A4A00"), true));
            contentBox.addView(warn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        }

        Button add = primaryButton("+  Add New Product");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditor(null); }
        });
        contentBox.addView(add, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));

        contentBox.addView(heading("Recent Products"));
        if (products.isEmpty()) {
            contentBox.addView(emptyCard("No products yet. Tap Refresh or add your first product."));
            return;
        }
        int shown = 0;
        for (JSONObject p : products) {
            if (shown >= 6) break;
            contentBox.addView(productRow(p), lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
            shown++;
        }
    }

    private LinearLayout.LayoutParams weightedCard(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private View statCard(String labelText, String value) {
        LinearLayout card = column();
        card.setBackground(cardBg());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(text(value, 28, cPrimaryDark == cText ? cText : (dark ? Color.parseColor("#FF9CCB") : cPrimaryDark), true));
        card.addView(text(labelText, 13, cMuted, true));
        return card;
    }

    // ================= folders =================
    private void renderFolders() {
        contentBox.addView(heading("Category Folders"));
        contentBox.addView(subHeading("Tap a folder to manage only the products inside it."));
        if (categories.isEmpty()) {
            contentBox.addView(emptyCard("No categories loaded yet. Tap Refresh."));
            return;
        }
        LinearLayout gridRow = null;
        for (int i = 0; i < categories.size(); i++) {
            if (i % 2 == 0) {
                gridRow = row();
                gridRow.setGravity(Gravity.TOP);
                contentBox.addView(gridRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
            }
            final JSONObject cat = categories.get(i);
            LinearLayout card = column();
            card.setBackground(cardBg());
            card.setPadding(dp(10), dp(10), dp(10), dp(14));
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            loadImage(img, cat.optString("image_data", ""));
            card.addView(img, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
            TextView name = text(cat.optString("name", "Category"), 16, cText, true);
            name.setPadding(dp(4), dp(10), dp(4), 0);
            name.setMaxLines(2);
            card.addView(name);
            TextView count = text(cat.optInt("product_count", 0) + " items", 13, cPrimaryDark == cText ? cMuted : (dark ? Color.parseColor("#FF9CCB") : cPrimaryDark), true);
            count.setPadding(dp(4), dp(3), dp(4), 0);
            card.addView(count);
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    categoryFilter = cat.optString("name", "");
                    showMain("products");
                }
            });
            gridRow.addView(card, weightedCard(i % 2 == 0 ? 0 : 6, 0, i % 2 == 0 ? 6 : 0, 0));
        }
        if (categories.size() % 2 == 1 && gridRow != null) {
            View spacer = new View(this);
            gridRow.addView(spacer, weightedCard(6, 0, 0, 0));
        }
    }

    // ================= products =================
    private void renderProducts() {
        if (categoryFilter != null) {
            Button back = softButton("<  All Folders");
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    categoryFilter = null;
                    showMain("folders");
                }
            });
            contentBox.addView(back, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
            contentBox.addView(heading(categoryFilter));
            contentBox.addView(subHeading("Products inside this category folder."));
        } else {
            contentBox.addView(heading("Products"));
            contentBox.addView(subHeading(products.size() + " products in your store. Tap any product to edit it."));
        }

        final EditText search = input("Search products or Order ID", InputType.TYPE_CLASS_TEXT);
        search.setText(productSearch);
        search.setSelection(productSearch.length());
        contentBox.addView(search, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));

        final LinearLayout sectionChips = row();
        final String[][] sectionOptions = {{"all", "All"}, {"product", "Products"}, {"decoration", "Decoration"}};
        final Button[] chipButtons = new Button[sectionOptions.length];
        for (int i = 0; i < sectionOptions.length; i++) {
            final String value = sectionOptions[i][0];
            final Button chip = softButton(sectionOptions[i][1]);
            chip.setTextSize(14);
            styleChoiceButton(chip, value.equals(sectionFilter));
            chipButtons[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sectionFilter = value;
                    showMain("products");
                }
            });
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1;
            cp.setMargins(dp(i == 0 ? 0 : 4), 0, dp(i == sectionOptions.length - 1 ? 0 : 4), 0);
            sectionChips.addView(chip, cp);
        }
        contentBox.addView(sectionChips, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));

        Button add = primaryButton("+  Add New Product");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditor(null); }
        });
        contentBox.addView(add, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        final LinearLayout listBox = column();
        contentBox.addView(listBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fillProductList(listBox);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                productSearch = s.toString();
                fillProductList(listBox);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void fillProductList(LinearLayout listBox) {
        listBox.removeAllViews();
        String q = productSearch.trim().toLowerCase();
        int shown = 0;
        for (JSONObject p : products) {
            if (categoryFilter != null && !categoryFilter.equals(p.optString("category", ""))) continue;
            if (!"all".equals(sectionFilter)
                    && !sectionFilter.equals(p.optString("section", "product"))) continue;
            if (!q.isEmpty()) {
                String hay = (p.optString("name", "") + " " + p.optString("category", "") + " " + p.optString("sku", "")).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            listBox.addView(productRow(p), lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
            shown++;
        }
        if (shown == 0) listBox.addView(emptyCard("No products found."));
    }

    private View productRow(final JSONObject p) {
        LinearLayout card = row();
        card.setBackground(cardBg());
        card.setPadding(dp(10), dp(10), dp(14), dp(10));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        loadImage(img, p.optString("image_data", ""));
        card.addView(img, lp(dp(72), dp(72)));

        LinearLayout info = column();
        info.setPadding(dp(12), 0, 0, 0);
        TextView name = text(p.optString("name", "Product"), 16, cText, true);
        name.setMaxLines(2);
        info.addView(name);
        String sku = p.optString("sku", "");
        info.addView(text(p.optString("category", "") + (sku.isEmpty() ? "" : "  -  Order ID: " + sku), 12, cMuted, false));
        LinearLayout priceRow = row();
        priceRow.setPadding(0, dp(4), 0, 0);
        priceRow.addView(text(money(p.optInt("price", 0)), 16,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true));
        int mrp = p.optInt("mrp", 0);
        if (mrp > p.optInt("price", 0)) {
            TextView mrpView = text("  " + money(mrp), 13, cMuted, false);
            mrpView.setPaintFlags(mrpView.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            priceRow.addView(mrpView);
        }
        info.addView(priceRow);
        boolean active = "active".equals(p.optString("status", "active"));
        int stock = p.optInt("stock", 0);
        info.addView(text((active ? "Active" : "Inactive") + "  -  Stock: " + stock, 12,
                active ? cGreen : cRed, true));
        boolean isDecoration = "decoration".equals(p.optString("section", "product"));
        TextView sectionBadge = text(isDecoration ? "Decoration" : "Product", 11,
                isDecoration ? Color.WHITE : cPrimaryDark, true);
        sectionBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        sectionBadge.setBackground(rounded(isDecoration ? cPrimaryDark : cSoft, 999));
        LinearLayout badgeRow = row();
        badgeRow.setPadding(0, dp(5), 0, 0);
        badgeRow.addView(sectionBadge, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        info.addView(badgeRow);
        LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.weight = 1;
        card.addView(info, ip);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditor(p); }
        });
        return card;
    }

    // ================= customers =================
    private void renderCustomers() {
        contentBox.addView(heading("Customers"));
        contentBox.addView(subHeading(customers.size() + " registered customers."));
        if (customers.isEmpty()) {
            contentBox.addView(emptyCard("No customers yet."));
            return;
        }
        for (final JSONObject c : customers) {
            LinearLayout card = row();
            card.setBackground(cardBg());
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            TextView avatar = text(initials(c.optString("name", "")), 17, Color.WHITE, true);
            avatar.setGravity(Gravity.CENTER);
            GradientDrawable av = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{cPrimary, cPrimaryDark});
            av.setShape(GradientDrawable.OVAL);
            avatar.setBackground(av);
            card.addView(avatar, lp(dp(50), dp(50)));
            LinearLayout info = column();
            info.setPadding(dp(12), 0, 0, 0);
            info.addView(text(c.optString("name", "Customer"), 16, cText, true));
            info.addView(text(c.optString("mobile", ""), 13, cMuted, false));
            String created = c.optString("created_at", "");
            if (created.length() >= 10) info.addView(text("Joined " + created.substring(0, 10), 12, cMuted, false));
            LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.weight = 1;
            card.addView(info, ip);
            Button wa = softButton("WhatsApp");
            wa.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String mobile = c.optString("mobile", "").replaceAll("[^0-9]", "");
                    if (mobile.length() == 10) mobile = "91" + mobile;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + mobile)));
                    } catch (Exception e) {
                        toast("WhatsApp is not available on this phone.");
                    }
                }
            });
            card.addView(wa, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            contentBox.addView(card, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
        }
    }

    // ================= settings =================
    private void renderSettings() {
        contentBox.addView(heading("Settings"));
        contentBox.addView(subHeading("Account and app preferences."));

        LinearLayout account = column();
        account.setBackground(cardBg());
        account.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout head = row();
        TextView avatar = text(initials(displayName()), 19, Color.WHITE, true);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable av = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{cPrimary, cPrimaryDark});
        av.setShape(GradientDrawable.OVAL);
        avatar.setBackground(av);
        head.addView(avatar, lp(dp(56), dp(56)));
        LinearLayout info = column();
        info.setPadding(dp(14), 0, 0, 0);
        info.addView(text(displayName(), 19, cText, true));
        info.addView(text(accountType() + " Account", 13, cMuted, false));
        head.addView(info);
        account.addView(head);
        account.addView(detailRow("Account Type", accountType()));
        account.addView(detailRow("Store", "A1 Decoration"));
        account.addView(detailRow("Live Website", "a1-decoration.pages.dev"));
        account.addView(detailRow("Access", isDeveloper() ? "Owner Access" : "Shop Admin Access"));
        contentBox.addView(account, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        LinearLayout appCard = column();
        appCard.setBackground(cardBg());
        appCard.setPadding(dp(18), dp(8), dp(18), dp(16));
        appCard.addView(label("App Settings"));
        LinearLayout darkRow = row();
        LinearLayout darkInfo = column();
        darkInfo.addView(text("Dark Mode", 16, cText, true));
        darkInfo.addView(text("Easy on the eyes at night", 13, cMuted, false));
        LinearLayout.LayoutParams dip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        dip.weight = 1;
        darkRow.addView(darkInfo, dip);
        Switch darkSwitch = new Switch(this);
        darkSwitch.setChecked(dark);
        darkSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton button, boolean isChecked) {
                dark = isChecked;
                prefs.edit().putBoolean("dark", dark).apply();
                palette();
                showMain("settings");
            }
        });
        darkRow.addView(darkSwitch, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        appCard.addView(darkRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));

        Button openStore = softButton("Open Live Store");
        openStore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://a1-decoration.pages.dev/"))); }
                catch (Exception e) { toast("Could not open the store."); }
            }
        });
        appCard.addView(openStore, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
        Button refresh = softButton("Refresh Data");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshAll(true); }
        });
        appCard.addView(refresh, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        contentBox.addView(appCard, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        Button signOut = primaryButton("Sign Out");
        signOut.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmSignOut(); }
        });
        contentBox.addView(signOut, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView version = text("A1 Decoration Admin v3.0 (Native)", 12, cMuted, false);
        version.setGravity(Gravity.CENTER);
        contentBox.addView(version, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
    }

    private View detailRow(String key, String value) {
        LinearLayout r = row();
        r.setPadding(0, dp(12), 0, dp(2));
        TextView k = text(key, 14, cMuted, false);
        LinearLayout.LayoutParams kp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        kp.weight = 1;
        r.addView(k, kp);
        r.addView(text(value, 14, cText, true));
        return r;
    }

    private void confirmSignOut() {
        new AlertDialog.Builder(this)
                .setTitle("Sign out?")
                .setMessage("Are you sure you want to sign out of the admin panel?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign Out", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        api("POST", "/api/auth/logout", new JSONObject(), new ApiCallback() {
                            @Override public void onOk(JSONObject json) { finishSignOut(); }
                            @Override public void onError(String m, int c) { finishSignOut(); }
                        });
                    }
                })
                .show();
    }

    private void finishSignOut() {
        token = "";
        user = null;
        products.clear();
        customers.clear();
        categories.clear();
        stats = null;
        categoryFilter = null;
        prefs.edit().remove("token").remove("user").apply();
        toast("Signed out.");
        showLogin();
    }

    // ================= product editor =================
    private void showEditor(final JSONObject product) {
        inEditor = true;
        editingProduct = product;
        editorImageData = product != null ? product.optString("image_data", "") : "";
        root.removeAllViews();
        LinearLayout shell = column();
        shell.setBackgroundColor(cBg);

        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        Button back = softButton("<  Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMain("products"); }
        });
        header.addView(back, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = text(product == null ? "Add Product" : "Edit Product", 21, cText, true);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        shell.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = column();
        page.setPadding(dp(16), dp(6), dp(16), dp(28));

        editorPreview = new ImageView(this);
        editorPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        editorPreview.setBackground(rounded(cSoft, 20));
        loadImage(editorPreview, editorImageData);
        page.addView(editorPreview, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
        Button pick = softButton(editorImageData.isEmpty() ? "Choose Product Photo" : "Change Product Photo");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("image/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                try { startActivityForResult(Intent.createChooser(intent, "Choose product photo"), REQ_PICK_PHOTO); }
                catch (Exception e) { toast("No gallery app found on this phone."); }
            }
        });
        page.addView(pick, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));

        page.addView(label("Product Name"));
        final EditText name = input("Product name", InputType.TYPE_CLASS_TEXT);
        name.setSingleLine(false);
        if (product != null) name.setText(product.optString("name", ""));
        page.addView(name, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        page.addView(label("Category"));
        final EditText category = input("Category name", InputType.TYPE_CLASS_TEXT);
        if (product != null) category.setText(product.optString("category", ""));
        else if (categoryFilter != null) category.setText(categoryFilter);
        page.addView(category, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!categories.isEmpty()) {
            ScrollView chipScroll = new ScrollView(this);
            chipScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = row();
            chips.setPadding(0, dp(10), 0, 0);
            for (JSONObject cat : categories) {
                final String catName = cat.optString("name", "");
                Button chip = softButton(catName);
                chip.setTextSize(12);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { category.setText(catName); }
                });
                chips.addView(chip, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 8, 0));
            }
            // horizontal scroll container
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.addView(chips);
            page.addView(hsv, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        editorSection = product != null && "decoration".equals(product.optString("section", "product"))
                ? "decoration" : "product";
        page.addView(label("Section - where should this item appear?"));
        LinearLayout sectionRow = row();
        final Button productChoice = softButton("Product");
        final Button decorationChoice = softButton("Decoration");
        productChoice.setTextSize(16);
        decorationChoice.setTextSize(16);
        styleChoiceButton(productChoice, "product".equals(editorSection));
        styleChoiceButton(decorationChoice, "decoration".equals(editorSection));
        productChoice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editorSection = "product";
                styleChoiceButton(productChoice, true);
                styleChoiceButton(decorationChoice, false);
            }
        });
        decorationChoice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editorSection = "decoration";
                styleChoiceButton(productChoice, false);
                styleChoiceButton(decorationChoice, true);
            }
        });
        sectionRow.addView(productChoice, weightedCard(0, 0, 6, 0));
        sectionRow.addView(decorationChoice, weightedCard(6, 0, 0, 0));
        page.addView(sectionRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));
        page.addView(text("Product = bags, stationery and catalogue items. Decoration = decor items and setups.", 12, cMuted, false));

        LinearLayout priceRow = row();
        priceRow.setGravity(Gravity.TOP);
        LinearLayout priceCol = column();
        priceCol.addView(label("Selling Price"));
        final EditText price = input("0", InputType.TYPE_CLASS_NUMBER);
        if (product != null) price.setText(String.valueOf(product.optInt("price", 0)));
        priceCol.addView(price, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        priceRow.addView(priceCol, weightedCard(0, 0, 8, 0));
        LinearLayout mrpCol = column();
        mrpCol.addView(label("MRP"));
        final EditText mrp = input("0", InputType.TYPE_CLASS_NUMBER);
        if (product != null) mrp.setText(String.valueOf(product.optInt("mrp", 0)));
        mrpCol.addView(mrp, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        priceRow.addView(mrpCol, weightedCard(0, 0, 0, 0));
        page.addView(priceRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        page.addView(label("Stock"));
        final EditText stock = input("0", InputType.TYPE_CLASS_NUMBER);
        if (product != null) stock.setText(String.valueOf(product.optInt("stock", 0)));
        page.addView(stock, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout statusRow = row();
        statusRow.setPadding(0, dp(16), 0, 0);
        LinearLayout statusInfo = column();
        statusInfo.addView(text("Product is Live", 16, cText, true));
        statusInfo.addView(text("Turn off to hide it from the store", 13, cMuted, false));
        LinearLayout.LayoutParams sip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        sip.weight = 1;
        statusRow.addView(statusInfo, sip);
        final Switch statusSwitch = new Switch(this);
        statusSwitch.setChecked(product == null || "active".equals(product.optString("status", "active")));
        statusRow.addView(statusSwitch, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(statusRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        page.addView(label("Description"));
        final EditText description = input("Product description", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        description.setSingleLine(false);
        description.setMinLines(3);
        description.setGravity(Gravity.TOP);
        if (product != null) description.setText(product.optString("description", ""));
        page.addView(description, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button save = primaryButton(product == null ? "Add Product" : "Save Changes");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim();
                String cat = category.getText().toString().trim();
                if (n.length() < 2) { toast("Product name is required."); return; }
                if (cat.isEmpty()) { toast("Category is required."); return; }
                JSONObject body = new JSONObject();
                try {
                    body.put("name", n);
                    body.put("category", cat);
                    body.put("price", parseInt(price.getText().toString()));
                    body.put("mrp", parseInt(mrp.getText().toString()));
                    body.put("stock", parseInt(stock.getText().toString()));
                    body.put("status", statusSwitch.isChecked() ? "active" : "inactive");
                    body.put("section", editorSection);
                    body.put("description", description.getText().toString().trim());
                    body.put("image_data", editorImageData);
                } catch (Exception ignored) { }
                setLoading(true, "Saving product...");
                String method = product == null ? "POST" : "PUT";
                String path = product == null ? "/api/admin/products"
                        : "/api/admin/products/" + product.optInt("id", 0);
                api(method, path, body, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        setLoading(false, "");
                        toast(product == null ? "Product added." : "Product saved.");
                        showMain("products");
                        refreshAll(false);
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        if (code == 401) sessionExpired(); else toast(message);
                    }
                });
            }
        });
        page.addView(save, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 22, 0, 0));

        if (product != null) {
            Button delete = softButton("Delete Product");
            delete.setTextColor(cRed);
            delete.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Delete product?")
                            .setMessage("Are you sure you want to delete \"" + product.optString("name", "this product") + "\"? This cannot be undone.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                                @Override public void onClick(android.content.DialogInterface dialog, int which) {
                                    setLoading(true, "Deleting product...");
                                    api("DELETE", "/api/admin/products/" + product.optInt("id", 0), null, new ApiCallback() {
                                        @Override public void onOk(JSONObject json) {
                                            setLoading(false, "");
                                            toast("Product deleted.");
                                            showMain("products");
                                            refreshAll(false);
                                        }
                                        @Override public void onError(String message, int code) {
                                            setLoading(false, "");
                                            if (code == 401) sessionExpired(); else toast(message);
                                        }
                                    });
                                }
                            })
                            .show();
                }
            });
            page.addView(delete, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        }

        scroll.addView(page);
        LinearLayout.LayoutParams sp = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        sp.weight = 1;
        shell.addView(scroll, sp);
        root.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private int parseInt(String s) {
        try { return Math.max(0, Integer.parseInt(s.trim())); }
        catch (Exception e) { return 0; }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_PHOTO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        setLoading(true, "Preparing photo...");
        io.execute(new Runnable() {
            @Override public void run() {
                String dataUri = null;
                String error = null;
                try {
                    InputStream is = getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    is.close();
                    Bitmap bmp = decodeSampled(bos.toByteArray(), 1000);
                    if (bmp == null) throw new Exception("decode");
                    int maxDim = 900;
                    if (Math.max(bmp.getWidth(), bmp.getHeight()) > maxDim) {
                        float scale = (float) maxDim / Math.max(bmp.getWidth(), bmp.getHeight());
                        bmp = Bitmap.createScaledBitmap(bmp,
                                Math.round(bmp.getWidth() * scale),
                                Math.round(bmp.getHeight() * scale), true);
                    }
                    int quality = 82;
                    byte[] jpeg;
                    do {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
                        jpeg = out.toByteArray();
                        quality -= 12;
                    } while (jpeg.length > 430000 && quality >= 34);
                    dataUri = "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP);
                } catch (Exception e) {
                    error = "Could not read that photo. Please choose another one.";
                }
                final String result = dataUri;
                final String err = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        setLoading(false, "");
                        if (result != null) {
                            editorImageData = result;
                            if (editorPreview != null) loadImage(editorPreview, result);
                            toast("Photo added.");
                        } else {
                            toast(err);
                        }
                    }
                });
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (inEditor) {
            showMain("products");
        } else if (categoryFilter != null && "products".equals(currentTab)) {
            categoryFilter = null;
            showMain("folders");
        } else {
            super.onBackPressed();
        }
    }
}
