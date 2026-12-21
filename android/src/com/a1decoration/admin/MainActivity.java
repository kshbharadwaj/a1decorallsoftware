package com.a1decoration.admin;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.provider.Settings;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.ref.WeakReference;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Locale;
import java.util.TimeZone;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A1 Gifts & Decor v4.2 - fully native Android app.
 * Native screens + Canvas-drawn icons; the product editor can open the
 * live web admin in a WebView (same as laptop EXE) so 100 MB video
 * auto-compression works identically on every device.
 * talking to the Cloudflare Worker API over HttpURLConnection.
 * Premium animated UI: splash, sliding transitions, animated nav pill,
 * staggered cards, shimmer loading, counters, success checkmark.
 */
public class MainActivity extends Activity {

    private static final String API_BASE = "https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev";
    private static final String IMAGE_BASE = "https://aonegiftsanddecor.pages.dev";
    private static final int REQ_PICK_PHOTO = 41;
    private static final int REQ_WEB_FILE = 42;
    // Embedded app version: keep in sync with AndroidManifest.xml.
    private static final String APP_VERSION = "8.2";
    private static final int APP_VERSION_CODE = 82;
    // The GitHub release tag stays "v4.0"; the release NAME carries the
    // real version, e.g. "A1 Gifts & Decor v5.8".
    private static final String UPDATE_API_URL =
            "https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0";
    private static final String UPDATE_ASSET_NAME = "A1-Decoration-Admin.apk";
    private static final String UPDATE_PROVIDER_AUTHORITY =
            "com.a1decoration.admin.fileprovider";

    private boolean updateCheckStarted = false;
    private boolean updateChecking = false;
    private volatile boolean updateDownloading = false;
    private volatile boolean updateDownloadCancelled = false;
    private boolean awaitingInstallPermission = false;
    private String updateStatus = "Tap Check for Updates to see if a newer version is available.";
    private TextView updateStatusView;
    private FrameLayout updateProgressOverlay;
    private ProgressBar updateProgressBar;
    private TextView updateProgressText;
    private File pendingInstallFile;
    private String pendingInstallVersion;

    private boolean dark;
    private int cPrimary, cPrimaryDark, cAccent, cBg, cCard, cText, cMuted, cBorder, cSoft, cGreen, cRed, cAmber;

    private void palette() {
        cPrimary = Color.parseColor("#E0218A");
        cPrimaryDark = Color.parseColor("#B8126E");
        cAccent = Color.parseColor("#FF5FA8");
        cGreen = Color.parseColor("#12A150");
        cRed = Color.parseColor("#D92D20");
        cAmber = Color.parseColor("#E8820C");
        if (dark) {
            cBg = Color.parseColor("#200A18");
            cCard = Color.parseColor("#331426");
            cText = Color.parseColor("#FFF3F9");
            cMuted = Color.parseColor("#D8A9C4");
            cBorder = Color.parseColor("#5C2A47");
            cSoft = Color.parseColor("#3A1D2E");
        } else {
            cBg = Color.parseColor("#FFF0F7");
            cCard = Color.WHITE;
            cText = Color.parseColor("#2B1220");
            cMuted = Color.parseColor("#8A5A72");
            cBorder = Color.parseColor("#F8C8DE");
            cSoft = Color.parseColor("#FFE0EE");
        }
    }

    private SharedPreferences prefs;
    private String token = "";
    private JSONObject user;
    private final List<JSONObject> products = new ArrayList<>();
    private final List<JSONObject> categories = new ArrayList<>();
    private final List<JSONObject> customers = new ArrayList<>();
    private final List<JSONObject> monthlyLogins = new ArrayList<>();
    private final List<JSONObject> orders = new ArrayList<>();
    private String monthlyLoginPeriod = "this"; // this | previous
    private JSONObject stats;
    private String currentTab = "dashboard";
    // Single-entrance guard: one entrance animation per genuine screen
    // instance. Re-renders (data refresh, search, chips, pull-refresh)
    // update content only and never replay entrance motion.
    private int screenInstanceSeq = 0;
    private int entrancePlayedToken = -1;
    private int pendingEntranceToken = -1;
    private boolean entranceMotionArmed = false;
    private boolean shellEntranceArmed = false;
    private int lastTabIndex = 0;
    private int prevTabIndex = 0;
    private ValueAnimator navPillAnimator;
    private String categoryFilter = null;
    private String productSearch = "";
    private String customerSearch = "";
    private String orderSearch = "";
    private final Set<String> expandedOrders = new HashSet<>();
    private String sectionFilter = "all";
    private String stockFilter = null; // null | "low" | "out"
    private String sortMode = "newest";
    private String editorSection = "product";
    private String editorFolder = "";
    private String editorFolderSection = "product";
    private Button editorFolderButton;
    private boolean inEditor = false;
    private boolean inMainShell = false;
    private View backOverlay = null;
    private long lastDashboardBackAt = 0;
    private JSONObject editingProduct;
    private String editorImageData = "";
    private JSONArray editorMedia = new JSONArray();
    private TextView editorMediaInfo;
    private EditText editorNameInput, editorOrderIdInput, editorDescInput;
    private boolean monthlyPageOpen = false;
    private WebView webEditor;
    private boolean inWebEditor = false;
    private ValueCallback<Uri[]> webFileCallback;
    private boolean changePasswordOpen = false;
    private ImageView editorPreview;
    private FrameLayout root;
    private FrameLayout loadingOverlay;
    private LinearLayout contentBox;
    private ScrollView mainScroll;
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    // Product photos get their OWN pool: the product list enqueues ~153
    // images at once, which used to flood the shared 4-thread API pool
    // (starving API calls and delaying every photo behind duplicates
    // queued by each re-render / search keystroke).
    private final ExecutorService imageIo = Executors.newFixedThreadPool(6);
    private final Handler main = new Handler(Looper.getMainLooper());
    // Thread-safe LRU (was a plain HashMap mutated by 4 io threads while
    // the main thread read it: lost entries / bucket corruption races).
    private final Map<String, Bitmap> imageCache = Collections.synchronizedMap(
            new LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > 240;
                }
            });
    // In-flight de-duplication: key -> views waiting for that image.
    // Guarded by synchronized (imageInFlight).
    private final Map<String, List<WeakReference<ImageView>>> imageInFlight = new HashMap<>();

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
        root.setBackgroundColor(cBg);
        setContentView(root);
        showSplash();
        // One silent background update check per app start. Delayed just
        // past the splash so an "update available" dialog is not wiped
        // away by the splash -> login/dashboard transition.
        if (!updateCheckStarted) {
            updateCheckStarted = true;
            main.postDelayed(new Runnable() {
                @Override public void run() { checkForUpdates(false); }
            }, 3000);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false;
            if (canInstallPackages() && pendingInstallFile != null
                    && pendingInstallFile.exists()) {
                launchInstaller(pendingInstallFile, pendingInstallVersion);
            } else if (pendingInstallFile != null && pendingInstallFile.exists()) {
                setUpdateStatus("Install permission was not allowed. The update is "
                        + "downloaded - tap Install Downloaded Update in Settings to try again.");
                toast("Install permission not allowed yet.");
            }
        }
    }

    // ================= animation helpers =================
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Fade + rise entrance with soft overshoot. */
    private void enter(final View v, long delay) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(26));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private void popIn(final View v) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setScaleX(0.82f);
        v.setScaleY(0.82f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(380).setInterpolator(new OvershootInterpolator(1.7f)).start();
    }

    private void stagger(ViewGroup parent, long baseDelay) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            enter(parent.getChildAt(i), baseDelay + Math.min(i, 10) * 55L);
        }
    }

    /** Press scale feedback on any tappable view. */
    private void pressable(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    view.animate().cancel();
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                } else if (e.getAction() == MotionEvent.ACTION_UP
                        || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180)
                            .setInterpolator(new OvershootInterpolator(2.2f)).start();
                }
                return false;
            }
        });
    }

    private void shake(final View v) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationX",
                0, -dp(10), dp(10), -dp(7), dp(7), -dp(3), 0);
        a.setDuration(420);
        a.start();
    }

    private void floatLoop(final View v, float amountDp, long duration) {
        final ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationY", 0, -dp(amountDp), 0);
        a.setDuration(duration);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { if (!a.isStarted()) a.start(); }
            @Override public void onViewDetachedFromWindow(View view) { a.cancel(); view.setTranslationY(0f); }
        });
        a.start();
    }

    private void pulseLoop(final View v) {
        final ObjectAnimator sx = ObjectAnimator.ofFloat(v, "scaleX", 1f, 1.08f, 1f);
        final ObjectAnimator sy = ObjectAnimator.ofFloat(v, "scaleY", 1f, 1.08f, 1f);
        sx.setDuration(900); sy.setDuration(900);
        sx.setRepeatCount(ValueAnimator.INFINITE);
        sy.setRepeatCount(ValueAnimator.INFINITE);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                if (!sx.isStarted()) sx.start();
                if (!sy.isStarted()) sy.start();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                sx.cancel(); sy.cancel(); view.setScaleX(1f); view.setScaleY(1f);
            }
        });
        sx.start(); sy.start();
    }

    private void countUp(final TextView tv, final int target) {
        Object prev = tv.getTag();
        if (prev instanceof ValueAnimator) ((ValueAnimator) prev).cancel();
        if (!entranceMotionArmed || target <= 0) {
            tv.setText(String.valueOf(Math.max(0, target)));
            return;
        }
        ValueAnimator a = ValueAnimator.ofInt(0, target);
        tv.setTag(a);
        a.setDuration(850);
        a.setInterpolator(new DecelerateInterpolator(1.6f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator anim) {
                tv.setText(String.valueOf(anim.getAnimatedValue()));
            }
        });
        a.start();
    }


    private final Map<String, Bitmap> assetCache = new HashMap<>();

    /** Load a bundled premium asset bitmap (sampled, cached). */
    private Bitmap assetBitmap(String path, int sample) {
        String key = path + "@" + sample;
        Bitmap cached = assetCache.get(key);
        if (cached != null) return cached;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = Math.max(1, sample);
            InputStream in = getAssets().open(path);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (bmp != null) assetCache.put(key, bmp);
            return bmp;
        } catch (Exception e) { return null; }
    }

    /** Full-screen premium background image from bundled assets. */
    private ImageView assetBackground(String path) {
        ImageView iv = new ImageView(this);
        iv.setClickable(false);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bmp = assetBitmap(path, 2);
        if (bmp != null) iv.setImageBitmap(bmp);
        // Static background: no Ken-Burns animator, so a data re-render
        // never restarts a drift animation (looked like a second entrance).
        return iv;
    }

    /**
     * LIVE animated pink background (v5.9): a slowly shifting diagonal
     * pink gradient wash + drifting soft glow blobs + falling petals,
     * all Canvas-drawn in ONE view. Light by design: ~30fps throttle
     * (postInvalidateDelayed), pre-allocated paints/path/arrays, stops
     * when detached/hidden, phase seeded from the clock so a re-render
     * continues the motion instead of restarting it. Alpha is kept low
     * so headings stay readable over it; cards on top stay opaque.
     * Full-screen use: (14 petals, 4 blobs, wash). Small cards: fewer.
     */
    private class LivePinkBackgroundView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path petalPath = new Path();
        private final int petalCount;
        private final int blobCount;
        private final boolean wash;
        private final float[] px, py, ps, pv, pr, pa;
        private float phase;
        private long lastDraw;
        private boolean running = true;

        LivePinkBackgroundView() { this(14, 4, true); }

        LivePinkBackgroundView(int petals, int blobs, boolean gradientWash) {
            super(MainActivity.this);
            setClickable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            petalCount = petals;
            blobCount = blobs;
            wash = gradientWash;
            px = new float[petals]; py = new float[petals]; ps = new float[petals];
            pv = new float[petals]; pr = new float[petals]; pa = new float[petals];
            java.util.Random r = new java.util.Random(42);
            float clock = System.currentTimeMillis() / 1000f;
            phase = clock * 0.35f % 100f;
            for (int i = 0; i < petals; i++) {
                px[i] = r.nextFloat();
                ps[i] = 0.55f + r.nextFloat() * 0.9f;
                pv[i] = 0.022f + r.nextFloat() * 0.045f;
                py[i] = (r.nextFloat() + clock * pv[i]) % 1.1f - 0.05f;
                pr[i] = (r.nextFloat() * 360f + clock * 35f) % 360f;
                pa[i] = 0.5f + r.nextFloat() * 0.5f;
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            running = true;
            lastDraw = 0;
            postInvalidateOnAnimation();
        }

        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }

        @Override protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (visibility == VISIBLE && isAttachedToWindow()) {
                running = true;
                lastDraw = 0;
                postInvalidateOnAnimation();
            } else if (visibility != VISIBLE) {
                running = false;
            }
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            long now = System.currentTimeMillis();
            float dt = lastDraw == 0 ? 0.033f
                    : Math.min(0.06f, (now - lastDraw) / 1000f);
            lastDraw = now;
            phase += dt * 0.55f;

            // 1) Animated gradient wash: endpoints drift in a slow Lissajous.
            if (wash) {
                float gx = (float) Math.sin(phase * 0.7f) * w * 0.35f;
                float gy = (float) Math.cos(phase * 0.55f) * h * 0.25f;
                int[] cols = dark
                        ? new int[]{Color.argb(72, 224, 33, 138),
                                Color.argb(26, 58, 15, 42),
                                Color.argb(64, 255, 95, 168)}
                        : new int[]{Color.argb(78, 255, 143, 191),
                                Color.argb(30, 255, 240, 247),
                                Color.argb(70, 255, 182, 217)};
                paint.setShader(new LinearGradient(-gx, -gy, w + gx, h + gy,
                        cols, null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
            }

            // 2) Drifting glow blobs.
            float[][] blobs = {
                    {0.16f, 0.14f, 0.44f}, {0.88f, 0.26f, 0.38f},
                    {0.74f, 0.84f, 0.48f}, {0.10f, 0.90f, 0.36f}};
            int[] blobCols = {Color.argb(dark ? 66 : 88, 255, 95, 168),
                    Color.argb(dark ? 52 : 72, 224, 33, 138),
                    Color.argb(dark ? 58 : 78, 255, 160, 200),
                    Color.argb(dark ? 44 : 62, 184, 18, 110)};
            for (int i = 0; i < Math.min(blobCount, blobs.length); i++) {
                float cx = (blobs[i][0] + 0.055f * (float) Math.sin(phase + i * 1.7f)) * w;
                float cy = (blobs[i][1] + 0.05f * (float) Math.cos(phase * 0.9f + i * 2.1f)) * h;
                float r = blobs[i][2] * Math.max(w, h) * (0.60f + 0.05f * (float) Math.sin(phase * 1.3f + i));
                paint.setShader(new android.graphics.RadialGradient(cx, cy, r,
                        blobCols[i], Color.TRANSPARENT, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, r, paint);
            }
            paint.setShader(null);

            // 3) Falling petals (drawn paths, no bitmap work per frame).
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < petalCount; i++) {
                py[i] += pv[i] * dt;
                px[i] += (float) Math.sin(now / 800f + i * 1.3f) * 0.0007f;
                pr[i] += dt * 42f;
                if (py[i] > 1.06f) { py[i] = -0.06f; px[i] = (float) Math.random(); }
                float size = dp(11) * ps[i];
                paint.setColor(i % 3 == 0
                        ? Color.argb((int) ((dark ? 95 : 135) * pa[i]), 255, 120, 180)
                        : Color.argb((int) ((dark ? 75 : 110) * pa[i]), 255, 170, 205));
                petalPath.reset();
                petalPath.moveTo(0, -size);
                petalPath.cubicTo(size * 0.72f, -size * 0.25f, size * 0.5f, size * 0.62f, 0, size);
                petalPath.cubicTo(-size * 0.5f, size * 0.62f, -size * 0.72f, -size * 0.25f, 0, -size);
                petalPath.close();
                c.save();
                c.translate(px[i] * w, py[i] * h);
                c.rotate(pr[i]);
                c.drawPath(petalPath, paint);
                c.restore();
            }
            // ~30fps: plenty for a background, half the GPU/CPU of 60fps.
            if (running && isAttachedToWindow()) postInvalidateDelayed(33);
        }
    }

    /** Add the live pink background filling a frame (behind later children). */
    private void addLiveBackground(FrameLayout parent) {
        parent.addView(new LivePinkBackgroundView(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Edge-to-edge pink base gradient for full screens (not a card:
     *  intentionally square at the physical screen edges). */
    private GradientDrawable liveBaseGradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.parseColor("#3A0F2A"), cBg, Color.parseColor("#2A0E20")}
                     : new int[]{Color.parseColor("#FFD6EC"), cBg, Color.parseColor("#FFE3F1")});
    }

    /** Animated in-app toast sliding up from the bottom. */
    private void toast(String msg) {
        if (root == null) return;
        View oldToast = root.findViewWithTag("a1_toast");
        if (oldToast != null) root.removeView(oldToast);
        final TextView t = text(msg, 14, Color.WHITE, true);
        t.setTag("a1_toast");
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), dp(13), dp(20), dp(13));
        t.setBackground(gradient(cPrimary, cPrimaryDark, 999));
        elevate(t, 10, 999);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.setMargins(dp(24), 0, dp(24), dp(96));
        root.addView(t, p);
        t.setTranslationY(dp(70)); t.setAlpha(0f); t.setScaleX(0.9f); t.setScaleY(0.9f);
        t.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(380).setInterpolator(new OvershootInterpolator(1.6f)).start();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                t.animate().translationY(dp(50)).alpha(0f).setDuration(300)
                        .withEndAction(new Runnable() {
                            @Override public void run() { root.removeView(t); }
                        }).start();
            }
        }, 2600);
    }

    // ================= view helpers =================
    // Squircle rule (v5.9): NO sharp/square corners anywhere. Every
    // rounded()/gradient() background is forced to at least a 20dp
    // radius (GradientDrawable caps it at half the height, so small
    // chips/badges simply become pills). Full-screen bases use
    // liveBaseGradient() instead, square only at the screen edge.
    private GradientDrawable rounded(int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(Math.max(20f, radiusDp)));
        return d;
    }

    private GradientDrawable gradient(int c1, int c2, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        d.setCornerRadius(dp(Math.max(20f, radiusDp)));
        return d;
    }

    private GradientDrawable cardBg() {
        GradientDrawable d = rounded(cCard, 34);
        d.setStroke(dp(1), cBorder);
        return d;
    }

    /** Squircle clipping: large rounded corners, background image/gradient
     *  children clipped to the rounded shape (no square corners poking out). */
    private void squircleClip(final View v, final float radiusDp) {
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                float r = Math.min(dp(radiusDp),
                        Math.min(view.getWidth(), view.getHeight()) / 2f);
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
        if (v instanceof ViewGroup) {
            ((ViewGroup) v).setClipChildren(true);
            ((ViewGroup) v).setClipToPadding(true);
        }
    }

    private void elevate(View v, float dpVal) { elevate(v, dpVal, 34); }

    private void elevate(View v, float dpVal, float radiusDp) {
        v.setElevation(dp(dpVal));
        squircleClip(v, radiusDp);
    }

    /** Pink squircle switch tint (native rounded thumb/track). */
    private void styleSwitch(Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{Color.WHITE, Color.WHITE}));
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{cPrimary, dark ? Color.parseColor("#5C2A47")
                        : Color.parseColor("#F3B9D6")}));
        squircleClip(sw, 999);
    }

    /** Fully rounded pink progress track (no square default bar). */
    private void styleProgress(ProgressBar bar) {
        GradientDrawable track = rounded(cSoft, 999);
        GradientDrawable fill = gradient(cAccent, cPrimaryDark, 999);
        ClipDrawable clipped = new ClipDrawable(fill, Gravity.START,
                ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(
                new android.graphics.drawable.Drawable[]{track, clipped});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
        squircleClip(bar, 999);
    }

    /** No square scrollbar thumbs over the live background. */
    private void noScrollBars(View scroll) {
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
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

    private LinearLayout.LayoutParams weightedCard(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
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
        b.setBackground(gradient(cAccent, cPrimaryDark, 999));
        squircleClip(b, 999);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setMinHeight(dp(52));
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setStateListAnimator(null);
        pressable(b);
        return b;
    }

    private Button softButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        GradientDrawable d = rounded(cSoft, 999);
        d.setStroke(dp(1), cBorder);
        b.setBackground(d);
        squircleClip(b, 999);
        b.setPadding(dp(16), dp(11), dp(16), dp(11));
        b.setMinHeight(dp(48));
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setStateListAnimator(null);
        pressable(b);
        return b;
    }

    private EditText input(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(cMuted);
        e.setTextColor(cText);
        e.setTextSize(16);
        e.setInputType(inputType);
        GradientDrawable d = rounded(cCard, 26);
        d.setStroke(dp(1), cBorder);
        e.setBackground(d);
        squircleClip(e, 26);
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        e.setSingleLine(true);
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                GradientDrawable bg = rounded(cCard, 26);
                bg.setStroke(dp(hasFocus ? 2 : 1), hasFocus ? cPrimary : cBorder);
                v.setBackground(bg);
                v.animate().cancel();
                v.setScaleX(1f); v.setScaleY(1f);
            }
        });
        return e;
    }

    private void styleChoiceButton(Button b, boolean active) {
        if (active) {
            b.setBackground(gradient(cAccent, cPrimaryDark, 999));
            b.setTextColor(Color.WHITE);
        } else {
            GradientDrawable d = rounded(cSoft, 999);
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

    /** Premium loading overlay: pulsing logo + shimmer bar. */
    private void setLoading(boolean show, String message) {
        if (loadingOverlay != null) {
            final FrameLayout old = loadingOverlay;
            loadingOverlay = null;
            old.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
                @Override public void run() { root.removeView(old); }
            }).start();
        }
        if (!show) return;
        loadingOverlay = new FrameLayout(this);
        loadingOverlay.setBackgroundColor(Color.argb(110, 40, 5, 25));
        loadingOverlay.setClickable(true);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(30), dp(24), dp(30), dp(24));
        ImageView logo = new ImageView(this);
        try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 20);
        box.addView(logo, lp(dp(58), dp(58)));
        pulseLoop(logo);
        ShimmerView shimmer = new ShimmerView(this);
        box.addView(shimmer, lpMargins(dp(150), dp(8), 0, 16, 0, 0));
        TextView t = text(message, 15, cText, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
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
                    conn.setRequestProperty("User-Agent", "A1DecorationAdminNative/5.1");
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

    // ================= images (fade-in) =================
    // Robust native loader. Previous version: shared the 4-thread API
    // pool, no in-flight de-duplication (every re-render/search keystroke
    // queued another ~153 duplicate downloads), unsynchronized HashMap
    // cache, no HTTP status check, no User-Agent/Accept headers, silent
    // catch (Exception) with no retry, and a sampled decode with no
    // fallback (an OutOfMemoryError, being an Error, killed the task).
    // Any one transient failure left a permanent pink placeholder.
    private void loadImage(final ImageView view, final String imageDataRaw) {
        final String imageData = imageDataRaw == null ? "" : imageDataRaw.trim();
        if (imageData.isEmpty()) {
            view.setTag(null);
            view.setImageDrawable(null);
            view.setBackground(rounded(cSoft, 24));
            return;
        }
        final boolean isDataUri = imageData.startsWith("data:image");
        final String url = isDataUri ? null : resolveImageUrl(imageData);
        // Cache key: resolved URL for remote images (relative and
        // absolute forms of the same photo share one entry); length +
        // full hash for data URIs (the old first-120-chars key collided
        // across different photos with the same JPEG header).
        final String key = isDataUri
                ? "data:" + imageData.length() + ":" + imageData.hashCode()
                : url;
        view.setTag(key);
        Bitmap cached = imageCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            view.setBackground(null);
            view.setImageBitmap(cached);
            view.setAlpha(1f);
            return;
        }
        view.setImageDrawable(null);
        view.setBackground(rounded(cSoft, 24));
        synchronized (imageInFlight) {
            List<WeakReference<ImageView>> waiters = imageInFlight.get(key);
            if (waiters != null) {
                waiters.add(new WeakReference<>(view));
                return; // already downloading; do not queue a duplicate
            }
            waiters = new ArrayList<>();
            waiters.add(new WeakReference<>(view));
            imageInFlight.put(key, waiters);
        }
        imageIo.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = null;
                // One retry: a single transient network/decode failure
                // must not leave a permanent placeholder.
                for (int attempt = 0; attempt < 2 && bmp == null; attempt++) {
                    try {
                        byte[] bytes;
                        if (isDataUri) {
                            int comma = imageData.indexOf(',');
                            if (comma < 0) break;
                            bytes = Base64.decode(imageData.substring(comma + 1), Base64.DEFAULT);
                        } else {
                            bytes = fetchImageBytes(url);
                        }
                        if (bytes != null && bytes.length > 0) bmp = decodeRobust(bytes, 420);
                    } catch (Throwable ignored) {
                        bmp = null;
                    }
                    if (bmp == null && attempt == 0 && !isDataUri) {
                        try { Thread.sleep(600); } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                final Bitmap result = bmp;
                if (result != null) imageCache.put(key, result);
                final List<WeakReference<ImageView>> waiters;
                synchronized (imageInFlight) {
                    waiters = imageInFlight.remove(key);
                }
                main.post(new Runnable() {
                    @Override public void run() {
                        if (waiters == null) return;
                        for (WeakReference<ImageView> ref : waiters) {
                            ImageView target = ref.get();
                            if (target == null || !key.equals(target.getTag())) continue;
                            if (result != null) {
                                target.setBackground(null);
                                target.setImageBitmap(result);
                                target.animate().cancel();
                                target.setAlpha(1f);
                                target.setScaleX(1f);
                                target.setScaleY(1f);
                                target.invalidate();
                            } else {
                                // Real failure after retry: visible placeholder.
                                target.setImageDrawable(null);
                                target.setBackground(rounded(cSoft, 24));
                                target.setAlpha(1f);
                            }
                        }
                    }
                });
            }
        });
    }

    /** Join an image_data value onto IMAGE_BASE without double slashes. */
    private String resolveImageUrl(String imageData) {
        String s = imageData.trim();
        String url;
        if (s.startsWith("http://") || s.startsWith("https://")) {
            url = s;
        } else if (s.startsWith("//")) {
            url = "https:" + s;
        } else {
            int i = 0;
            while (i < s.length() && s.charAt(i) == '/') i++;
            url = IMAGE_BASE + "/" + s.substring(i);
        }
        return url.replace(" ", "%20");
    }

    /** Download image bytes with status + length verification. */
    private byte[] fetchImageBytes(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "A1DecorationAdmin/" + APP_VERSION
                    + " (Android)");
            conn.setRequestProperty("Accept", "image/webp,image/png,image/jpeg,image/*");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            long expected = conn.getContentLengthLong();
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream(
                    expected > 0 && expected < 4 * 1024 * 1024 ? (int) expected : 16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                if (n > 0) bos.write(buf, 0, n);
            }
            is.close();
            byte[] bytes = bos.toByteArray();
            // Truncated body (seen in testing: 3.3 KB of a 9.7 KB WebP)
            // would fail decode silently; treat it as a failed attempt
            // so the retry fetches it again.
            if (expected > 0 && bytes.length != expected) return null;
            return bytes;
        } finally {
            conn.disconnect();
        }
    }

    /** Sampled decode with full-decode and stream fallbacks. */
    private Bitmap decodeRobust(byte[] bytes, int maxDim) {
        try {
            Bitmap bmp = decodeSampled(bytes, maxDim);
            if (bmp != null) return bmp;
        } catch (OutOfMemoryError oom) {
            try {
                Bitmap bmp = decodeSampled(bytes, Math.max(96, maxDim / 4));
                if (bmp != null) return bmp;
            } catch (Throwable ignored) { }
            return null;
        } catch (Throwable ignored) { }
        // Fallbacks: plain full decode, then stream decode. Covers
        // bounds-decode quirks on some WebP variants.
        try {
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null) return bmp;
        } catch (Throwable ignored) { }
        try {
            return BitmapFactory.decodeStream(new ByteArrayInputStream(bytes));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap decodeSampled(byte[] bytes, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    /** Fullscreen photo preview with pop-in and tap-to-zoom. */
    private void showPhotoFullscreen(String imageData, String caption) {
        if (imageData == null || imageData.isEmpty()) return;
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(235, 12, 2, 8));
        overlay.setClickable(true);
        final ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setBackground(rounded(Color.argb(90, 60, 10, 38), 30));
        squircleClip(img, 30);
        loadImage(img, imageData);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ip.setMargins(dp(14), dp(54), dp(14), dp(70));
        overlay.addView(img, ip);
        TextView cap = text(caption, 15, Color.WHITE, true);
        cap.setGravity(Gravity.CENTER);
        cap.setPadding(dp(16), dp(8), dp(16), dp(8));
        cap.setBackground(rounded(Color.argb(120, 60, 10, 38), 999));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cp.setMargins(dp(20), 0, dp(20), dp(26));
        overlay.addView(cap, cp);
        TextView hint = text("Tap photo to zoom  -  Tap outside to close", 12,
                Color.parseColor("#FFC7E0"), false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(14), dp(6), dp(14), dp(6));
        hint.setBackground(rounded(Color.argb(110, 60, 10, 38), 999));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        hp.setMargins(dp(20), dp(20), dp(20), 0);
        overlay.addView(hint, hp);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
                    @Override public void run() { root.removeView(overlay); }
                }).start();
            }
        });
        final boolean[] zoomed = {false};
        img.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                zoomed[0] = !zoomed[0];
                float s = zoomed[0] ? 2.1f : 1f;
                img.animate().scaleX(s).scaleY(s).setDuration(340)
                        .setInterpolator(new OvershootInterpolator(1.2f)).start();
            }
        });
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(240).start();
    }

    // ================= custom animated views =================
    /** Moving shimmer bar for loading states. */
    private class ShimmerView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float offset = -1f;
        private boolean running = true;

        ShimmerView(android.content.Context ctx) { super(ctx); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            running = true;
            postInvalidateOnAnimation();
        }

        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            offset += 0.045f;
            if (offset > 2f) offset = -1f;
            paint.setColor(cSoft);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            float cx = offset * w;
            paint.setShader(new LinearGradient(cx - w * 0.45f, 0, cx + w * 0.45f, 0,
                    new int[]{Color.TRANSPARENT, cPrimary, Color.TRANSPARENT},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            paint.setShader(null);
            if (running) postInvalidateOnAnimation();
        }
    }

    /** Animated success checkmark with confetti dots. */
    private class CheckView extends View {
        private float progress = 0f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CheckView() {
            super(MainActivity.this);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(750);
            a.setInterpolator(new DecelerateInterpolator(1.4f));
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator anim) {
                    progress = (Float) anim.getAnimatedValue();
                    invalidate();
                }
            });
            a.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2, cy = h / 2, r = Math.min(w, h) * 0.34f;
            // confetti
            int[] cols = {cPrimary, cAccent, Color.parseColor("#FFC7E0"),
                    Color.parseColor("#FFD166"), cGreen};
            for (int i = 0; i < 22; i++) {
                double ang = i * 2.399963;
                float dist = r * (1.05f + progress * 0.45f) * (0.72f + (i % 5) * 0.07f);
                float x = cx + (float) Math.cos(ang) * dist;
                float y = cy + (float) Math.sin(ang) * dist + progress * progress * dp(16);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(cols[i % cols.length]);
                paint.setAlpha((int) (255 * Math.max(0f, 1f - progress * 0.55f)));
                canvas.drawCircle(x, y, dp(3.2f), paint);
            }
            paint.setAlpha(255);
            // circle fill pops in
            float circleP = Math.min(1f, progress / 0.45f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(cGreen);
            canvas.drawCircle(cx, cy, r * (0.6f + 0.4f * circleP), paint);
            // check stroke draws
            float checkP = Math.max(0f, Math.min(1f, (progress - 0.35f) / 0.5f));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(6));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
            Path p = new Path();
            float x1 = cx - r * 0.42f, y1 = cy + r * 0.02f;
            float x2 = cx - r * 0.13f, y2 = cy + r * 0.34f;
            float x3 = cx + r * 0.46f, y3 = cy - r * 0.34f;
            if (checkP <= 0.4f) {
                float t = checkP / 0.4f;
                p.moveTo(x1, y1);
                p.lineTo(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t);
            } else {
                float t = (checkP - 0.4f) / 0.6f;
                p.moveTo(x1, y1);
                p.lineTo(x2, y2);
                p.lineTo(x2 + (x3 - x2) * t, y2 + (y3 - y2) * t);
            }
            if (checkP > 0) canvas.drawPath(p, paint);
        }
    }

    private void showSuccess(String message, final Runnable after) {
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(120, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(34), dp(22), dp(34), dp(26));
        ImageView successMascot = new ImageView(this);
        successMascot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap successBmp = assetBitmap("mascot/success.png", 3);
        if (successBmp != null) successMascot.setImageBitmap(successBmp);
        squircleClip(successMascot, 28);
        box.addView(successMascot, lp(dp(104), dp(104)));
        box.addView(new CheckView(), lp(dp(84), dp(84)));
        TextView t = text(message, 17, cText, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlay.addView(box, p);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(200).start();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                overlay.animate().alpha(0f).setDuration(220).withEndAction(new Runnable() {
                    @Override public void run() {
                        root.removeView(overlay);
                        if (after != null) after.run();
                    }
                }).start();
            }
        }, 1150);
    }

    /** Custom pop-in confirm dialog (replaces plain AlertDialog). */
    private void confirmDialog(String title, String message, String positive,
                               final Runnable onPositive) {
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(text(title, 19, cText, true));
        TextView msg = text(message, 15, cMuted, false);
        msg.setPadding(0, dp(8), 0, dp(18));
        box.addView(msg);
        LinearLayout btns = row();
        Button cancel = softButton("Cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
                    @Override public void run() { root.removeView(overlay); }
                }).start();
            }
        });
        btns.addView(cancel, weightedCard(0, 0, 6, 0));
        Button ok = primaryButton(positive);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                root.removeView(overlay);
                if (onPositive != null) onPositive.run();
            }
        });
        btns.addView(ok, weightedCard(6, 0, 0, 0));
        box.addView(btns, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        p.setMargins(dp(30), 0, dp(30), 0);
        overlay.addView(box, p);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(overlay); }
        });
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setAlpha(0f);
        box.setTranslationY(dp(56));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(420).setInterpolator(new OvershootInterpolator(1.5f)).start();
    }

    // ================= native vector icons =================
    private static class IconView extends View {
        static final int DASHBOARD = 0, FOLDER = 1, BOX = 2, USERS = 3, GEAR = 4,
                EYE = 5, EYE_OFF = 6, PLUS = 7, SHARE = 8, ALERT = 9, REFRESH = 10,
                CHEVRON = 11, SPARKLE = 12, STORE = 13, SEARCH = 14;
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
                        canvas.drawLine(
                                (float) (12*u + Math.cos(a) * 6.2f * u),
                                (float) (12*u + Math.sin(a) * 6.2f * u),
                                (float) (12*u + Math.cos(a) * 9f * u),
                                (float) (12*u + Math.sin(a) * 9f * u), paint);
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
                case PLUS:
                    canvas.drawLine(12*u, 5*u, 12*u, 19*u, paint);
                    canvas.drawLine(5*u, 12*u, 19*u, 12*u, paint);
                    break;
                case SHARE:
                    canvas.drawCircle(6*u, 12*u, 2.6f*u, paint);
                    canvas.drawCircle(17.5f*u, 5.5f*u, 2.6f*u, paint);
                    canvas.drawCircle(17.5f*u, 18.5f*u, 2.6f*u, paint);
                    canvas.drawLine(8.4f*u, 10.8f*u, 15.1f*u, 6.7f*u, paint);
                    canvas.drawLine(8.4f*u, 13.2f*u, 15.1f*u, 17.3f*u, paint);
                    break;
                case ALERT:
                    p.moveTo(12*u, 4*u); p.lineTo(21*u, 19*u); p.lineTo(3*u, 19*u); p.close();
                    canvas.drawPath(p, paint);
                    canvas.drawLine(12*u, 10*u, 12*u, 14.5f*u, paint);
                    canvas.drawPoint(12*u, 17*u, paint);
                    break;
                case REFRESH:
                    paint.setStrokeWidth(2.6f * u);
                    // Standard clockwise refresh: arc sweeps clockwise,
                    // arrowhead at top-right pointing right (not mirrored).
                    p.addArc(new RectF(4.5f*u, 4.5f*u, 19.5f*u, 19.5f*u), -50, 280);
                    canvas.drawPath(p, paint);
                    p.reset();
                    paint.setStyle(Paint.Style.FILL);
                    p.moveTo(21f*u, 7.2f*u); p.lineTo(15f*u, 3.2f*u); p.lineTo(15.8f*u, 9.8f*u);
                    p.close();
                    canvas.drawPath(p, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case CHEVRON:
                    p.moveTo(9*u, 5*u); p.lineTo(16*u, 12*u); p.lineTo(9*u, 19*u);
                    canvas.drawPath(p, paint);
                    break;
                case SPARKLE:
                    p.moveTo(12*u, 3*u);
                    p.cubicTo(13.2f*u, 8.5f*u, 15.5f*u, 10.8f*u, 21*u, 12*u);
                    p.cubicTo(15.5f*u, 13.2f*u, 13.2f*u, 15.5f*u, 12*u, 21*u);
                    p.cubicTo(10.8f*u, 15.5f*u, 8.5f*u, 13.2f*u, 3*u, 12*u);
                    p.cubicTo(8.5f*u, 10.8f*u, 10.8f*u, 8.5f*u, 12*u, 3*u);
                    canvas.drawPath(p, paint);
                    break;
                case STORE:
                    p.moveTo(4*u, 9*u); p.lineTo(5.5f*u, 4*u); p.lineTo(18.5f*u, 4*u); p.lineTo(20*u, 9*u);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(4*u, 9*u);
                    p.cubicTo(4*u, 12*u, 8*u, 12*u, 8*u, 9.5f*u);
                    p.cubicTo(8*u, 12*u, 12*u, 12*u, 12*u, 9.5f*u);
                    p.cubicTo(12*u, 12*u, 16*u, 12*u, 16*u, 9.5f*u);
                    p.cubicTo(16*u, 12*u, 20*u, 12*u, 20*u, 9*u);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(5.5f*u, 13*u); p.lineTo(5.5f*u, 20*u); p.lineTo(18.5f*u, 20*u); p.lineTo(18.5f*u, 13*u);
                    canvas.drawPath(p, paint);
                    break;
                case SEARCH:
                    canvas.drawCircle(11*u, 11*u, 6.5f*u, paint);
                    canvas.drawLine(16*u, 16*u, 21*u, 21*u, paint);
                    break;
            }
        }
    }

    // ================= splash / opening animation =================
    private void showSplash() {
        inMainShell = false;
        backOverlay = null;
        root.removeAllViews();
        FrameLayout splash = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.parseColor("#3A0F2A"), cBg}
                     : new int[]{Color.parseColor("#FFD6EC"), Color.parseColor("#FFF5FA")});
        splash.setBackground(bg);
        final ImageView splashFrames = new ImageView(this);
        splashFrames.setScaleType(ImageView.ScaleType.CENTER_CROP);
        splash.addView(splashFrames, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final int[] frameIdx = {0};
        final Runnable frameStep = new Runnable() {
            @Override public void run() {
                if (!splashFrames.isAttachedToWindow()) return;
                Bitmap bmp = assetBitmap("splash/frame_"
                        + String.format("%02d", frameIdx[0] % 36) + ".png", 2);
                if (bmp != null) splashFrames.setImageBitmap(bmp);
                frameIdx[0]++;
                main.postDelayed(this, 65);
            }
        };
        main.post(frameStep);
        addLiveBackground(splash);

        LinearLayout center = column();
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        final ImageView logo = new ImageView(this);
        Bitmap hires = assetBitmap("logo_hires.png", 2);
        if (hires != null) logo.setImageBitmap(hires);
        else try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 38);
        center.addView(logo, lp(dp(138), dp(138)));
        logo.setScaleX(0.3f);
        logo.setScaleY(0.3f);
        logo.setAlpha(0f);
        logo.setRotation(-8f);
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).rotation(0f)
                .setDuration(780).setInterpolator(new OvershootInterpolator(1.9f))
                .withEndAction(new Runnable() {
                    @Override public void run() { floatLoop(logo, 7, 2100); }
                }).start();

        // App name, letter by letter
        LinearLayout nameRow = row();
        nameRow.setGravity(Gravity.CENTER);
        String appName = "A1 Gifts & Decor";
        for (int i = 0; i < appName.length(); i++) {
            TextView ch = text(String.valueOf(appName.charAt(i)), 34, cText, true);
            ch.setAlpha(0f);
            ch.setTranslationY(dp(22));
            ch.animate().alpha(1f).translationY(0f)
                    .setStartDelay(320 + i * 46L).setDuration(380)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
            nameRow.addView(ch);
        }
        center.addView(nameRow, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 20, 0, 0));

        TextView sub = text("Premium Admin Panel", 16,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
        sub.setGravity(Gravity.CENTER);
        center.addView(sub, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));

        ShimmerView shimmer = new ShimmerView(this);
        center.addView(shimmer, lpMargins(dp(170), dp(9), 0, 30, 0, 0));

        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        splash.addView(center, cp);

        TextView footer = text("Gifts  -  Decor  -  Khatima", 13, cMuted, true);
        footer.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        fp.setMargins(0, 0, 0, dp(34));
        splash.addView(footer, fp);

        root.addView(splash, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        main.postDelayed(new Runnable() {
            @Override public void run() {
                splash.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f)
                        .setDuration(340).withEndAction(new Runnable() {
                            @Override public void run() {
                                if (!token.isEmpty() && user != null) {
                                    showMain("dashboard");
                                    refreshAll(true);
                                } else {
                                    showLogin();
                                }
                            }
                        }).start();
            }
        }, 2450);
    }

    // ================= login =================
    private void showLogin() {
        inEditor = false;
        inMainShell = false;
        backOverlay = null;
        lastDashboardBackAt = 0;
        root.removeAllViews();
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(liveBaseGradient());
        ImageView loginBg = assetBackground(dark ? "bg/dark_premium.png" : "bg/tab_login.png");
        loginBg.setAlpha(dark ? 0.65f : 0.55f);
        frame.addView(loginBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addLiveBackground(frame);

        ScrollView scroll = new ScrollView(this);
        noScrollBars(scroll);
        scroll.setFillViewport(true);
        LinearLayout page = column();
        page.setPadding(dp(22), dp(44), dp(22), dp(32));
        page.setGravity(Gravity.CENTER_HORIZONTAL);

        final ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap mascotBmp = assetBitmap("mascot/login.png", 2);
        if (mascotBmp != null) logo.setImageBitmap(mascotBmp);
        else try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 36);
        elevate(logo, 8, 36);
        page.addView(logo, lp(dp(132), dp(132)));
        floatLoop(logo, 6, 2200);

        TextView title = text("A1 Gifts & Decor", 31, cText, true);
        title.setGravity(Gravity.CENTER);
        page.addView(title, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        TextView sub = text("Admin Panel - sign in to manage your store", 15, cMuted, false);
        sub.setGravity(Gravity.CENTER);
        page.addView(sub, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 24));

        final LinearLayout card = column();
        card.setBackground(cardBg());
        elevate(card, 6);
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
        eyeBtn.setBackground(rounded(cSoft, 20));
        squircleClip(eyeBtn, 20);
        pressable(eyeBtn);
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
                popIn(eyeIcon[0]);
            }
        });

        final TextView error = text("", 14, cRed, true);
        error.setPadding(dp(2), dp(12), 0, 0);
        card.addView(error);

        Button signIn = primaryButton("Sign In");
        card.addView(signIn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 18, 0, 0));
        signIn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String id = username.getText().toString().trim();
                final String pass = password.getText().toString();
                if (id.isEmpty() || pass.isEmpty()) {
                    error.setText("Enter username and password.");
                    shake(card);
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
                            shake(card);
                            return;
                        }
                        token = json.optString("token", "");
                        user = u;
                        prefs.edit().putString("token", token).putString("user", u.toString()).apply();
                        showSuccess("Welcome, " + displayName() + "!", new Runnable() {
                            @Override public void run() {
                                showMain("dashboard");
                                refreshAll(true);
                            }
                        });
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        error.setText(message);
                        shake(card);
                    }
                });
            }
        });
        page.addView(card);

        TextView foot = text("A1 Gifts & Decor v" + APP_VERSION + " - Native", 12, cMuted, false);
        foot.setGravity(Gravity.CENTER);
        page.addView(foot, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 20, 0, 0));

        scroll.addView(page);
        frame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // One entrance only: the page children stagger in a single pass.
        stagger(page, 40);
    }

    private boolean isDeveloper() {
        return user != null && user.optBoolean("is_developer", false);
    }

    private String displayName() {
        if (isDeveloper()) return "A1 Gifts & Decor";
        return user != null ? user.optString("name", "Admin") : "Admin";
    }

    private String accountType() {
        if (isDeveloper()) return "Developer";
        return "Owner";
    }

    // ================= main shell =================
    private static final String[][] TABS = {
            {"dashboard", "Dashboard"}, {"folders", "Folders"}, {"products", "Products"},
            {"customers", "Customers"}, {"orders", "Orders"}, {"settings", "Settings"}};
    private static final int[] TAB_ICONS = {
            IconView.DASHBOARD, IconView.FOLDER, IconView.BOX, IconView.USERS, IconView.BOX, IconView.GEAR};

    private int tabIndex(String tab) {
        for (int i = 0; i < TABS.length; i++) if (TABS[i][0].equals(tab)) return i;
        return 0;
    }

    private void showMain(String tab) { showMain(tab, true); }

    /** genuineNavigation=true only for a real screen change. Same-screen
     *  rebuilds (dark-mode toggle) pass false and play no entrance at all. */
    private void showMain(String tab, boolean genuineNavigation) {
        inEditor = false;
        inMainShell = true;
        backOverlay = null;
        lastDashboardBackAt = 0;
        int newIndex = tabIndex(tab);
        prevTabIndex = genuineNavigation ? lastTabIndex : newIndex;
        lastTabIndex = newIndex;
        currentTab = tab;
        if (genuineNavigation) {
            screenInstanceSeq++;
            pendingEntranceToken = -1;
        }
        shellEntranceArmed = genuineNavigation;
        root.removeAllViews();
        FrameLayout shellWrap = new FrameLayout(this);
        shellWrap.setBackground(liveBaseGradient());
        ImageView tabBg = assetBackground(dark ? "bg/dark_premium.png"
                : "bg/tab_" + tab + ".png");
        tabBg.setAlpha(dark ? 0.65f : 0.52f);
        shellWrap.addView(tabBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addLiveBackground(shellWrap);
        LinearLayout shell = column();

        // header with gradient strip
        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        final ImageView logo = new ImageView(this);
        try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 18);
        header.addView(logo, lp(dp(48), dp(48)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text("A1 Gifts & Decor", 19, cText, true));
        titles.addView(text("Premium Admin Panel", 13, cMuted, false));
        LinearLayout.LayoutParams tp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1;
        header.addView(titles, tp);
        final FrameLayout refreshBtn = new FrameLayout(this);
        refreshBtn.setBackground(gradient(cAccent, cPrimaryDark, 999));
        elevate(refreshBtn, 5, 999);
        pressable(refreshBtn);
        final IconView refreshIcon = new IconView(this, IconView.REFRESH, Color.WHITE);
        refreshBtn.addView(refreshIcon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                refreshIcon.animate().rotationBy(360f).setDuration(650)
                        .setInterpolator(new DecelerateInterpolator()).start();
                refreshAll(true);
            }
        });
        header.addView(refreshBtn, lp(dp(48), dp(48)));
        shell.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mainScroll = new ScrollView(this);
        noScrollBars(mainScroll);
        contentBox = column();
        contentBox.setPadding(dp(18), dp(8), dp(18), dp(64));
        mainScroll.addView(contentBox);
        LinearLayout.LayoutParams sp = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        sp.weight = 1;
        shell.addView(mainScroll, sp);
        attachPullToRefresh(mainScroll);

        LinearLayout.LayoutParams navLp = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.setMargins(dp(12), dp(4), dp(12), dp(12));
        shell.addView(bottomNav(), navLp);
        shellWrap.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(shellWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        renderTab(genuineNavigation);
    }

    /** Pull down at top to refresh: needs a long deliberate pull (~130dp raw,
     *  damped 50%) with a progress pill, so a slight scroll never refreshes. */
    private void attachPullToRefresh(final ScrollView scroll) {
        final float[] startY = {0f};
        final boolean[] pulling = {false};
        final TextView[] pill = {null};
        scroll.setOnTouchListener(new View.OnTouchListener() {
            private void hidePill() {
                if (pill[0] != null) { root.removeView(pill[0]); pill[0] = null; }
            }
            @Override public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    pulling[0] = scroll.getScrollY() == 0;
                    startY[0] = e.getY();
                } else if (action == MotionEvent.ACTION_MOVE && pulling[0]) {
                    if (scroll.getScrollY() > 0) { pulling[0] = false; hidePill(); return false; }
                    float rawDy = e.getY() - startY[0];
                    float dy = rawDy * 0.5f; // resistance / damping
                    float threshold = dp(65); // ~130dp raw pull
                    if (dy > dp(14)) {
                        if (pill[0] == null) {
                            pill[0] = text("", 13, Color.WHITE, true);
                            pill[0].setGravity(Gravity.CENTER);
                            pill[0].setPadding(dp(18), dp(10), dp(18), dp(10));
                            pill[0].setBackground(gradient(cPrimary, cPrimaryDark, 999));
                            elevate(pill[0], 10, 999);
                            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                            pp.setMargins(0, dp(18), 0, 0);
                            root.addView(pill[0], pp);
                        }
                        int pct = Math.min(100, Math.round(100f * dy / threshold));
                        pill[0].setText(dy >= threshold ? "Release to refresh"
                                : "Pull to refresh  " + pct + "%");
                        float sc = 0.85f + 0.15f * Math.min(1f, dy / threshold);
                        pill[0].setScaleX(sc); pill[0].setScaleY(sc);
                        pill[0].setTranslationY(Math.min(dy, threshold) * 0.6f);
                    } else hidePill();
                } else if (action == MotionEvent.ACTION_UP
                        || action == MotionEvent.ACTION_CANCEL) {
                    float dy = (e.getY() - startY[0]) * 0.5f;
                    boolean trigger = pulling[0] && scroll.getScrollY() == 0
                            && action == MotionEvent.ACTION_UP && dy >= dp(65);
                    pulling[0] = false;
                    hidePill();
                    if (trigger) { toast("Refreshing store data..."); refreshAll(true); }
                }
                return false;
            }
        });
    }

    /** Bottom navigation: fixed-height bar, gradient pill clipped inside it.
     *  Pill bounds are computed from the actual item bounds (no double padding),
     *  height is smaller than the bar, and the slide animation is clamped so
     *  the colour can never overflow outside the bar on any tab. */
    private View bottomNav() {
        final FrameLayout wrap = new FrameLayout(this);
        GradientDrawable barBg = rounded(cCard, 32);
        barBg.setStroke(dp(1), cBorder);
        wrap.setBackground(barBg);
        wrap.setClipChildren(true);
        wrap.setClipToPadding(true);
        wrap.setPadding(dp(8), dp(6), dp(8), dp(8));
        elevate(wrap, 10, 32);
        // outer margin so the floating bar never touches screen edges
        // (applied by caller layout params below via tag-free approach)

        final LinearLayout nav = row();
        nav.setClipChildren(true);
        nav.setClipToPadding(true);
        final View pill = new View(this);
        pill.setBackground(gradient(cAccent, cPrimaryDark, 26));
        squircleClip(pill, 26);
        pill.setAlpha(0f);
        // pill lives INSIDE nav's coordinate space via wrap overlay:
        // wrap padding (8,6) + nav at top-left of padded area.
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(56), dp(52));
        pillLp.leftMargin = 0;
        pillLp.topMargin = dp(2);
        wrap.addView(pill, pillLp);
        wrap.addView(nav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        final int activeIndex = tabIndex(currentTab);
        final LinearLayout[] items = new LinearLayout[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            final String tab = TABS[i][0];
            final int index = i;
            boolean active = i == activeIndex;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(5), 0, dp(5));
            item.setClipChildren(true);
            final IconView icon = new IconView(this, TAB_ICONS[i], active ? Color.WHITE : cMuted);
            item.addView(icon, lp(dp(23), dp(23)));
            TextView labelView = text(TABS[i][1], 10, active ? Color.WHITE : cMuted, true);
            labelView.setSingleLine(true);
            labelView.setIncludeFontPadding(false);
            labelView.setLetterSpacing(-0.02f);
            labelView.setGravity(Gravity.CENTER);
            item.addView(labelView, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
            LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.MATCH_PARENT);
            ip.weight = 1;
            ip.setMargins(dp(1), 0, dp(1), 0);
            item.setLayoutParams(ip);
            items[i] = item;
            // No per-item entrance: the sliding pill is the nav's only motion,
            // so it never layers with the content entrance.
            pressable(item);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (index == tabIndex(currentTab)) {
                        if (mainScroll != null) mainScroll.smoothScrollTo(0, 0);
                        return;
                    }
                    categoryFilter = null;
                    stockFilter = null;
                    showMain(tab);
                    refreshAll(false);
                }
            });
            nav.addView(item);
        }
        // Position pill exactly over the active item, sliding from previous tab.
        nav.post(new Runnable() {
            @Override public void run() {
                if (nav.getWidth() == 0) return;
                View activeItem = items[activeIndex];
                View prevItem = items[Math.max(0, Math.min(prevTabIndex, TABS.length - 1))];
                int pillW = Math.max(dp(44), activeItem.getWidth() + dp(2));
                int pillH = dp(52);
                FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) pill.getLayoutParams();
                pp.width = pillW;
                pp.height = pillH;
                pp.topMargin = dp(2);
                pill.setLayoutParams(pp);
                // wrap padding-left is 8dp; item.getLeft() is inside nav which
                // starts at wrap's padded left edge, so pill X = itemLeft + 2dp
                // relative to padded area. Translation is from pill's laid-out
                // position (padded left edge), hence no extra padding added.
                float targetX = activeItem.getLeft() - dp(1);
                float startX = prevItem.getLeft() - dp(1);
                float maxX = nav.getWidth() - pillW;
                targetX = Math.max(0, Math.min(targetX, maxX));
                startX = Math.max(0, Math.min(startX, maxX));
                if (navPillAnimator != null) navPillAnimator.cancel();
                pill.setAlpha(1f);
                if (startX == targetX || !shellEntranceArmed) {
                    pill.setTranslationX(targetX);
                    pill.setScaleX(1f);
                    pill.setScaleY(1f);
                } else {
                    pill.setTranslationX(startX);
                    final float fromX = startX;
                    final float toX = targetX;
                    final float fMaxX = maxX;
                    navPillAnimator = ValueAnimator.ofFloat(0f, 1f);
                    navPillAnimator.setDuration(460);
                    navPillAnimator.setInterpolator(new DecelerateInterpolator(1.7f));
                    navPillAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override public void onAnimationUpdate(ValueAnimator anim) {
                            float t = (Float) anim.getAnimatedValue();
                            float x = fromX + (toX - fromX) * t;
                            // hard clamp: colour never leaves the bar
                            x = Math.max(0, Math.min(x, fMaxX));
                            pill.setTranslationX(x);
                            // jelly stretch mid-slide, settles at 1.0
                            float stretch = 1f + 0.16f * (float) Math.sin(Math.PI * t);
                            pill.setScaleX(stretch);
                            pill.setScaleY(1f - 0.05f * (float) Math.sin(Math.PI * t));
                        }
                    });
                    navPillAnimator.addListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator animation) {
                            pill.setTranslationX(toX);
                            pill.setScaleX(1f);
                            pill.setScaleY(1f);
                        }
                        @Override public void onAnimationCancel(Animator animation) {
                            pill.setScaleX(1f);
                            pill.setScaleY(1f);
                        }
                    });
                    navPillAnimator.start();
                }
            }
        });
        return wrap;
    }

    private void renderTab(boolean animateEntrance) {
        if (contentBox == null) return;
        // Single-entrance token: animate only if this screen instance has
        // not played its entrance yet. Every re-render (refresh callback,
        // pull-refresh, search, chips) passes false and just swaps content.
        boolean playEntrance = animateEntrance
                && entrancePlayedToken != screenInstanceSeq;
        if (playEntrance) entrancePlayedToken = screenInstanceSeq;
        for (int i = 0; i < contentBox.getChildCount(); i++)
            contentBox.getChildAt(i).animate().cancel();
        contentBox.removeAllViews();
        entranceMotionArmed = playEntrance;
        if ("dashboard".equals(currentTab)) renderDashboard();
        else if ("folders".equals(currentTab)) renderFolders();
        else if ("products".equals(currentTab)) renderProducts();
        else if ("customers".equals(currentTab)) renderCustomers();
        else if ("orders".equals(currentTab)) renderOrders();
        else renderSettings();
        entranceMotionArmed = false;
        if (playEntrance) stagger(contentBox, 40);
    }

    private TextView heading(String s) {
        TextView t = text(s, 28, dark ? cText : Color.parseColor("#8A104E"), true);
        t.setPadding(0, dp(10), 0, dp(2));
        return t;
    }

    private TextView subHeading(String s) {
        TextView t = text(s, 14, cMuted, false);
        t.setPadding(0, 0, 0, dp(14));
        return t;
    }

    private View emptyCard(String message) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(cardBg());
        squircleClip(card, 34);
        card.setPadding(dp(20), dp(26), dp(20), dp(26));
        ImageView mascot = new ImageView(this);
        mascot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap emptyBmp = assetBitmap("mascot/empty.png", 3);
        if (emptyBmp != null) mascot.setImageBitmap(emptyBmp);
        squircleClip(mascot, 28);
        card.addView(mascot, lp(dp(118), dp(118)));
        floatLoop(mascot, 5, 2000);
        TextView t = text(message, 15, cMuted, false);
        t.setGravity(Gravity.CENTER);
        card.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        return card;
    }

    /** Shimmer skeleton cards while first data loads. */
    private void showSkeletons() {
        if (contentBox == null || !products.isEmpty()) return;
        contentBox.removeAllViews();
        contentBox.addView(heading("Loading your store..."));
        contentBox.addView(subHeading("Fetching products, folders and customers."));
        for (int i = 0; i < 4; i++) {
            LinearLayout card = row();
            card.setBackground(cardBg());
            squircleClip(card, 34);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            ShimmerView thumb = new ShimmerView(this);
            card.addView(thumb, lp(dp(66), dp(66)));
            LinearLayout lines = column();
            lines.setPadding(dp(12), dp(4), 0, 0);
            lines.addView(new ShimmerView(this), lpMargins(dp(170), dp(15), 0, 0, 0, 9));
            lines.addView(new ShimmerView(this), lpMargins(dp(115), dp(12), 0, 0, 0, 9));
            lines.addView(new ShimmerView(this), lp(dp(80), dp(12)));
            card.addView(lines, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            contentBox.addView(card, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
        }
        // No skeleton entrance: the real content plays the one entrance
        // when data arrives (pending token), not the placeholder.
        if (entrancePlayedToken != screenInstanceSeq)
            pendingEntranceToken = screenInstanceSeq;
    }

    // ================= data refresh =================
    private void refreshAll(final boolean showSpinner) {
        if (showSpinner && products.isEmpty()) showSkeletons();
        else if (showSpinner) setLoading(true, "Loading store data...");
        final int[] pending = {5};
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
                    if (!inEditor) {
                        boolean pendingEntrance =
                                pendingEntranceToken == screenInstanceSeq
                                && entrancePlayedToken != screenInstanceSeq;
                        pendingEntranceToken = -1;
                        renderTab(pendingEntrance);
                    }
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
        api("GET", "/api/admin/folders", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                categories.clear();
                JSONArray arr = json.optJSONArray("folders");
                if (arr != null) for (int i = 0; i < arr.length(); i++) categories.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                if (c == 401) { done.onError(m, c); return; }
                // Older backend without folder API: fall back to categories.
                api("GET", "/api/categories", null, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        categories.clear();
                        JSONArray arr = json.optJSONArray("categories");
                        if (arr != null) for (int i = 0; i < arr.length(); i++) categories.add(arr.optJSONObject(i));
                        done.onOk(json);
                    }
                    @Override public void onError(String m2, int c2) { done.onError(m2, c2); }
                });
            }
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
        api("GET", "/api/admin/login-events/monthly", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                monthlyLogins.clear();
                JSONArray arr = json.optJSONArray("months");
                if (arr != null) for (int i = 0; i < arr.length(); i++) monthlyLogins.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                // Older backend without Monthly Logins: show empty state,
                // no error toast for this optional section.
                if (c == 401) { done.onError(m, c); return; }
                monthlyLogins.clear();
                done.onOk(new JSONObject());
            }
        });
        api("GET", "/api/admin/orders", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                orders.clear();
                JSONArray arr = json.optJSONArray("orders");
                if (arr != null) for (int i = 0; i < arr.length(); i++) orders.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                if (c == 401) { done.onError(m, c); return; }
                orders.clear();
                done.onOk(new JSONObject());
            }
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

    /** Big animated Products / Decoration option card on the dashboard. */
    private View sectionOptionCard(String title, String subtitle, int count,
                                   String bgAsset, final Runnable onTap) {
        return sectionOptionCard(title, subtitle, count, bgAsset, cAccent, cPrimaryDark, onTap);
    }

    private View sectionOptionCard(String title, String subtitle, int count,
                                   String bgAsset, int color1, int color2,
                                   final Runnable onTap) {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(gradient(color1, color2, 34));
        elevate(card, 7, 34);
        ImageView bg = assetBackground(bgAsset);
        bg.setAlpha(0.6f);
        card.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(new LivePinkBackgroundView(5, 2, false),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout inner = column();
        inner.setPadding(dp(20), dp(16), dp(20), dp(16));
        inner.setGravity(Gravity.BOTTOM);
        TextView countTv = text("0", 30, Color.WHITE, true);
        countUp(countTv, count);
        inner.addView(countTv);
        inner.addView(text(title, 19, Color.WHITE, true));
        inner.addView(text(subtitle, 12, Color.parseColor("#FFE7F2"), false));
        TextView open = text("Open  >", 13, Color.WHITE, true);
        open.setPadding(0, dp(6), 0, 0);
        inner.addView(open);
        card.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pressable(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onTap.run(); }
        });
        return card;
    }

    /** Premium oval pill toggle matching the website's Products|Decoration
     *  switch: bordered oval container, deep-pink oval indicator that
     *  slides to the tapped side, white text on the selected side. */
    private View chooseSectionToggle(final int productCount, final int decorationCount) {
        final String[] titles = {"Products", "Decoration"};
        final String[] subtitles = {"Bags, stationery & more", "Decor items & setups"};
        final int[] counts = {productCount, decorationCount};
        final int selectedTitle = Color.WHITE;
        final int selectedSub = Color.parseColor("#FFE7F2");
        final int idleTitle = dark ? Color.parseColor("#FF9CCB") : cPrimaryDark;
        final int idleSub = cMuted;
        final int[] selected = {"decoration".equals(sectionFilter) ? 1 : 0};
        final boolean[] navigating = {false};
        final float[] halfWidth = {0f};

        final FrameLayout wrap = new FrameLayout(this);
        GradientDrawable containerBg = rounded(cCard, 999);
        containerBg.setStroke(dp(2), dark ? Color.parseColor("#8A2A5C")
                : Color.parseColor("#F19AC4"));
        wrap.setBackground(containerBg);
        wrap.setPadding(dp(6), dp(6), dp(6), dp(6));
        elevate(wrap, 6, 999);

        final View indicator = new View(this);
        indicator.setBackground(gradient(cPrimary, cPrimaryDark, 999));
        squircleClip(indicator, 999);
        indicator.setAlpha(0f);
        wrap.addView(indicator, new FrameLayout.LayoutParams(
                dp(80), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout options = row();
        options.setGravity(Gravity.CENTER_VERTICAL);
        final TextView[][] labels = new TextView[2][3];
        for (int i = 0; i < 2; i++) {
            final int index = i;
            LinearLayout side = column();
            side.setGravity(Gravity.CENTER);
            side.setPadding(dp(16), dp(8), dp(16), dp(8));
            boolean sel = i == selected[0];
            TextView title = text(titles[i], 18, sel ? selectedTitle : idleTitle, true);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView sub = text(subtitles[i], 11, sel ? selectedSub : idleSub, false);
            sub.setGravity(Gravity.CENTER);
            sub.setMaxLines(2);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(2), 0, 0);
            TextView count = text(counts[i] + (counts[i] == 1 ? " item" : " items"),
                    12, sel ? selectedTitle : idleTitle, true);
            count.setGravity(Gravity.CENTER);
            count.setSingleLine(true);
            count.setPadding(0, dp(3), 0, 0);
            labels[i][0] = title; labels[i][1] = sub; labels[i][2] = count;
            side.addView(title);
            side.addView(sub);
            side.addView(count);
            LinearLayout.LayoutParams sp = lp(0, ViewGroup.LayoutParams.MATCH_PARENT);
            sp.weight = 1;
            side.setLayoutParams(sp);
            side.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (navigating[0]) return;
                    navigating[0] = true;
                    final Runnable open = new Runnable() {
                        @Override public void run() {
                            sectionFilter = index == 1 ? "decoration" : "product";
                            categoryFilter = null; stockFilter = null;
                            showMain("products");
                        }
                    };
                    if (index == selected[0] || halfWidth[0] <= 0) { open.run(); return; }
                    // Slide the pink oval to the tapped side, cross-fading
                    // label colours, then open that section.
                    final int from = selected[0];
                    selected[0] = index;
                    indicator.animate().cancel();
                    indicator.animate().translationX(index * halfWidth[0])
                            .setDuration(380)
                            .setInterpolator(new DecelerateInterpolator(1.7f)).start();
                    final int[][] fromColors = new int[2][3];
                    final int[][] toColors = new int[2][3];
                    for (int s = 0; s < 2; s++) {
                        boolean was = s == from, now = s == index;
                        fromColors[s][0] = was ? selectedTitle : idleTitle;
                        fromColors[s][1] = was ? selectedSub : idleSub;
                        fromColors[s][2] = was ? selectedTitle : idleTitle;
                        toColors[s][0] = now ? selectedTitle : idleTitle;
                        toColors[s][1] = now ? selectedSub : idleSub;
                        toColors[s][2] = now ? selectedTitle : idleTitle;
                    }
                    ValueAnimator colorAnim = ValueAnimator.ofFloat(0f, 1f);
                    colorAnim.setDuration(380);
                    final android.animation.ArgbEvaluator argb =
                            new android.animation.ArgbEvaluator();
                    colorAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override public void onAnimationUpdate(ValueAnimator anim) {
                            float t = (Float) anim.getAnimatedValue();
                            for (int s = 0; s < 2; s++) {
                                for (int k = 0; k < 3; k++) {
                                    labels[s][k].setTextColor((Integer) argb.evaluate(
                                            t, fromColors[s][k], toColors[s][k]));
                                }
                            }
                        }
                    });
                    colorAnim.start();
                    main.postDelayed(open, 320);
                }
            });
            options.addView(side);
        }
        wrap.addView(options, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Size/place the indicator once laid out: exactly half the inner
        // width, clamped inside the bordered oval on both sides.
        wrap.post(new Runnable() {
            @Override public void run() {
                int inner = wrap.getWidth() - wrap.getPaddingLeft() - wrap.getPaddingRight();
                if (inner <= 0) return;
                halfWidth[0] = inner / 2f;
                FrameLayout.LayoutParams ip =
                        (FrameLayout.LayoutParams) indicator.getLayoutParams();
                ip.width = Math.round(halfWidth[0]);
                ip.height = ViewGroup.LayoutParams.MATCH_PARENT;
                indicator.setLayoutParams(ip);
                indicator.setTranslationX(selected[0] * halfWidth[0]);
                indicator.setAlpha(1f);
            }
        });
        return wrap;
    }

    // ================= dashboard =================
    private void renderDashboard() {
        // Premium gradient hero with blobs + parallax-ready layers
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(gradient(cAccent, cPrimaryDark, 32));
        elevate(hero, 8, 32);
        ImageView heroBg = assetBackground(dark ? "bg/dark.png" : "bg/rose.png");
        heroBg.setAlpha(0.55f);
        hero.addView(heroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hero.addView(new LivePinkBackgroundView(6, 3, false),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout heroInner = column();
        heroInner.setPadding(dp(20), dp(16), dp(116), dp(16));
        heroInner.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout liveRow = row();
        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#5CFF9D"));
        dot.setBackground(dotBg);
        liveRow.addView(dot, lp(dp(10), dp(10)));
        pulseLoop(dot);
        TextView live = text("  LIVE STORE", 12, Color.WHITE, true);
        liveRow.addView(live);
        heroInner.addView(liveRow);
        TextView hello = text("Welcome back,", 15, Color.parseColor("#FFD6EC"), false);
        hello.setPadding(0, dp(10), 0, 0);
        heroInner.addView(hello);
        heroInner.addView(text(displayName(), 27, Color.WHITE, true));
        TextView tag = text("Your store at a glance - products, folders and customers.", 13,
                Color.parseColor("#FFE7F2"), false);
        tag.setPadding(0, dp(4), 0, 0);
        heroInner.addView(tag);
        hero.addView(heroInner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView heroMascot = new ImageView(this);
        heroMascot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap welcomeBmp = assetBitmap("mascot/welcome.png", 3);
        if (welcomeBmp != null) heroMascot.setImageBitmap(welcomeBmp);
        heroMascot.setAlpha(0.92f);
        squircleClip(heroMascot, 28);
        FrameLayout.LayoutParams hm = new FrameLayout.LayoutParams(dp(92), dp(92),
                Gravity.BOTTOM | Gravity.END);
        hm.setMargins(0, 0, dp(14), dp(14));
        hero.addView(heroMascot, hm);
        floatLoop(heroMascot, 5, 2100);
        // Compact hero: fixed height fits the text evenly, no empty space
        // below (background image must not stretch the card taller).
        contentBox.addView(hero, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(156), 0, 8, 0, 16));

        int total = stats != null ? stats.optInt("total_products", products.size()) : products.size();
        int active = stats != null ? stats.optInt("active_products", 0) : 0;
        int outStock = stats != null ? stats.optInt("out_of_stock", 0) : 0;
        int cust = stats != null ? stats.optInt("customers", customers.size()) : customers.size();
        int decorationCount = stats != null ? stats.optInt("decoration_products", 0) : 0;
        int productCount = stats != null ? stats.optInt("product_items", total - decorationCount)
                : total - decorationCount;

        // Premium oval pill toggle like the website: Products | Decoration
        contentBox.addView(heading("Choose Section"));
        contentBox.addView(chooseSectionToggle(productCount, decorationCount),
                lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, dp(112), 0, 0, 0, 16));

        // Separate squircle stock cards: Low Stock (1-5) | Out of Stock (0)
        int lowCount = 0;
        int outCount = 0;
        for (JSONObject p : products) {
            if (!"active".equals(p.optString("status", "active"))) continue;
            int st = p.optInt("stock", 0);
            if (st == 0) outCount++;
            else if (st <= 5) lowCount++;
        }
        contentBox.addView(heading("Stock Status"));
        LinearLayout stockOptions = row();
        stockOptions.addView(sectionOptionCard("Low Stock",
                "1-5 pieces left", lowCount, "bg/rose.png",
                Color.parseColor("#F5A623"), Color.parseColor("#E8820C"),
                new Runnable() {
                    @Override public void run() {
                        stockFilter = "low"; sectionFilter = "all"; categoryFilter = null;
                        showMain("products");
                    }
                }), weightedCard(0, 0, 8, 0));
        stockOptions.addView(sectionOptionCard("Out of Stock",
                "Needs restocking", outCount, "bg/dark.png",
                Color.parseColor("#F0524F"), Color.parseColor("#B91C1C"),
                new Runnable() {
                    @Override public void run() {
                        stockFilter = "out"; sectionFilter = "all"; categoryFilter = null;
                        showMain("products");
                    }
                }), weightedCard(0, 0, 0, 0));
        contentBox.addView(stockOptions, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(148), 0, 0, 0, 16));

        LinearLayout row1 = row();
        row1.addView(statCard(IconView.BOX, "Total Products", total), weightedCard(0, 0, 8, 0));
        row1.addView(statCard(IconView.SPARKLE, "Live Products", active), weightedCard(0, 0, 0, 0));
        contentBox.addView(row1, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row2 = row();
        row2.addView(statCard(IconView.FOLDER, "Categories", categories.size()), weightedCard(0, 12, 8, 0));
        row2.addView(statCard(IconView.USERS, "Customers", cust), weightedCard(0, 12, 0, 0));
        contentBox.addView(row2, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row3 = row();
        row3.addView(statCard(IconView.BOX, "Products Section", productCount), weightedCard(0, 12, 8, 0));
        row3.addView(statCard(IconView.SPARKLE, "Decoration Items", decorationCount), weightedCard(0, 12, 0, 0));
        contentBox.addView(row3, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Quick actions
        contentBox.addView(heading("Quick Actions"));
        LinearLayout actions = row();
        actions.addView(quickAction(IconView.PLUS, "Add Item", new Runnable() {
            @Override public void run() { showEditor(null); }
        }), weightedCard(0, 0, 6, 0));
        actions.addView(quickAction(IconView.STORE, "Live Store", new Runnable() {
            @Override public void run() {
                try { startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://aonegiftsanddecor.pages.dev/"))); }
                catch (Exception e) { toast("Could not open the store."); }
            }
        }), weightedCard(0, 0, 6, 0));
        actions.addView(quickAction(IconView.FOLDER, "Folders", new Runnable() {
            @Override public void run() { showMain("folders"); }
        }), weightedCard(0, 0, 6, 0));
        actions.addView(quickAction(IconView.USERS, "Customers", new Runnable() {
            @Override public void run() { showMain("customers"); }
        }), weightedCard(0, 0, 0, 0));
        contentBox.addView(actions, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentBox.addView(heading("Recent Products"));
        if (products.isEmpty()) {
            contentBox.addView(emptyCard("No products yet. Pull down to refresh or add your first product."));
            return;
        }
        int shown = 0;
        for (JSONObject p : products) {
            if (shown >= 6) break;
            contentBox.addView(productRow(p), lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
            shown++;
        }
    }

    private View quickAction(int iconKind, String labelText, final Runnable action) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(cardBg());
        elevate(card, 3);
        card.setPadding(dp(6), dp(14), dp(6), dp(12));
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(gradient(cAccent, cPrimaryDark, 20));
        squircleClip(badge, 20);
        IconView icon = new IconView(this, iconKind, Color.WHITE);
        badge.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        card.addView(badge, lp(dp(46), dp(46)));
        TextView t = text(labelText, 12, cText, true);
        t.setGravity(Gravity.CENTER);
        card.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        pressable(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return card;
    }

    private View statCard(int iconKind, String labelText, int value) {
        LinearLayout card = column();
        card.setBackground(cardBg());
        elevate(card, 3, 34);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(rounded(cSoft, 999));
        squircleClip(badge, 999);
        IconView icon = new IconView(this, iconKind,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        badge.addView(icon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        card.addView(badge, lp(dp(40), dp(40)));
        TextView val = text("0", 29,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
        val.setPadding(0, dp(8), 0, 0);
        card.addView(val);
        countUp(val, value);
        card.addView(text(labelText, 13, cMuted, true));
        return card;
    }

    // ================= folders =================
    private void renderFolders() {
        contentBox.addView(heading("Category Folders"));
        contentBox.addView(subHeading("Tap a folder to manage only the products inside it."));
        Button addFolder = primaryButton("+  Add New Folder");
        addFolder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                createFolderDialog("product", new FolderCallback() {
                    @Override public void onCreated(String name, String section) {
                        toast("Folder \"" + name + "\" created.");
                        refreshAll(false);
                    }
                });
            }
        });
        contentBox.addView(addFolder, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 14));
        if (categories.isEmpty()) {
            contentBox.addView(emptyCard("No folders yet. Tap Add New Folder to create your first folder."));
            return;
        }
        LinearLayout gridRow = null;
        for (int i = 0; i < categories.size(); i++) {
            if (i % 2 == 0) {
                gridRow = row();
                gridRow.setGravity(Gravity.TOP);
                contentBox.addView(gridRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
            }
            final JSONObject cat = categories.get(i);
            LinearLayout card = column();
            card.setBackground(cardBg());
            elevate(card, 3);
            card.setPadding(dp(10), dp(10), dp(10), dp(14));
            FrameLayout imgWrap = new FrameLayout(this);
            squircleClip(imgWrap, 24);
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            squircleClip(img, 24);
            loadImage(img, cat.optString("image_data", ""));
            imgWrap.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(108)));
            TextView countPill = text(cat.optInt("product_count", 0) + " items", 11, Color.WHITE, true);
            countPill.setPadding(dp(9), dp(3), dp(9), dp(3));
            countPill.setBackground(gradient(cAccent, cPrimaryDark, 999));
            FrameLayout.LayoutParams pillP = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            pillP.setMargins(dp(8), 0, 0, dp(8));
            imgWrap.addView(countPill, pillP);
            card.addView(imgWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(108)));
            TextView name = text(cat.optString("name", "Category"), 16, cText, true);
            name.setPadding(dp(4), dp(10), dp(4), 0);
            name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(name);
            TextView sec = text("decoration".equals(cat.optString("section", "product"))
                    ? "Decoration folder" : "Products folder", 12, cMuted, true);
            sec.setPadding(dp(4), dp(3), dp(4), 0);
            card.addView(sec);
            Button delFolder = softButton("Delete Folder");
            delFolder.setTextColor(cRed);
            delFolder.setTextSize(13);
            delFolder.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { deleteFolder(cat); }
            });
            card.addView(delFolder, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            pressable(card);
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    categoryFilter = cat.optString("name", "");
                    stockFilter = null;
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

    private interface FolderCallback { void onCreated(String name, String section); }

    private void deleteFolder(final JSONObject cat) {
        final String name = cat.optString("name", "Folder");
        int total = cat.optInt("total_count", cat.optInt("product_count", 0));
        if (total > 0) {
            confirmDialog("Folder is not empty",
                    "\"" + name + "\" has " + total + " product(s). Pehle un products ko "
                            + "dusre folder mein daalo ya delete karo, phir folder delete hoga.",
                    "Samajh gaya", null);
            return;
        }
        confirmDialog("Delete folder?",
                "Are you sure you want to delete the empty folder \"" + name + "\"?",
                "Delete", new Runnable() {
                    @Override public void run() {
                        int id = cat.optInt("id", 0);
                        if (id <= 0) {
                            toast("Folder delete needs the new backend publish first.");
                            return;
                        }
                        setLoading(true, "Deleting folder...");
                        api("DELETE", "/api/admin/folders/" + id, null, new ApiCallback() {
                            @Override public void onOk(JSONObject json) {
                                setLoading(false, "");
                                toast("Folder deleted.");
                                refreshAll(false);
                            }
                            @Override public void onError(String message, int code) {
                                setLoading(false, "");
                                if (code == 401) sessionExpired(); else toast(message);
                            }
                        });
                    }
                });
    }

    private void createFolderDialog(String defaultSection, final FolderCallback cb) {
        final String[] chosenSection = { "decoration".equals(defaultSection) ? "decoration" : "product" };
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(text("Create New Folder", 19, cText, true));
        TextView msg = text("Folder ka naam likho. Product isi folder mein jayega.", 14, cMuted, false);
        msg.setPadding(0, dp(6), 0, dp(4));
        box.addView(msg);
        final EditText folderName = input("Folder name, e.g. Bags", InputType.TYPE_CLASS_TEXT);
        folderName.setSingleLine(true);
        box.addView(folderName, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        LinearLayout secRow = row();
        secRow.setPadding(0, dp(12), 0, 0);
        final Button prodBtn = softButton("Products");
        final Button decBtn = softButton("Decoration");
        styleChoiceButton(prodBtn, "product".equals(chosenSection[0]));
        styleChoiceButton(decBtn, "decoration".equals(chosenSection[0]));
        prodBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                chosenSection[0] = "product";
                styleChoiceButton(prodBtn, true); styleChoiceButton(decBtn, false);
            }
        });
        decBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                chosenSection[0] = "decoration";
                styleChoiceButton(prodBtn, false); styleChoiceButton(decBtn, true);
            }
        });
        secRow.addView(prodBtn, weightedCard(0, 0, 6, 0));
        secRow.addView(decBtn, weightedCard(6, 0, 0, 0));
        box.addView(secRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        LinearLayout btns = row();
        btns.setPadding(0, dp(16), 0, 0);
        Button cancel = softButton("Cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(overlay); }
        });
        btns.addView(cancel, weightedCard(0, 0, 6, 0));
        Button create = primaryButton("Create Folder");
        create.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String name = folderName.getText().toString().trim();
                if (name.length() < 2) { toast("Folder name is required."); shake(folderName); return; }
                root.removeView(overlay);
                setLoading(true, "Creating folder...");
                JSONObject body = new JSONObject();
                try { body.put("name", name); body.put("section", chosenSection[0]); }
                catch (Exception ignored) { }
                api("POST", "/api/admin/folders", body, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        setLoading(false, "");
                        JSONObject f = json.optJSONObject("folder");
                        if (f != null) categories.add(f);
                        if (cb != null) cb.onCreated(name, chosenSection[0]);
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        if (code == 401) sessionExpired();
                        else if (code == 409) {
                            // Folder already exists: select it instead.
                            toast(message);
                            if (cb != null) cb.onCreated(name, chosenSection[0]);
                        } else toast(message + " (Folder create needs the new backend publish.)");
                    }
                });
            }
        });
        btns.addView(create, weightedCard(6, 0, 0, 0));
        box.addView(btns, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        p.setMargins(dp(26), 0, dp(26), 0);
        overlay.addView(box, p);
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        popIn(box);
    }

    private void folderPickerDialog(final Runnable onPicked) {
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(22), dp(20), dp(22), dp(18));
        box.addView(text("Kis folder mein daalna hai?", 19, cText, true));
        TextView msg = text("Choose a " + ("decoration".equals(editorSection) ? "Decoration" : "Products")
                + " folder, or create a new one.", 14, cMuted, false);
        msg.setPadding(0, dp(6), 0, dp(10));
        box.addView(msg);
        ScrollView listScroll = new ScrollView(this);
        noScrollBars(listScroll);
        LinearLayout list = column();
        int shown = 0;
        for (JSONObject cat : categories) {
            if (!editorSection.equals(cat.optString("section", "product"))) continue;
            shown++;
            final String catName = cat.optString("name", "");
            Button item = softButton(catName + "   (" + cat.optInt("total_count",
                    cat.optInt("product_count", 0)) + " items)");
            item.setGravity(Gravity.CENTER_VERTICAL);
            if (catName.equals(editorFolder)) styleChoiceButton(item, true);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    editorFolder = catName;
                    editorFolderSection = editorSection;
                    root.removeView(overlay);
                    if (onPicked != null) onPicked.run();
                }
            });
            list.addView(item, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        }
        if (shown == 0) {
            list.addView(text("Is section mein abhi koi folder nahi hai. Naya folder banao.",
                    14, cMuted, false));
        }
        listScroll.addView(list);
        box.addView(listScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
        Button createNew = primaryButton("+  Create New Folder");
        createNew.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                root.removeView(overlay);
                createFolderDialog(editorSection, new FolderCallback() {
                    @Override public void onCreated(String name, String section) {
                        editorFolder = name;
                        editorFolderSection = section;
                        editorSection = section;
                        if (onPicked != null) onPicked.run();
                    }
                });
            }
        });
        box.addView(createNew, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        Button cancel = softButton("Cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(overlay); }
        });
        box.addView(cancel, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        p.setMargins(dp(26), 0, dp(26), 0);
        overlay.addView(box, p);
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        popIn(box);
    }

    private void updateEditorFolderButton() {
        if (editorFolderButton == null) return;
        editorFolderButton.setText(editorFolder.isEmpty()
                ? "Select Folder  >" : editorFolder + "  >");
    }

    // ================= products =================
    private void renderProducts() {
        if (stockFilter != null) {
            Button back = softButton("<  All Products");
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    stockFilter = null;
                    renderTab(false);
                }
            });
            contentBox.addView(back, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
            contentBox.addView(heading("low".equals(stockFilter) ? "Low Stock" : "Out of Stock"));
            contentBox.addView(subHeading("low".equals(stockFilter)
                    ? "Only 1-5 pieces left. Tap any product to update stock."
                    : "Stock is finished. Tap any product to restock it."));
        } else if (categoryFilter != null) {
            Button back = softButton("<  All Folders");
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    categoryFilter = null;
                    showMain("folders");
                }
            });
            contentBox.addView(back, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
            contentBox.addView(heading(categoryFilter));
            contentBox.addView(subHeading("Products inside this category folder."));
        } else {
            contentBox.addView(heading("Products"));
            contentBox.addView(subHeading(products.size()
                    + " products in your store. Tap any product to edit it."));
        }

        LinearLayout searchRow = row();
        FrameLayout searchIconWrap = new FrameLayout(this);
        searchIconWrap.setBackground(rounded(cSoft, 20));
        squircleClip(searchIconWrap, 20);
        IconView searchIcon = new IconView(this, IconView.SEARCH,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        searchIconWrap.addView(searchIcon,
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        searchRow.addView(searchIconWrap, lp(dp(50), dp(50)));
        final EditText search = input("Search products or Order ID", InputType.TYPE_CLASS_TEXT);
        search.setText(productSearch);
        search.setSelection(productSearch.length());
        LinearLayout.LayoutParams searchP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchP.weight = 1;
        searchP.setMargins(dp(10), 0, 0, 0);
        searchRow.addView(search, searchP);
        contentBox.addView(searchRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));

        final String[][] sectionOptions = {{"all", "All"}, {"product", "Products"}, {"decoration", "Decoration"}};
        LinearLayout sectionChips = row();
        for (int i = 0; i < sectionOptions.length; i++) {
            final String value = sectionOptions[i][0];
            Button chip = softButton(sectionOptions[i][1]);
            chip.setTextSize(14);
            styleChoiceButton(chip, value.equals(sectionFilter));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sectionFilter = value;
                    renderTab(false);
                }
            });
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1;
            cp.setMargins(dp(i == 0 ? 0 : 4), 0, dp(i == sectionOptions.length - 1 ? 0 : 4), 0);
            sectionChips.addView(chip, cp);
        }
        contentBox.addView(sectionChips, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));

        // Sort chips
        final String[][] sortOptions = {
                {"newest", "Newest"}, {"price_low", "Price: Low"}, {"price_high", "Price: High"},
                {"stock_low", "Stock: Low"}, {"name", "Name A-Z"}};
        HorizontalScrollView sortScroll = new HorizontalScrollView(this);
        sortScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sortChips = row();
        for (int i = 0; i < sortOptions.length; i++) {
            final String value = sortOptions[i][0];
            Button chip = softButton(sortOptions[i][1]);
            chip.setTextSize(12);
            chip.setPadding(dp(13), dp(8), dp(13), dp(8));
            styleChoiceButton(chip, value.equals(sortMode));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sortMode = value;
                    renderTab(false);
                }
            });
            sortChips.addView(chip, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 8, 0));
        }
        sortScroll.addView(sortChips);
        contentBox.addView(sortScroll, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));

        Button add = primaryButton("+  Add New Product");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditor(null); }
        });
        contentBox.addView(add, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        final String draftJson = prefs.getString("product_draft", "");
        if (!draftJson.isEmpty()) {
            LinearLayout draftRow = row();
            Button resumeDraft = softButton("Continue Product Draft");
            resumeDraft.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { resumeProductDraft(); }
            });
            LinearLayout.LayoutParams rp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.weight = 1;
            draftRow.addView(resumeDraft, rp);
            Button deleteDraft = softButton("Delete Draft");
            deleteDraft.setTextColor(cRed);
            deleteDraft.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    prefs.edit().remove("product_draft").apply();
                    toast("Draft deleted.");
                    renderTab(false);
                }
            });
            LinearLayout.LayoutParams delP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            delP.weight = 1;
            delP.setMargins(dp(10), 0, 0, 0);
            draftRow.addView(deleteDraft, delP);
            contentBox.addView(draftRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        }

        final LinearLayout listBox = column();
        contentBox.addView(listBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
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
        List<JSONObject> filtered = new ArrayList<>();
        for (JSONObject p : products) {
            if (categoryFilter != null && !categoryFilter.equals(p.optString("category", ""))) continue;
            if (!"all".equals(sectionFilter)
                    && !sectionFilter.equals(p.optString("section", "product"))) continue;
            if (stockFilter != null) {
                if (!"active".equals(p.optString("status", "active"))) continue;
                int st = p.optInt("stock", 0);
                if ("low".equals(stockFilter) && (st < 1 || st > 5)) continue;
                if ("out".equals(stockFilter) && st != 0) continue;
            }
            if (!q.isEmpty()) {
                String hay = (p.optString("name", "") + " " + p.optString("category", "")
                        + " " + p.optString("sku", "")).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            filtered.add(p);
        }
        if ("price_low".equals(sortMode)) {
            Collections.sort(filtered, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return a.optInt("price", 0) - b.optInt("price", 0);
                }
            });
        } else if ("price_high".equals(sortMode)) {
            Collections.sort(filtered, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return b.optInt("price", 0) - a.optInt("price", 0);
                }
            });
        } else if ("stock_low".equals(sortMode)) {
            Collections.sort(filtered, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return a.optInt("stock", 0) - b.optInt("stock", 0);
                }
            });
        } else if ("name".equals(sortMode)) {
            Collections.sort(filtered, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return a.optString("name", "").compareToIgnoreCase(b.optString("name", ""));
                }
            });
        }
        for (JSONObject p : filtered) {
            listBox.addView(productRow(p), lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
        }
        if (filtered.isEmpty()) listBox.addView(emptyCard(stockFilter != null ? ("low".equals(stockFilter) ? "No low stock products. Stock is healthy." : "Nothing is out of stock. All good.") : "No products found."));
    }

    private View productRow(final JSONObject p) {
        LinearLayout card = row();
        card.setBackground(cardBg());
        elevate(card, 2);
        card.setPadding(dp(10), dp(10), dp(12), dp(10));
        final ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        squircleClip(img, 24);
        loadImage(img, p.optString("image_data", ""));
        pressable(img);
        img.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showPhotoFullscreen(p.optString("image_data", ""),
                        p.optString("name", "Product") + "  -  " + money(p.optInt("price", 0)));
            }
        });
        card.addView(img, lp(dp(74), dp(74)));

        LinearLayout info = column();
        info.setPadding(dp(12), 0, 0, 0);
        TextView name = text(p.optString("name", "Product"), 16, cText, true);
        name.setMaxLines(2);
        info.addView(name);
        String sku = p.optString("sku", "");
        TextView catLine = text(p.optString("category", "")
                + (sku.isEmpty() ? "" : "  -  Order ID: " + sku), 12, cMuted, false);
        catLine.setMaxLines(1);
        catLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(catLine);
        LinearLayout priceRow = row();
        priceRow.setPadding(0, dp(4), 0, 0);
        priceRow.addView(text(money(p.optInt("price", 0)), 16,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true));
        int mrp = p.optInt("mrp", 0);
        if (mrp > p.optInt("price", 0)) {
            TextView mrpView = text("  " + money(mrp), 13, cMuted, false);
            mrpView.setPaintFlags(mrpView.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            priceRow.addView(mrpView);
            int off = Math.round(100f * (mrp - p.optInt("price", 0)) / mrp);
            TextView offView = text("  " + off + "% off", 12, cGreen, true);
            priceRow.addView(offView);
        }
        info.addView(priceRow);
        boolean active = "active".equals(p.optString("status", "active"));
        int stock = p.optInt("stock", 0);
        String stockText = stock <= 0 ? "Out of stock" : (stock <= 5 ? "Low stock: " + stock : "Stock: " + stock);
        info.addView(text((active ? "Active" : "Inactive") + "  -  " + stockText, 12,
                !active ? cRed : (stock <= 5 ? cAmber : cGreen), true));
        boolean isDecoration = "decoration".equals(p.optString("section", "product"));
        TextView sectionBadge = text(isDecoration ? "Decoration" : "Product", 11,
                isDecoration ? Color.WHITE : cPrimaryDark, true);
        sectionBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        sectionBadge.setBackground(isDecoration ? gradient(cAccent, cPrimaryDark, 999) : rounded(cSoft, 999));
        LinearLayout badgeRow = row();
        badgeRow.setPadding(0, dp(5), 0, 0);
        badgeRow.addView(sectionBadge, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        info.addView(badgeRow);
        LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.weight = 1;
        card.addView(info, ip);

        LinearLayout side = column();
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout shareBtn = new FrameLayout(this);
        shareBtn.setBackground(rounded(cSoft, 20));
        squircleClip(shareBtn, 20);
        pressable(shareBtn);
        IconView shareIcon = new IconView(this, IconView.SHARE,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        shareBtn.addView(shareIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareProduct(p); }
        });
        side.addView(shareBtn, lp(dp(40), dp(40)));
        IconView chev = new IconView(this, IconView.CHEVRON, cMuted);
        side.addView(chev, lpMargins(dp(20), dp(20), 0, 8, 0, 0));
        card.addView(side, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pressable(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditor(p); }
        });
        return card;
    }

    private void shareProduct(JSONObject p) {
        String msg = "A1 Gifts & Decor\n" + p.optString("name", "Product")
                + "\nPrice: " + money(p.optInt("price", 0))
                + (p.optString("sku", "").isEmpty() ? "" : "\nOrder ID: " + p.optString("sku", ""))
                + "\nShop here: https://aonegiftsanddecor.pages.dev/";
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/?text=" + Uri.encode(msg)));
            startActivity(intent);
        } catch (Exception e) {
            try {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, msg);
                startActivity(Intent.createChooser(share, "Share product"));
            } catch (Exception e2) {
                toast("Sharing is not available on this phone.");
            }
        }
    }


    // ================= orders =================
    private void renderOrders() {
        contentBox.addView(heading("Orders"));
        contentBox.addView(subHeading(orders.size() + " website orders, newest first."));
        LinearLayout searchRow = row();
        FrameLayout searchIconWrap = new FrameLayout(this);
        searchIconWrap.setBackground(rounded(cSoft, 20));
        squircleClip(searchIconWrap, 20);
        IconView searchIcon = new IconView(this, IconView.SEARCH,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        searchIconWrap.addView(searchIcon,
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        searchRow.addView(searchIconWrap, lp(dp(50), dp(50)));
        final EditText search = input("Search customer name, mobile or order code",
                InputType.TYPE_CLASS_TEXT);
        search.setText(orderSearch);
        search.setSelection(orderSearch.length());
        LinearLayout.LayoutParams searchP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchP.weight = 1;
        searchP.setMargins(dp(10), 0, 0, 0);
        searchRow.addView(search, searchP);
        contentBox.addView(searchRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
        final LinearLayout listBox = column();
        contentBox.addView(listBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        fillOrderList(listBox);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                orderSearch = s.toString();
                fillOrderList(listBox);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void fillOrderList(final LinearLayout listBox) {
        listBox.removeAllViews();
        if (orders.isEmpty()) {
            listBox.addView(emptyCard("No website orders yet. When a customer places an order from the website, it will appear here."));
            return;
        }
        String q = orderSearch.trim().toLowerCase();
        int shown = 0;
        for (final JSONObject o : orders) {
            if (o == null) continue;
            String hay = (o.optString("customer_name", "") + " "
                    + o.optString("customer_mobile", "") + " "
                    + o.optString("code", "")).toLowerCase();
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            LinearLayout card = column();
            card.setBackground(cardBg());
            elevate(card, 3);
            card.setPadding(dp(18), dp(14), dp(18), dp(16));
            card.addView(text(o.optString("customer_name", "Customer"), 17, cText, true));
            card.addView(text(o.optString("code", "") + "  -  " + o.optString("created_at", ""), 12, cMuted, false));
            JSONArray items = o.optJSONArray("items");
            final boolean expanded = expandedOrders.contains(o.optString("code", ""));
            if (items != null) {
                int limit = expanded ? items.length() : Math.min(5, items.length());
                for (int i = 0; i < limit; i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it == null) continue;
                    LinearLayout rowItem = row();
                    rowItem.setPadding(0, dp(8), 0, 0);
                    ImageView thumb = new ImageView(this);
                    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    thumb.setBackground(rounded(cSoft, 14));
                    squircleClip(thumb, 14);
                    loadImage(thumb, it.optString("image_data", ""));
                    rowItem.addView(thumb, lp(dp(52), dp(52)));
                    LinearLayout info = column();
                    info.setPadding(dp(12), 0, 0, 0);
                    info.addView(text(it.optString("name", "Product"), 14, cText, true));
                    info.addView(text("Order ID: " + it.optString("sku", "") + "  -  Qty " + it.optInt("qty", 1), 12, cMuted, false));
                    rowItem.addView(info);
                    card.addView(rowItem);
                }
            }
            if (items != null && items.length() > 5) {
                Button viewMore = softButton(expanded ? "View Less"
                        : "View More (" + (items.length() - 5) + " more items)");
                viewMore.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String code = o.optString("code", "");
                        if (expandedOrders.contains(code)) expandedOrders.remove(code);
                        else expandedOrders.add(code);
                        fillOrderList(listBox);
                    }
                });
                card.addView(viewMore, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            }
            card.addView(text("Total: " + money(o.optInt("total", 0)), 16, cPrimaryDark, true),
                    lpMargins(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            final String mobile = o.optString("customer_mobile", "");
            LinearLayout actions = row();
            Button call = softButton("Call Customer");
            call.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:+91" + mobile))); }
                    catch (Exception e) { toast("Calling is not available."); }
                }
            });
            LinearLayout.LayoutParams ap = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT); ap.weight = 1;
            actions.addView(call, ap);
            Button wa = softButton("WhatsApp");
            wa.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/91" + mobile))); }
                    catch (Exception e) { toast("WhatsApp is not available."); }
                }
            });
            LinearLayout.LayoutParams wp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT); wp.weight = 1; wp.setMargins(dp(10), 0, 0, 0);
            actions.addView(wa, wp);
            card.addView(actions, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
            Button viewFull = softButton("View Full");
            viewFull.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://aonegiftsanddecor.pages.dev/order?code="
                                    + o.optString("code", "")))); }
                    catch (Exception e) { toast("Browser is not available."); }
                }
            });
            card.addView(viewFull, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            Button deleteOrder = softButton("Delete Order");
            deleteOrder.setTextColor(cRed);
            deleteOrder.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmDialog("Delete order?", "Delete order " + o.optString("code", "") + "?", "Delete",
                            new Runnable() {
                                @Override public void run() {
                                    api("DELETE", "/api/admin/orders/" + o.optString("code", ""), null, new ApiCallback() {
                                        @Override public void onOk(JSONObject json) {
                                            orders.remove(o);
                                            toast("Order deleted.");
                                            renderTab(false);
                                        }
                                        @Override public void onError(String m, int c) { toast(m); }
                                    });
                                }
                            });
                }
            });
            card.addView(deleteOrder, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            listBox.addView(card, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        }
        if (shown == 0) {
            listBox.addView(emptyCard("No orders found. Try another customer name, mobile number or order code."));
        }
    }

    // ================= customers =================
    // Customers = registered WEBSITE customers (same as web admin),
    // with name/mobile search and WhatsApp contact.
    private void renderCustomers() {
        contentBox.addView(heading("Customers"));
        contentBox.addView(subHeading(customers.size()
                + " registered website customers."));
        if (monthlyPageOpen) {
            Button backMonthly = softButton("<  Back to Customers");
            backMonthly.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { monthlyPageOpen = false; renderTab(false); }
            });
            contentBox.addView(backMonthly, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
            contentBox.addView(monthlyLoginsCard(), lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
            return;
        }
        Button monthlyBtn = primaryButton("Monthly Logins  >");
        monthlyBtn.setTextSize(19);
        monthlyBtn.setPadding(dp(20), dp(18), dp(20), dp(18));
        monthlyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { monthlyPageOpen = true; renderTab(false); }
        });
        contentBox.addView(monthlyBtn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        LinearLayout searchRow = row();
        FrameLayout searchIconWrap = new FrameLayout(this);
        searchIconWrap.setBackground(rounded(cSoft, 20));
        squircleClip(searchIconWrap, 20);
        IconView searchIcon = new IconView(this, IconView.SEARCH,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
        searchIconWrap.addView(searchIcon,
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        searchRow.addView(searchIconWrap, lp(dp(50), dp(50)));
        final EditText search = input("Search customer name or mobile number",
                InputType.TYPE_CLASS_TEXT);
        search.setText(customerSearch);
        search.setSelection(customerSearch.length());
        LinearLayout.LayoutParams searchP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchP.weight = 1;
        searchP.setMargins(dp(10), 0, 0, 0);
        searchRow.addView(search, searchP);
        contentBox.addView(searchRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
        final LinearLayout listBox = column();
        contentBox.addView(listBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        fillCustomerList(listBox);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                customerSearch = s.toString();
                fillCustomerList(listBox);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void fillCustomerList(LinearLayout listBox) {
        listBox.removeAllViews();
        String q = customerSearch.trim().toLowerCase();
        int shown = 0;
        for (final JSONObject c : customers) {
            String hay = (c.optString("name", "") + " " + c.optString("mobile", ""))
                    .toLowerCase();
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            LinearLayout card = row();
            card.setBackground(cardBg());
            elevate(card, 2);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            TextView avatar = text(initials(c.optString("name", "")), 17, Color.WHITE, true);
            avatar.setGravity(Gravity.CENTER);
            GradientDrawable av = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{cAccent, cPrimaryDark});
            av.setShape(GradientDrawable.OVAL);
            avatar.setBackground(av);
            card.addView(avatar, lp(dp(52), dp(52)));
            LinearLayout info = column();
            info.setPadding(dp(12), 0, 0, 0);
            TextView custName = text(c.optString("name", "Customer"), 16, cText, true);
            custName.setMaxLines(1);
            custName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(custName);
            String mobileText = c.optString("mobile", "");
            TextView custMobile = text(mobileText.isEmpty() ? "" : "+91 " + mobileText,
                    13, cMuted, false);
            custMobile.setMaxLines(1);
            custMobile.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(custMobile);
            String created = c.optString("created_at", "");
            if (created.length() >= 10) {
                info.addView(text("Registered " + created.substring(0, 10), 12, cMuted, false));
            }
            LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.weight = 1;
            card.addView(info, ip);
            Button wa = softButton("WhatsApp");
            wa.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String mobile = c.optString("mobile", "").replaceAll("[^0-9]", "");
                    if (mobile.length() == 10) mobile = "91" + mobile;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://wa.me/" + mobile)));
                    } catch (Exception e) {
                        toast("WhatsApp is not available on this phone.");
                    }
                }
            });
            card.addView(wa, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            listBox.addView(card, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 10));
        }
        if (shown == 0) {
            listBox.addView(emptyCard(customers.isEmpty()
                    ? "No website customers yet. Registered customers will appear here."
                    : "No customer found. Try another name or mobile number."));
        }
    }


    private String monthKeyIst(int monthsAgo) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"));
        cal.add(Calendar.MONTH, -monthsAgo);
        return String.format(Locale.US, "%04d-%02d",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1);
    }

    /** Monthly Logins card (Customers tab): This Month / Previous Month. */
    private View monthlyLoginsCard() {
        LinearLayout monthly = column();
        monthly.setBackground(cardBg());
        elevate(monthly, 3);
        monthly.setPadding(dp(20), dp(10), dp(20), dp(18));
        monthly.addView(label("Monthly Logins"));
        monthly.addView(text("Website customer sign-ins and new registrations for the selected month.",
                13, cMuted, false));
        LinearLayout chips = row();
        String[][] options = {{"this", "This Month"}, {"previous", "Previous Month"}};
        for (int i = 0; i < options.length; i++) {
            final String value = options[i][0];
            Button chip = softButton(options[i][1]);
            chip.setTextSize(14);
            styleChoiceButton(chip, value.equals(monthlyLoginPeriod));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    monthlyLoginPeriod = value;
                    renderTab(false);
                }
            });
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1;
            cp.setMargins(dp(i == 0 ? 0 : 4), 0, dp(i == options.length - 1 ? 0 : 4), 0);
            chips.addView(chip, cp);
        }
        monthly.addView(chips, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 4));
        String key = monthKeyIst("previous".equals(monthlyLoginPeriod) ? 1 : 0);
        // Prominent heading naming the month on display; re-rendered on chip toggle.
        TextView monthHeading = text(monthLabel(key), 26,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
        monthly.addView(monthHeading, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        JSONObject found = null;
        for (JSONObject m : monthlyLogins) {
            if (key.equals(m.optString("month", ""))) { found = m; break; }
        }
        JSONArray custArr = found == null ? null : found.optJSONArray("customers");
        if (found == null || custArr == null || custArr.length() == 0) {
            TextView empty = text("No customer logins in this month."
                    + " Website customer sign-ins and new registrations will appear here."
                    + " Counting starts from the day this update is published.",
                    14, cMuted, false);
            monthly.addView(empty, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        } else {
            int total = found.optInt("total", 0);
            int signIns = found.optInt("logins", 0);
            int registrations = found.optInt("registrations", 0);
            int unique = found.optInt("unique_customers", custArr.length());
            TextView summary = text(total + " total  \u00b7  " + signIns
                    + (signIns == 1 ? " sign-in" : " sign-ins") + "  \u00b7  "
                    + registrations + (registrations == 1 ? " new registration" : " new registrations")
                    + "  \u00b7  " + unique + (unique == 1 ? " customer" : " customers"),
                    14, dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
            monthly.addView(summary, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 8));
            for (int i = 0; i < custArr.length(); i++) {
                JSONObject c = custArr.optJSONObject(i);
                if (c == null) continue;
                LinearLayout custRow = row();
                custRow.setPadding(0, dp(7), 0, dp(7));
                LinearLayout custInfo = column();
                String name = c.optString("name", "Customer");
                String masked = c.optString("mobile_masked", "");
                custInfo.addView(text(masked.isEmpty() ? name : name + "  " + masked,
                        14, cText, true));
                int n = c.optInt("logins", 0);
                int reg = c.optInt("registrations", 0);
                custInfo.addView(text(n + (n == 1 ? " sign-in" : " sign-ins")
                        + (reg > 0 ? "  \u00b7  " + reg + " new registration" : ""),
                        13, cMuted, false));
                LinearLayout.LayoutParams cip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                cip.weight = 1;
                custRow.addView(custInfo, cip);
                int custTotal = c.optInt("total", 0);
                TextView custTotalView = text(custTotal + " total", 14, cPrimaryDark, true);
                custTotalView.setGravity(Gravity.END);
                custRow.addView(custTotalView, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                monthly.addView(custRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
            }
        }
        return monthly;
    }

    // ================= in-app updates (GitHub Releases) =================
    // Checks the fixed GitHub release, compares the version in the
    // release name with APP_VERSION, downloads the APK asset with
    // progress, verifies it, and hands it to the Android package
    // installer through UpdateFileProvider. All failures are graceful:
    // a silent startup check never shows an error dialog.

    private void setUpdateStatus(String status) {
        updateStatus = status;
        if (updateStatusView != null) {
            try { updateStatusView.setText(status); } catch (Exception ignored) { }
        }
    }

    /** Numeric dotted-version compare: >0 if a is newer than b. */
    private static int compareVersions(String a, String b) {
        if (a == null) return -1;
        if (b == null) return 1;
        String[] pa = a.trim().split("\\.");
        String[] pb = b.trim().split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = 0, vb = 0;
            try { if (i < pa.length) va = Integer.parseInt(pa[i].replaceAll("[^0-9]", "")); }
            catch (Exception ignored) { }
            try { if (i < pb.length) vb = Integer.parseInt(pb[i].replaceAll("[^0-9]", "")); }
            catch (Exception ignored) { }
            if (va != vb) return va > vb ? 1 : -1;
        }
        return 0;
    }

    /** Extract "5.8" from a release name like "A1 Gifts & Decor v5.8". */
    private static String parseReleaseVersion(String releaseName) {
        if (releaseName == null) return null;
        Matcher m = Pattern.compile("(?i)\\bv\\s*(\\d+(?:\\.\\d+)+)").matcher(releaseName);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(\\d+(?:\\.\\d+)+)").matcher(releaseName);
        if (m.find()) return m.group(1);
        return null;
    }

    /** GET with manual redirect following (GitHub asset URLs redirect). */
    private HttpURLConnection openGet(String urlStr, boolean githubApi) throws IOException {
        String current = urlStr;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "A1DecorationAdmin/" + APP_VERSION);
            if (githubApi) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirect without location");
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new IOException("HTTP " + code);
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private void checkForUpdates(final boolean manual) {
        if (updateDownloading) {
            if (manual) toast("An update is already downloading.");
            return;
        }
        if (updateChecking) {
            if (manual) toast("Already checking for updates...");
            return;
        }
        updateChecking = true;
        setUpdateStatus("Checking for updates...");
        io.execute(new Runnable() {
            @Override public void run() {
                String remoteVersion = null;
                String downloadUrl = null;
                long assetSize = -1;
                String failure = null;
                HttpURLConnection conn = null;
                try {
                    conn = openGet(UPDATE_API_URL, true);
                    InputStream is = conn.getInputStream();
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    is.close();
                    JSONObject release = new JSONObject(
                            new String(bos.toByteArray(), StandardCharsets.UTF_8));
                    remoteVersion = parseReleaseVersion(release.optString("name", ""));
                    if (remoteVersion == null) {
                        remoteVersion = parseReleaseVersion(release.optString("tag_name", ""));
                    }
                    JSONArray assets = release.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject asset = assets.optJSONObject(i);
                            if (asset != null
                                    && UPDATE_ASSET_NAME.equals(asset.optString("name", ""))) {
                                downloadUrl = asset.optString("browser_download_url", "");
                                assetSize = asset.optLong("size", -1);
                                break;
                            }
                        }
                    }
                    if (remoteVersion == null) failure = "version";
                    else if (compareVersions(remoteVersion, APP_VERSION) > 0
                            && (downloadUrl == null || downloadUrl.isEmpty())) {
                        failure = "asset";
                    }
                } catch (Exception e) {
                    failure = "network";
                } finally {
                    if (conn != null) conn.disconnect();
                }
                final String fVersion = remoteVersion;
                final String fUrl = downloadUrl;
                final long fSize = assetSize;
                final String fFailure = failure;
                main.post(new Runnable() {
                    @Override public void run() {
                        updateChecking = false;
                        if (fFailure != null) {
                            setUpdateStatus("Could not check for updates. "
                                    + "Check your internet connection and try again.");
                            if (manual) toast("Could not check for updates. "
                                    + "Check your internet connection.");
                            return;
                        }
                        if (compareVersions(fVersion, APP_VERSION) > 0) {
                            setUpdateStatus("Update available: v" + fVersion
                                    + " (current version v" + APP_VERSION + ").");
                            showUpdateAvailableDialog(fVersion, fUrl, fSize);
                        } else {
                            setUpdateStatus("You're up to date. Current version: v"
                                    + APP_VERSION + ".");
                            if (manual) toast("You're up to date (v" + APP_VERSION + ").");
                        }
                    }
                });
            }
        });
    }

    private void showUpdateAvailableDialog(final String version, final String url,
                                           final long size) {
        if (root == null) return;
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(text("Update available v" + version, 19, cText, true));
        StringBuilder msg = new StringBuilder();
        msg.append("A new version of A1 Gifts & Decor is available.\n\n");
        msg.append("Current version: v").append(APP_VERSION).append("\n");
        msg.append("New version: v").append(version);
        if (size > 0) {
            msg.append("\nDownload size: about ")
               .append(String.format(Locale.US, "%.0f MB", size / 1048576.0));
        }
        msg.append("\n\nThe update will download in the app, then Android "
                + "will ask you to confirm the installation.");
        TextView msgView = text(msg.toString(), 15, cMuted, false);
        msgView.setPadding(0, dp(8), 0, dp(18));
        box.addView(msgView);
        Button download = primaryButton("Download & Install");
        download.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                root.removeView(overlay);
                if (backOverlay == overlay) backOverlay = null;
                downloadAndInstallUpdate(version, url, size);
            }
        });
        box.addView(download, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        Button later = softButton("Later");
        later.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (backOverlay == overlay) backOverlay = null;
                overlay.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
                    @Override public void run() { root.removeView(overlay); }
                }).start();
            }
        });
        box.addView(later, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        p.setMargins(dp(30), 0, dp(30), 0);
        overlay.addView(box, p);
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setAlpha(0f);
        box.setTranslationY(dp(56));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(420).setInterpolator(new OvershootInterpolator(1.5f)).start();
    }

    private void showUpdateProgress(String version) {
        hideUpdateProgress();
        final FrameLayout overlay = new FrameLayout(this);
        updateProgressOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(text("Downloading update v" + version, 19, cText, true));
        updateProgressText = text("Starting download... 0%", 15, cMuted, false);
        updateProgressText.setPadding(0, dp(8), 0, dp(12));
        box.addView(updateProgressText);
        updateProgressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        updateProgressBar.setMax(100);
        updateProgressBar.setProgress(0);
        styleProgress(updateProgressBar);
        box.addView(updateProgressBar, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)));
        Button cancel = softButton("Cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                updateDownloadCancelled = true;
                if (updateProgressText != null) {
                    updateProgressText.setText("Cancelling download...");
                }
            }
        });
        box.addView(cancel, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        p.setMargins(dp(30), 0, dp(30), 0);
        overlay.addView(box, p);
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setAlpha(0f);
        box.setTranslationY(dp(40));
        box.animate().alpha(1f).translationY(0f).setDuration(320)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private void hideUpdateProgress() {
        if (updateProgressOverlay != null) {
            if (updateProgressOverlay.getParent() == root) {
                root.removeView(updateProgressOverlay);
            }
            updateProgressOverlay = null;
            updateProgressBar = null;
            updateProgressText = null;
        }
    }

    private void downloadAndInstallUpdate(final String version, final String url,
                                          final long expectedSize) {
        if (updateDownloading) return;
        updateDownloading = true;
        updateDownloadCancelled = false;
        setUpdateStatus("Downloading update v" + version + "...");
        showUpdateProgress(version);
        io.execute(new Runnable() {
            @Override public void run() {
                File partFile = null;
                String failure = null;
                boolean cancelled = false;
                HttpURLConnection conn = null;
                try {
                    File dir = new File(getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    partFile = new File(dir, UPDATE_ASSET_NAME + ".part");
                    conn = openGet(url, false);
                    long total = expectedSize > 0 ? expectedSize : conn.getContentLengthLong();
                    InputStream is = conn.getInputStream();
                    FileOutputStream fos = new FileOutputStream(partFile);
                    byte[] buf = new byte[65536];
                    long downloaded = 0;
                    int lastPercent = -1;
                    int n;
                    try {
                        while ((n = is.read(buf)) > 0) {
                            if (updateDownloadCancelled) {
                                cancelled = true;
                                break;
                            }
                            fos.write(buf, 0, n);
                            downloaded += n;
                            final int percent = total > 0
                                    ? (int) Math.min(100, downloaded * 100 / total) : -1;
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                final long fDownloaded = downloaded;
                                final long fTotal = total;
                                main.post(new Runnable() {
                                    @Override public void run() {
                                        if (updateProgressBar != null && percent >= 0) {
                                            updateProgressBar.setProgress(percent);
                                        }
                                        if (updateProgressText != null) {
                                            String text = percent >= 0
                                                    ? "Downloading... " + percent + "%"
                                                    : "Downloading...";
                                            text += "  (" + String.format(Locale.US,
                                                    "%.0f MB", fDownloaded / 1048576.0);
                                            if (fTotal > 0) {
                                                text += " of " + String.format(Locale.US,
                                                        "%.0f MB", fTotal / 1048576.0);
                                            }
                                            text += ")";
                                            updateProgressText.setText(text);
                                        }
                                    }
                                });
                            }
                        }
                    } finally {
                        try { fos.close(); } catch (Exception ignored) { }
                        try { is.close(); } catch (Exception ignored) { }
                    }
                    if (cancelled) {
                        partFile.delete();
                    } else {
                        if (expectedSize > 0 && partFile.length() != expectedSize) {
                            throw new IOException("Download incomplete: expected "
                                    + expectedSize + " bytes, got " + partFile.length());
                        }
                        // Verify it really is a newer build of this app
                        // before handing anything to the installer.
                        android.content.pm.PackageInfo info = getPackageManager()
                                .getPackageArchiveInfo(partFile.getAbsolutePath(), 0);
                        if (info == null || !getPackageName().equals(info.packageName)) {
                            throw new IOException("Downloaded file is not this app");
                        }
                        if (info.versionCode <= APP_VERSION_CODE) {
                            throw new IOException("Downloaded build is not newer");
                        }
                        File finalFile = new File(dir, UPDATE_ASSET_NAME);
                        if (finalFile.exists()) finalFile.delete();
                        if (!partFile.renameTo(finalFile)) {
                            throw new IOException("Could not save the update");
                        }
                        pendingInstallFile = finalFile;
                        pendingInstallVersion = version;
                    }
                } catch (Exception e) {
                    failure = e.getMessage();
                    if (partFile != null && partFile.exists()) partFile.delete();
                } finally {
                    if (conn != null) conn.disconnect();
                }
                final boolean fCancelled = cancelled;
                final String fFailure = failure;
                main.post(new Runnable() {
                    @Override public void run() {
                        updateDownloading = false;
                        hideUpdateProgress();
                        if (fCancelled) {
                            setUpdateStatus("Update download cancelled. "
                                    + "Current version: v" + APP_VERSION + ".");
                            toast("Update download cancelled.");
                        } else if (fFailure != null) {
                            setUpdateStatus("Update download failed. Check your "
                                    + "internet connection and try again.");
                            toast("Update download failed. Please try again.");
                        } else {
                            setUpdateStatus("Update v" + version
                                    + " downloaded. Opening installer...");
                            launchInstaller(pendingInstallFile, version);
                        }
                    }
                });
            }
        });
    }

    private boolean canInstallPackages() {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return getPackageManager().canRequestPackageInstalls();
        } catch (Exception e) {
            return false;
        }
    }

    private void launchInstaller(final File apkFile, final String version) {
        if (apkFile == null || !apkFile.exists()) {
            toast("Downloaded update not found. Please check for updates again.");
            setUpdateStatus("Downloaded update not found. Tap Check for Updates.");
            return;
        }
        pendingInstallFile = apkFile;
        if (version != null) pendingInstallVersion = version;
        if (!canInstallPackages()) {
            // Android 8+: this app needs the per-app "install unknown
            // apps" permission before the installer will open.
            confirmDialog("Allow app installs?",
                    "Android needs your permission before A1 Gifts & Decor "
                            + "can install its own update. Tap Open Settings, turn on "
                            + "\"Allow from this source\", then come back - the "
                            + "installer will open automatically.",
                    "Open Settings", new Runnable() {
                        @Override public void run() {
                            awaitingInstallPermission = true;
                            try {
                                Intent intent = new Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + getPackageName()));
                                startActivity(intent);
                            } catch (Exception e) {
                                awaitingInstallPermission = false;
                                try {
                                    startActivity(new Intent(
                                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES));
                                    awaitingInstallPermission = true;
                                } catch (Exception e2) {
                                    toast("Could not open Settings. Allow installs for "
                                            + "this app in Android Settings > Apps.");
                                }
                            }
                        }
                    });
            return;
        }
        try {
            Uri uri = new Uri.Builder()
                    .scheme("content")
                    .authority(UPDATE_PROVIDER_AUTHORITY)
                    .appendPath("updates")
                    .appendPath(apkFile.getName())
                    .build();
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.setClipData(ClipData.newRawUri("", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
            setUpdateStatus("Installer opened for update v"
                    + (version == null ? "" : version)
                    + ". Confirm the installation to finish updating.");
        } catch (Exception e) {
            toast("Could not open the installer. Please try again.");
            setUpdateStatus("Could not open the installer. Tap Install Downloaded "
                    + "Update in Settings to try again.");
        }
    }

    // ================= settings =================
    private void renderSettings() {
        contentBox.addView(heading("Settings"));
        contentBox.addView(subHeading("Account and app preferences."));

        LinearLayout account = column();
        account.setBackground(cardBg());
        elevate(account, 3);
        account.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout head = row();
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap logoBmp = assetBitmap("mascot/settings.png", 3);
        if (logoBmp != null) avatar.setImageBitmap(logoBmp);
        else try { avatar.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        avatar.setBackground(rounded(Color.parseColor("#FFD6EC"), 22));
        squircleClip(avatar, 22);
        head.addView(avatar, lp(dp(58), dp(58)));
        LinearLayout info = column();
        info.setPadding(dp(14), 0, 0, 0);
        info.addView(text(displayName(), 19, cText, true));
        info.addView(text(accountType() + " Account", 13, cMuted, false));
        head.addView(info);
        account.addView(head);
        account.addView(detailRow("Account Type", accountType()));
        account.addView(detailRow("Store", "A1 Gifts & Decor"));
        account.addView(detailRow("Live Website", "aonegiftsanddecor.pages.dev"));
        account.addView(detailRow("Access", isDeveloper() ? "Developer Access" : "Owner Access"));
        contentBox.addView(account, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        Button changePasswordBtn = primaryButton("Change Password  >");
        changePasswordBtn.setTextSize(17);
        changePasswordBtn.setPadding(dp(20), dp(16), dp(20), dp(16));
        changePasswordBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                changePasswordOpen = !changePasswordOpen;
                renderTab(false);
            }
        });
        contentBox.addView(changePasswordBtn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        if (changePasswordOpen && isDeveloper()) {
            LinearLayout locked = column();
            locked.setBackground(cardBg());
            locked.setPadding(dp(20), dp(16), dp(20), dp(18));
            locked.addView(label("Change Password"));
            locked.addView(text("Developer password is locked for safety and cannot be changed from this panel. The Shop Owner can change the owner password from the owner account.", 14, cMuted, false));
            contentBox.addView(locked, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        }
        if (changePasswordOpen && !isDeveloper()) {
            LinearLayout security = column();
            security.setBackground(cardBg());
            elevate(security, 3);
            security.setPadding(dp(20), dp(10), dp(20), dp(18));
            security.addView(label("Change Password"));
            security.addView(text("Owner can change their own password here.",
                    13, cMuted, false));
            final EditText currentPass = input("Current password",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            security.addView(currentPass, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
            final EditText newPass = input("New password (at least 6 characters)",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            security.addView(newPass, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            final EditText confirmPass = input("Confirm new password",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            security.addView(confirmPass, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            final TextView passError = text("", 13, Color.parseColor("#D81B60"), false);
            security.addView(passError, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
            Button changePass = primaryButton("Change Password");
            changePass.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String current = currentPass.getText().toString();
                    String next = newPass.getText().toString();
                    String confirm = confirmPass.getText().toString();
                    if (current.isEmpty() || next.isEmpty() || confirm.isEmpty()) {
                        passError.setText("Fill all password fields.");
                        return;
                    }
                    if (next.length() < 6) {
                        passError.setText("New password must be at least 6 characters.");
                        return;
                    }
                    if (!next.equals(confirm)) {
                        passError.setText("New passwords do not match.");
                        return;
                    }
                    passError.setText("");
                    setLoading(true, "Changing password...");
                    JSONObject body = new JSONObject();
                    try {
                        body.put("current_password", current);
                        body.put("new_password", next);
                    } catch (Exception ignored) { }
                    api("POST", "/api/auth/change-password", body, new ApiCallback() {
                        @Override public void onOk(JSONObject json) {
                            setLoading(false, "");
                            String fresh = json.optString("token", "");
                            JSONObject u = json.optJSONObject("user");
                            if (!fresh.isEmpty()) token = fresh;
                            if (u != null) user = u;
                            prefs.edit().putString("token", token)
                                    .putString("user", user == null ? "" : user.toString()).apply();
                            currentPass.setText("");
                            newPass.setText("");
                            confirmPass.setText("");
                            toast("Password changed successfully.");
                        }
                        @Override public void onError(String message, int code) {
                            setLoading(false, "");
                            passError.setText(message);
                        }
                    });
                }
            });
            security.addView(changePass, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
            contentBox.addView(security, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        }

        LinearLayout appCard = column();
        appCard.setBackground(cardBg());
        elevate(appCard, 3);
        appCard.setPadding(dp(20), dp(10), dp(20), dp(18));
        appCard.addView(label("App Settings"));
        LinearLayout darkRow = row();
        LinearLayout darkInfo = column();
        darkInfo.addView(text("Dark Mode", 16, cText, true));
        darkInfo.addView(text("Easy on the eyes at night", 13, cMuted, false));
        LinearLayout.LayoutParams dip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        dip.weight = 1;
        darkRow.addView(darkInfo, dip);
        Switch darkSwitch = new Switch(this);
        styleSwitch(darkSwitch);
        darkSwitch.setChecked(dark);
        darkSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton button, boolean isChecked) {
                dark = isChecked;
                prefs.edit().putBoolean("dark", dark).apply();
                palette();
                showMain("settings", false);
            }
        });
        darkRow.addView(darkSwitch, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        appCard.addView(darkRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));

        Button openStore = softButton("Open Live Store");
        openStore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://aonegiftsanddecor.pages.dev/"))); }
                catch (Exception e) { toast("Could not open the store."); }
            }
        });
        appCard.addView(openStore, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
        Button refresh = softButton("Refresh Data");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshAll(true); }
        });
        appCard.addView(refresh, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        contentBox.addView(appCard, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        LinearLayout updateCard = column();
        updateCard.setBackground(cardBg());
        elevate(updateCard, 3);
        updateCard.setPadding(dp(20), dp(10), dp(20), dp(18));
        updateCard.addView(label("App Updates"));
        updateCard.addView(text("Current version: v" + APP_VERSION
                + " (" + APP_VERSION_CODE + ")", 16, cText, true));
        updateStatusView = text(updateStatus, 13, cMuted, false);
        updateCard.addView(updateStatusView, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));
        final boolean hasDownloadedUpdate = pendingInstallFile != null
                && pendingInstallFile.exists() && pendingInstallVersion != null
                && compareVersions(pendingInstallVersion, APP_VERSION) > 0;
        Button checkUpdates = primaryButton(hasDownloadedUpdate
                ? "Install Downloaded Update v" + pendingInstallVersion
                : "Check for Updates");
        checkUpdates.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (hasDownloadedUpdate) {
                    launchInstaller(pendingInstallFile, pendingInstallVersion);
                } else {
                    checkForUpdates(true);
                }
            }
        });
        updateCard.addView(checkUpdates, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        contentBox.addView(updateCard, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        Button signOut = primaryButton("Sign Out");
        signOut.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmSignOut(); }
        });
        contentBox.addView(signOut, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView version = text("A1 Gifts & Decor v" + APP_VERSION + " (Native)", 12, cMuted, false);
        version.setGravity(Gravity.CENTER);
        contentBox.addView(version, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
    }

    private String monthLabel(String month) {
        String[] names = {"January", "February", "March", "April", "May", "June",
                "July", "August", "September", "October", "November", "December"};
        try {
            String[] parts = month.split("-");
            int m = Integer.parseInt(parts[1]);
            if (m >= 1 && m <= 12) return names[m - 1] + " " + parts[0];
        } catch (Exception ignored) { }
        return month;
    }

    private View detailRow(String key, String value) {
        LinearLayout r = row();
        r.setPadding(0, dp(12), 0, dp(2));
        TextView k = text(key, 14, cMuted, false);
        LinearLayout.LayoutParams kp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        kp.weight = 1;
        r.addView(k, kp);
        TextView v = text(value, 14, cText, true);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams vp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.weight = 1.4f;
        r.addView(v, vp);
        return r;
    }

    private void confirmSignOut() {
        confirmDialog("Sign out?",
                "Are you sure you want to sign out of the admin panel?",
                "Sign Out", new Runnable() {
                    @Override public void run() {
                        api("POST", "/api/auth/logout", new JSONObject(), new ApiCallback() {
                            @Override public void onOk(JSONObject json) { finishSignOut(); }
                            @Override public void onError(String m, int c) { finishSignOut(); }
                        });
                    }
                });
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
        inMainShell = false;
        backOverlay = null;
        editingProduct = product;
        editorImageData = product != null ? product.optString("image_data", "") : "";
        editorMedia = new JSONArray();
        if (product != null) {
            JSONArray existingMedia = product.optJSONArray("media");
            if (existingMedia != null) {
                for (int i = 0; i < existingMedia.length(); i++) {
                    JSONObject m = existingMedia.optJSONObject(i);
                    if (m != null && !m.optString("src", "").isEmpty()) editorMedia.put(m);
                }
            }
            if (editorMedia.length() == 0 && !editorImageData.isEmpty()) {
                try { editorMedia.put(new JSONObject().put("type", "image").put("src", editorImageData)); }
                catch (Exception ignored) { }
            }
        }
        root.removeAllViews();
        FrameLayout shellWrap = new FrameLayout(this);
        shellWrap.setBackground(liveBaseGradient());
        ImageView editorBg = assetBackground(dark ? "bg/dark_premium.png" : "bg/tab_editor.png");
        editorBg.setAlpha(dark ? 0.65f : 0.52f);
        shellWrap.addView(editorBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addLiveBackground(shellWrap);
        LinearLayout shell = column();
        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        Button back = softButton("<  Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { leaveEditorWithDraftCheck(); }
        });
        header.addView(back, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = text(product == null ? "Add Product" : "Edit Product", 21, cText, true);
        title.setPadding(dp(14), 0, 0, 0);
        LinearLayout.LayoutParams titleP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleP.weight = 1;
        header.addView(title, titleP);
        if (product != null) {
            FrameLayout shareBtn = new FrameLayout(this);
            shareBtn.setBackground(rounded(cSoft, 20));
            squircleClip(shareBtn, 20);
            pressable(shareBtn);
            IconView shareIcon = new IconView(this, IconView.SHARE,
                    dark ? Color.parseColor("#FF9CCB") : cPrimaryDark);
            shareBtn.addView(shareIcon,
                    new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            shareBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { shareProduct(product); }
            });
            header.addView(shareBtn, lp(dp(48), dp(48)));
        }
        shell.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        noScrollBars(scroll);
        LinearLayout page = column();
        page.setPadding(dp(16), dp(6), dp(16), dp(72));

        FrameLayout previewWrap = new FrameLayout(this);
        editorPreview = new ImageView(this);
        editorPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        editorPreview.setBackground(rounded(cSoft, 28));
        squircleClip(editorPreview, 28);
        loadImage(editorPreview, editorImageData);
        previewWrap.addView(editorPreview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(232)));
        TextView zoomHint = text("Tap photo to view full screen", 11, Color.WHITE, true);
        zoomHint.setPadding(dp(10), dp(4), dp(10), dp(4));
        zoomHint.setBackground(rounded(Color.argb(150, 43, 18, 32), 999));
        FrameLayout.LayoutParams hintP = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintP.setMargins(0, 0, 0, dp(12));
        previewWrap.addView(zoomHint, hintP);
        elevate(previewWrap, 4, 28);
        page.addView(previewWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(232)));
        editorPreview.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showPhotoFullscreen(editorImageData,
                        product != null ? product.optString("name", "Product") : "New product photo");
            }
        });

        Button pick = softButton("Add Photos & Videos");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "Choose photos and videos"), REQ_PICK_PHOTO);
                } catch (Exception e) {
                    toast("No gallery app found on this phone.");
                }
            }
        });
        page.addView(pick, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        Button webEdit = primaryButton("Open Full Editor - Photos & Videos up to 100 MB");
        webEdit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openWebEditor(product != null ? product.optInt("id", 0) : 0);
            }
        });
        page.addView(webEdit, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        editorMediaInfo = text("", 13, cMuted, false);
        editorMediaInfo.setPadding(dp(2), dp(8), 0, 0);
        page.addView(editorMediaInfo);
        Button removeLastMedia = softButton("Remove Last Photo/Video");
        removeLastMedia.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (editorMedia.length() == 0) { toast("No photo or video added yet."); return; }
                JSONArray kept = new JSONArray();
                for (int i = 0; i < editorMedia.length() - 1; i++) kept.put(editorMedia.optJSONObject(i));
                editorMedia = kept;
                refreshEditorMediaPreview();
                toast("Removed.");
            }
        });
        page.addView(removeLastMedia, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        refreshEditorMediaPreview();

        page.addView(label("Product Name"));
        final EditText name = input("Product name", InputType.TYPE_CLASS_TEXT);
        editorNameInput = name;
        name.setSingleLine(false);
        if (product != null) name.setText(product.optString("name", ""));
        page.addView(name, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        page.addView(label("Order ID"));
        final EditText orderId = input("Example: OD-7650", InputType.TYPE_CLASS_TEXT);
        editorOrderIdInput = orderId;
        orderId.setSingleLine(true);
        if (product != null) orderId.setText(product.optString("sku", ""));
        page.addView(orderId, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView orderIdNote = text("Shown on the store and in WhatsApp orders. Leave empty if not needed.",
                12, cMuted, false);
        orderIdNote.setPadding(dp(2), dp(6), 0, 0);
        page.addView(orderIdNote);

        editorSection = product != null && "decoration".equals(product.optString("section", "product"))
                ? "decoration" : "product";
        editorFolder = product != null ? product.optString("category", "")
                : (categoryFilter != null ? categoryFilter : "");
        editorFolderSection = editorSection;
        page.addView(label("Folder - kis folder mein daalna hai?"));
        editorFolderButton = softButton("Select Folder  >");
        editorFolderButton.setTextSize(16);
        updateEditorFolderButton();
        editorFolderButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                folderPickerDialog(new Runnable() {
                    @Override public void run() { updateEditorFolderButton(); }
                });
            }
        });
        page.addView(editorFolderButton, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
        TextView folderNote = text("Folder choose karna zaroori hai. Naya folder chahiye to "
                + "Select Folder mein + Create New Folder dabao.", 12, cMuted, false);
        folderNote.setPadding(dp(2), dp(6), 0, 0);
        page.addView(folderNote);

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
                if (!editorFolder.isEmpty() && !"product".equals(editorFolderSection)) {
                    editorFolder = ""; updateEditorFolderButton();
                }
                styleChoiceButton(productChoice, true);
                styleChoiceButton(decorationChoice, false);
                popIn(productChoice);
            }
        });
        decorationChoice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editorSection = "decoration";
                if (!editorFolder.isEmpty() && !"decoration".equals(editorFolderSection)) {
                    editorFolder = ""; updateEditorFolderButton();
                }
                styleChoiceButton(productChoice, false);
                styleChoiceButton(decorationChoice, true);
                popIn(decorationChoice);
            }
        });
        sectionRow.addView(productChoice, weightedCard(0, 0, 6, 0));
        sectionRow.addView(decorationChoice, weightedCard(6, 0, 0, 0));
        page.addView(sectionRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        TextView sectionNote = text(
                "Product = bags, stationery and catalogue items. Decoration = decor items and setups.",
                12, cMuted, false);
        sectionNote.setPadding(dp(2), dp(6), 0, 0);
        page.addView(sectionNote);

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

        // Live discount preview
        final TextView discountPreview = text("", 13, cGreen, true);
        discountPreview.setPadding(dp(2), dp(8), 0, 0);
        page.addView(discountPreview);
        TextWatcher discountWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                int p = parseInt(price.getText().toString());
                int m = parseInt(mrp.getText().toString());
                if (m > p && p > 0) {
                    discountPreview.setText("Customers see " + money(p) + "  -  "
                            + Math.round(100f * (m - p) / m) + "% off " + money(m));
                } else {
                    discountPreview.setText("");
                }
            }
            @Override public void afterTextChanged(Editable s) { }
        };
        price.addTextChangedListener(discountWatcher);
        mrp.addTextChangedListener(discountWatcher);
        discountWatcher.onTextChanged("", 0, 0, 0);

        page.addView(label("Stock"));
        LinearLayout stockRow = row();
        Button minus = softButton("-");
        minus.setTextSize(20);
        final EditText stock = input("0", InputType.TYPE_CLASS_NUMBER);
        stock.setGravity(Gravity.CENTER);
        if (product != null) stock.setText(String.valueOf(product.optInt("stock", 0)));
        Button plus = softButton("+");
        plus.setTextSize(20);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                stock.setText(String.valueOf(Math.max(0, parseInt(stock.getText().toString()) - 1)));
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                stock.setText(String.valueOf(parseInt(stock.getText().toString()) + 1));
                popIn(stock);
            }
        });
        stockRow.addView(minus, lp(dp(56), dp(54)));
        LinearLayout.LayoutParams stockP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        stockP.weight = 1;
        stockP.setMargins(dp(10), 0, dp(10), 0);
        stockRow.addView(stock, stockP);
        stockRow.addView(plus, lp(dp(56), dp(54)));
        page.addView(stockRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout statusRow = row();
        statusRow.setPadding(0, dp(16), 0, 0);
        LinearLayout statusInfo = column();
        statusInfo.addView(text("Product is Live", 16, cText, true));
        statusInfo.addView(text("Turn off to hide it from the store", 13, cMuted, false));
        LinearLayout.LayoutParams sip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        sip.weight = 1;
        statusRow.addView(statusInfo, sip);
        final Switch statusSwitch = new Switch(this);
        styleSwitch(statusSwitch);
        statusSwitch.setChecked(product == null
                || "active".equals(product.optString("status", "active")));
        statusSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                popIn(b);
                toast(checked ? "Product will be live on the store." : "Product hidden from the store.");
            }
        });
        statusRow.addView(statusSwitch, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(statusRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        page.addView(label("Description"));
        final EditText description = input("Product description",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editorDescInput = description;
        description.setSingleLine(false);
        description.setMinLines(3);
        description.setGravity(Gravity.TOP);
        if (product != null) description.setText(product.optString("description", "")
                .replaceFirst("(?i)^Order ID:\\s*[^.\\n]+\\.\\s*", ""));
        page.addView(description, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button save = primaryButton(product == null ? "Add Product" : "Save Changes");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim();
                String cat = editorFolder.trim();
                if (n.length() < 2) { toast("Product name is required."); shake(name); return; }
                if (cat.isEmpty()) {
                    toast("Pehle folder choose karo - kis folder mein daalna hai?");
                    shake(editorFolderButton);
                    folderPickerDialog(new Runnable() {
                        @Override public void run() { updateEditorFolderButton(); }
                    });
                    return;
                }
                JSONObject body = new JSONObject();
                try {
                    body.put("name", n);
                    body.put("category", cat);
                    body.put("price", parseInt(price.getText().toString()));
                    body.put("mrp", parseInt(mrp.getText().toString()));
                    body.put("stock", parseInt(stock.getText().toString()));
                    body.put("status", statusSwitch.isChecked() ? "active" : "inactive");
                    body.put("section", editorSection);
                    String oid = orderId.getText().toString().trim();
                    String desc = description.getText().toString().trim();
                    body.put("description", (oid.isEmpty() ? "" : "Order ID: " + oid + ". ") + desc);
                    body.put("image_data", editorImageData);
                    body.put("media", editorMedia);
                } catch (Exception ignored) { }
                setLoading(true, "Saving product...");
                String method = product == null ? "POST" : "PUT";
                String path = product == null ? "/api/admin/products"
                        : "/api/admin/products/" + product.optInt("id", 0);
                api(method, path, body, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        setLoading(false, "");
                        showSuccess(product == null ? "Product added!" : "Product saved!",
                                new Runnable() {
                                    @Override public void run() {
                                        showMain("products");
                                        refreshAll(false);
                                    }
                                });
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        if (code == 401) sessionExpired(); else toast(message);
                    }
                });
            }
        });
        page.addView(save, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 22, 0, 0));

        if (product != null) {
            Button delete = softButton("Delete Product");
            delete.setTextColor(cRed);
            delete.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmDialog("Delete product?",
                            "Are you sure you want to delete \""
                                    + product.optString("name", "this product")
                                    + "\"? This cannot be undone.",
                            "Delete", new Runnable() {
                                @Override public void run() {
                                    setLoading(true, "Deleting product...");
                                    api("DELETE", "/api/admin/products/" + product.optInt("id", 0),
                                            null, new ApiCallback() {
                                                @Override public void onOk(JSONObject json) {
                                                    setLoading(false, "");
                                                    showSuccess("Product deleted.",
                                                            new Runnable() {
                                                                @Override public void run() {
                                                                    showMain("products");
                                                                    refreshAll(false);
                                                                }
                                                            });
                                                }
                                                @Override public void onError(String message, int code) {
                                                    setLoading(false, "");
                                                    if (code == 401) sessionExpired();
                                                    else toast(message);
                                                }
                                            });
                                }
                            });
                }
            });
            page.addView(delete, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        }

        scroll.addView(page);
        LinearLayout.LayoutParams sp = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        sp.weight = 1;
        shell.addView(scroll, sp);
        shellWrap.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(shellWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Editor slides up like a sheet
        shell.setTranslationY(dp(90));
        shell.setAlpha(0f);
        shell.animate().translationY(0f).alpha(1f).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(1.7f)).start();
        // Sheet slide is the editor's single entrance; no page stagger.
    }


    private void refreshEditorMediaPreview() {
        String firstImage = "";
        int photos = 0, videos = 0;
        for (int i = 0; i < editorMedia.length(); i++) {
            JSONObject m = editorMedia.optJSONObject(i);
            if (m == null) continue;
            if ("video".equals(m.optString("type", ""))) videos++;
            else { photos++; if (firstImage.isEmpty()) firstImage = m.optString("src", ""); }
        }
        editorImageData = firstImage;
        if (editorPreview != null) loadImage(editorPreview, firstImage);
        if (editorMediaInfo != null) {
            editorMediaInfo.setText(editorMedia.length() == 0
                    ? "No photo or video yet. First photo will be the main photo. Videos up to 100 MB. Tap Open Full Editor to add videos up to 100 MB - they compress automatically."
                    : photos + " photo(s), " + videos + " video(s) added. First photo is the main photo.");
        }
    }

    private boolean editorHasUnsavedWork() {
        if (editorNameInput != null && !editorNameInput.getText().toString().trim().isEmpty()
                && (editingProduct == null
                || !editorNameInput.getText().toString().trim().equals(editingProduct.optString("name", "")))) return true;
        return editingProduct == null && editorMedia.length() > 0;
    }

    private void saveProductDraft() {
        try {
            JSONObject d = new JSONObject();
            d.put("name", editorNameInput == null ? "" : editorNameInput.getText().toString());
            d.put("orderId", editorOrderIdInput == null ? "" : editorOrderIdInput.getText().toString());
            d.put("description", editorDescInput == null ? "" : editorDescInput.getText().toString());
            d.put("category", editorFolder == null ? "" : editorFolder);
            d.put("section", editorSection == null ? "product" : editorSection);
            d.put("media", editorMedia);
            prefs.edit().putString("product_draft", d.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void resumeProductDraft() {
        try {
            JSONObject d = new JSONObject(prefs.getString("product_draft", "{}"));
            showEditor(null);
            if (editorNameInput != null) editorNameInput.setText(d.optString("name", ""));
            if (editorOrderIdInput != null) editorOrderIdInput.setText(d.optString("orderId", ""));
            if (editorDescInput != null) editorDescInput.setText(d.optString("description", ""));
            editorFolder = d.optString("category", "");
            editorSection = d.optString("section", "product");
            JSONArray m = d.optJSONArray("media");
            editorMedia = m == null ? new JSONArray() : m;
            refreshEditorMediaPreview();
            toast("Draft opened.");
        } catch (Exception e) {
            toast("Draft could not be opened.");
        }
    }

    private void leaveEditorWithDraftCheck() {
        if (!editorHasUnsavedWork()) { showMain("products"); return; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Save this product as a draft?")
                .setMessage("You have unsaved changes.")
                .setPositiveButton("Save Draft", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        saveProductDraft();
                        toast("Draft saved on this phone.");
                        showMain("products");
                    }
                })
                .setNegativeButton("Discard", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        showMain("products");
                    }
                })
                .setNeutralButton("Continue Editing", null)
                .show();
    }

    private int parseInt(String s) {
        try { return Math.max(0, Integer.parseInt(s.trim())); }
        catch (Exception e) { return 0; }
    }


    /** Full product editor in a WebView loading the live admin - exactly
     *  like the laptop EXE. This gives the APK identical multi photo/video
     *  (100 MB auto-compress), drafts, Monthly Logins, Change Password and
     *  Orders behaviour as web, with the existing native login session
     *  passed in the URL fragment (never sent to the server). */
    private void openWebEditor(final int productId) {
        inWebEditor = true;
        inEditor = false;
        root.removeAllViews();
        LinearLayout wrap = column();
        wrap.setBackgroundColor(cBg);
        LinearLayout bar = row();
        bar.setPadding(dp(12), dp(10), dp(12), dp(10));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = softButton("< Back to App");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeWebEditor(); }
        });
        bar.addView(back);
        TextView title = text("  Full Editor - videos up to 100 MB compress automatically", 13, cMuted, true);
        bar.addView(title);
        wrap.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        webEditor = new WebView(this);
        WebSettings ws = webEditor.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        webEditor.setWebViewClient(new WebViewClient());
        webEditor.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (webFileCallback != null) webFileCallback.onReceiveValue(null);
                webFileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(Intent.createChooser(intent, "Choose photos and videos"), REQ_WEB_FILE);
                } catch (Exception e) {
                    webFileCallback = null;
                    toast("No gallery app found on this phone.");
                    return false;
                }
                return true;
            }
        });
        wrap.addView(webEditor, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        String userJson = user != null ? user.toString() : "{}";
        String url = IMAGE_BASE + "/admin?app=android&tab=products"
                + (productId > 0 ? "&edit=" + productId : "")
                + "#a1token=" + Uri.encode(token)
                + "&a1user=" + Uri.encode(userJson);
        webEditor.loadUrl(url);
    }

    private void closeWebEditor() {
        inWebEditor = false;
        if (webFileCallback != null) { webFileCallback.onReceiveValue(null); webFileCallback = null; }
        if (webEditor != null) { webEditor.stopLoading(); webEditor.destroy(); webEditor = null; }
        showMain("products");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_WEB_FILE) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    result = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < result.length; i++)
                        result[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            if (webFileCallback != null) webFileCallback.onReceiveValue(result);
            webFileCallback = null;
            return;
        }
        if (requestCode != REQ_PICK_PHOTO || resultCode != RESULT_OK || data == null) return;
        final java.util.List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        setLoading(true, "Preparing photos and videos...");
        io.execute(new Runnable() {
            @Override public void run() {
                String dataUri = null;
                String error = null;
                int added = 0;
                for (Uri uri : uris) {
                if (editorMedia.length() >= 10) { error = "Maximum 10 photos and videos per product."; break; }
                try {
                    String mime = getContentResolver().getType(uri);
                    if (mime != null && mime.startsWith("video/")) {
                        InputStream vis = getContentResolver().openInputStream(uri);
                        ByteArrayOutputStream vbos = new ByteArrayOutputStream();
                        byte[] vbuf = new byte[16384]; int vn;
                        long videoBytes = 0;
                        // Count up to the 100 MB picker limit without holding a
                        // huge video in memory: only keep bytes while the video
                        // is still small enough to store as-is (6 MB).
                        while ((vn = vis.read(vbuf)) > 0) {
                            videoBytes += vn;
                            if (videoBytes <= 6 * 1024 * 1024) vbos.write(vbuf, 0, vn);
                            if (videoBytes > 100L * 1024 * 1024) break;
                        }
                        vis.close();
                        if (videoBytes > 100L * 1024 * 1024) { error = "A video was over 100 MB. Maximum video size is 100 MB."; continue; }
                        // Large videos compress in the Full Editor (WebView,
                        // same engine as web/laptop):
                        // videos over the storable size compress automatically in
                        // the web/laptop admin instead of failing silently here.
                        if (videoBytes > 6 * 1024 * 1024) { error = "This video is over 6 MB. Tap Open Full Editor above - videos up to 100 MB compress automatically there."; continue; }
                        String vUri = "data:" + mime + ";base64," + Base64.encodeToString(vbos.toByteArray(), Base64.NO_WRAP);
                        editorMedia.put(new JSONObject().put("type", "video").put("src", vUri));
                        added++;
                        continue;
                    }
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
                    dataUri = "data:image/jpeg;base64,"
                            + Base64.encodeToString(jpeg, Base64.NO_WRAP);
                    editorMedia.put(new JSONObject().put("type", "image").put("src", dataUri));
                    added++;
                } catch (Exception e) {
                    error = "Could not read a photo or video. Please choose another one.";
                }
                }
                final String result = added > 0 ? "added" : null;
                final String err = error;
                final int addedCount = added;
                main.post(new Runnable() {
                    @Override public void run() {
                        setLoading(false, "");
                        refreshEditorMediaPreview();
                        if (editorPreview != null) popIn(editorPreview);
                        if (result != null) toast(addedCount + " photo/video added." + (err == null ? "" : " " + err));
                        else toast(err == null ? "Could not add media." : err);
                    }
                });
            }
        });
    }

    @Override
    public void onBackPressed() {
        // 0) An update download in progress is not dismissed by back.
        if (updateDownloading && updateProgressOverlay != null
                && updateProgressOverlay.getParent() == root) {
            toast("Update is downloading. Use Cancel to stop it.");
            return;
        }
        // 1) Open dialog / fullscreen photo closes first.
        if (backOverlay != null && backOverlay.getParent() == root) {
            final View overlay = backOverlay;
            backOverlay = null;
            overlay.animate().cancel();
            overlay.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
                @Override public void run() { root.removeView(overlay); }
            }).start();
            return;
        }
        backOverlay = null;
        // 1b) Web full-editor: web history first (draft dialog lives there),
        //     then back to the native app.
        if (inWebEditor) {
            if (webEditor != null && webEditor.canGoBack()) webEditor.goBack();
            else closeWebEditor();
            return;
        }
        // 2) Editor returns to the product list.
        if (inEditor) {
            leaveEditorWithDraftCheck();
            return;
        }
        // 3) Splash / login: back exits normally.
        if (!inMainShell) {
            super.onBackPressed();
            return;
        }
        // 4) Category-filtered products return to Folders.
        if (categoryFilter != null && "products".equals(currentTab)) {
            categoryFilter = null;
            showMain("folders");
            return;
        }
        // 5) Any other tab: back opens Dashboard (nav pill slides there).
        if (!"dashboard".equals(currentTab)) {
            showMain("dashboard");
            return;
        }
        // 6) On Dashboard: double back within 2 seconds exits.
        long now = System.currentTimeMillis();
        if (now - lastDashboardBackAt < 2000) {
            super.onBackPressed();
        } else {
            lastDashboardBackAt = now;
            toast("Press back again to exit");
        }
    }
}
