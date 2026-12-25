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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.provider.Settings;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.content.ClipboardManager;
import android.content.ClipData;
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
 * Native screens + Canvas-drawn icons; fully native product editor
 * with multi photo/video and in-app MediaCodec video compression
 * (any size in, ~5 MB out). No website/WebView editor.
 * talking to the Cloudflare Worker API over HttpURLConnection.
 * Premium animated UI: splash, sliding transitions, animated nav pill,
 * staggered cards, shimmer loading, counters, success checkmark.
 */
public class MainActivity extends Activity {

    private static final String API_BASE = "https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev";
    private static final String IMAGE_BASE = "https://aonegiftsanddecor.pages.dev";
    private static final int REQ_PICK_PHOTO = 41;
    // Embedded app version: keep in sync with AndroidManifest.xml.
    private static final String APP_VERSION = "11.0";
    private static final int APP_VERSION_CODE = 110;
    // The GitHub release tag stays "v4.0"; the release NAME carries the
    // real version, e.g. "A1 Gifts & Decor Admin v9.1".
    private static final String UPDATE_API_URL =
            "https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0";
    // Fallback when the unauthenticated GitHub API is rate-limited
    // (60 requests/hour per IP; mobile networks share IPs): the public
    // release-assets page lists the APK file name with its version.
    private static final String UPDATE_FALLBACK_URL =
            "https://github.com/kshbharadwaj/a1decorallsoftware/releases/expanded_assets/v4.0";
    private static final String UPDATE_DOWNLOAD_BASE =
            "https://github.com/kshbharadwaj/a1decorallsoftware/releases/download/v4.0/";
    // Legacy asset name older app versions look for. Newer releases use
    // "A1-Gifts-Decor-Admin-vX.Y.apk", so asset matching below accepts
    // ANY .apk asset instead of one exact name (exact-name matching was
    // the bug that showed a false "check your internet" error).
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
    private volatile HttpURLConnection activeUpdateConn;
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
        // System bars follow the theme too: the static light theme
        // left a white navigation bar under the dark UI.
        try {
            getWindow().setStatusBarColor(cPrimaryDark);
            getWindow().setNavigationBarColor(cBg);
            getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(cBg));
            if (Build.VERSION.SDK_INT >= 23) {
                int flags = getWindow().getDecorView().getSystemUiVisibility();
                if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Exception ignored) { }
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
    private final java.util.Map<View, java.util.List<ObjectAnimator>> loopAnimators =
            new java.util.WeakHashMap<>();
    private final java.util.Map<View, ObjectAnimator> shakeAnimators =
            new java.util.WeakHashMap<>();
    private final java.util.Map<TextView, ValueAnimator> countAnimators =
            new java.util.WeakHashMap<>();
    private int lastEditorMediaCount = -1;
    private String categoryFilter = null;
    private String productSearch = "";
    private String customerSearch = "";
    private String orderSearch = "";
    private final Set<String> expandedOrders = new HashSet<>();
    private String sectionFilter = "all";
    private String stockFilter = null; // null | "low" | "out"
    private String sortMode = "newest";
    private String statusFilter = "all"; // all | active | inactive
    private String folderSearch = "";
    private int lastApiRetryAfter = 0;
    private int lastApiAttemptsRemaining = -1;
    private String lastApiErrorCode = "";
    private String editorSection = "product";
    private String editorFolder = "";
    private String editorFolderSection = "product";
    private Button editorFolderButton;
    private boolean inEditor = false;
    private boolean inMainShell = false;
    private View backOverlay = null;
    private FrameLayout successOverlay = null;
    private Runnable successAfter = null;
    private long lastDashboardBackAt = 0;
    private JSONObject editingProduct;
    private String editorImageData = "";
    private JSONArray editorMedia = new JSONArray();
    private String pendingSaveId = null;
    private String pendingSaveFingerprint = null;
    private TextView editorMediaInfo;
    private LinearLayout editorMediaGrid;
    private android.app.AlertDialog compressDialog;
    private ProgressBar compressBar;
    private TextView compressText;
    // Cloud upload overlay (web-admin parity, v9.2)
    private FrameLayout uploadOverlay;
    private Button uploadMiniPill;
    private CloudUploadView uploadCloud;
    private TextView uploadTitleView, uploadSubView, uploadPillView;
    private Button uploadHideBtn;
    private final List<UploadItem> uploadItems = new ArrayList<>();
    private boolean uploadBusy = false;
    private boolean uploadSavingMode = false;
    private boolean uploadAllSuccess = false;
    private int uploadActiveIndex = -1;
    private int uploadGeneration = 0;
    private EditText editorNameInput, editorOrderIdInput, editorDescInput;
    private EditText editorPriceInput, editorMrpInput, editorStockInput;
    private Switch editorStatusSwitch;
    private Button editorProductChoice, editorDecorationChoice;
    private boolean monthlyPageOpen = false;
    private boolean refreshingAll = false;
    private boolean refreshQueued = false;
    private int refreshGeneration = 0;
    private Runnable pendingSearchRender;
    private boolean changePasswordOpen = false;
    private ImageView editorPreview;
    private FrameLayout root;
    // Splash transition state (v9.1 fix): the old one-shot runnable
    // returned forever if the splash was not attached at 1600ms,
    // leaving the app stuck on the splash. Now it retries, recovers
    // in onResume, and can never fire twice.
    private int splashGeneration = 0;
    private boolean splashShowing = false;
    private boolean splashTransitionDone = false;
    private long splashDeadlineMs = 0;
    private View splashView;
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
                    return size() > 80; // byte-heavy 420px bitmaps: 240 could exceed 150MB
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
        restorePendingUpdate();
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
        // Splash recovery: if we were backgrounded/paused during the
        // splash and its deadline has passed, move forward now.
        if (splashShowing && !splashTransitionDone
                && System.currentTimeMillis() >= splashDeadlineMs) {
            final int gen = splashGeneration;
            main.post(new Runnable() {
                @Override public void run() { attemptSplashTransition(gen); }
            });
        }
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

    /** Cancel every animation in a view tree and reset visual state.
     *  Old screens must never keep a hardware layer / half-faded view
     *  alive after removal (ghosting + blinking on tab switch). */
    private void cancelViewTreeAnimations(View v) {
        if (v == null) return;
        stopLoop(v);
        ObjectAnimator sh = shakeAnimators.remove(v);
        if (sh != null) sh.cancel();
        if (v instanceof TextView) {
            ValueAnimator ca = countAnimators.remove((TextView) v);
            if (ca != null) ca.cancel();
        }
        v.animate().cancel();
        v.clearAnimation();
        v.setAlpha(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setRotation(0f);
        v.setLayerType(View.LAYER_TYPE_NONE, null);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                cancelViewTreeAnimations(g.getChildAt(i));
        }
    }

    /** Single-screen rule: cancel + remove everything in a container
     *  before the next screen is added. No crossfade, no overlap. */
    private void clearContainer(ViewGroup container) {
        if (container == null) return;
        for (int i = 0; i < container.getChildCount(); i++)
            cancelViewTreeAnimations(container.getChildAt(i));
        container.removeAllViews();
        container.invalidate();
    }

    /** v8.6: tasteful animations restored SAFELY. Rules that keep
     *  blink/ghost away: (1) old screen is cancelled+removed before
     *  the new one is added (clearContainer), (2) entrance plays once
     *  per genuine screen, only on the first visible items,
     *  (3) every animation resets alpha/translation/scale/layer on
     *  end AND cancel, (4) press scale uses its own ObjectAnimators
     *  so it never cancels an entrance. */
    private void resetViewState(View v) {
        v.setAlpha(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setRotation(0f);
        v.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    private AnimatorListenerAdapter resetOnDone(final View v) {
        return new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { resetViewState(v); }
            @Override public void onAnimationCancel(Animator a) { resetViewState(v); }
        };
    }

    private void enter(final View v, long delay) {
        v.animate().cancel();
        if (reducedMotion()) { resetViewState(v); return; }
        v.setAlpha(0f);
        v.setTranslationY(dp(26));
        v.setScaleX(0.965f); v.setScaleY(0.965f);
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(430)
                .setStartDelay(Math.min(Math.max(0, delay), 260))
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .setListener(resetOnDone(v))
                .start();
    }

    private void popIn(final View v) {
        v.animate().cancel();
        if (reducedMotion()) { resetViewState(v); return; }
        v.setAlpha(0f);
        v.setScaleX(0.78f); v.setScaleY(0.78f);
        v.setTranslationX(0f); v.setTranslationY(0f);
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(520)
                .setInterpolator(new OvershootInterpolator(1.6f))
                .setListener(resetOnDone(v))
                .start();
    }


    // ===== v9.6 open-ui bold animation helpers (transform-only) =====
    private void springPop(final View v, float from) {
        if (v == null) return;
        v.post(new Runnable() { @Override public void run() {
            if (!v.isAttachedToWindow() || reducedMotion()) { resetViewState(v); return; }
            v.animate().cancel();
            v.setScaleX(from); v.setScaleY(from);
            v.animate().scaleX(1f).scaleY(1f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(2.4f))
                .setListener(resetOnDone(v)).start();
        }});
    }
    private void flipIn(final View v) {
        if (v == null) return;
        v.post(new Runnable() { @Override public void run() {
            if (!v.isAttachedToWindow() || reducedMotion()) { resetViewState(v); return; }
            v.setCameraDistance(dp(900));
            v.setRotationY(-72f); v.setAlpha(0f);
            v.animate().rotationY(0f).alpha(1f).setDuration(560)
                .setInterpolator(new OvershootInterpolator(1.3f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator a) { v.setRotationY(0f); resetViewState(v); }
                    @Override public void onAnimationCancel(Animator a) { v.setRotationY(0f); resetViewState(v); }
                }).start();
        }});
    }
    private void spinOnce(final View v, float degrees, long duration) {
        if (v == null || reducedMotion()) return;
        v.animate().cancel(); v.setRotation(0f);
        v.animate().rotation(degrees).setDuration(duration)
            .setInterpolator(new DecelerateInterpolator(1.4f))
            .setListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { v.setRotation(0f); }
                @Override public void onAnimationCancel(Animator a) { v.setRotation(0f); }
            }).start();
    }
    private void wiggle(final View v) {
        if (v == null || reducedMotion()) return;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "rotation", 0f, -7f, 6f, -4f, 3f, 0f);
        a.setDuration(480); a.setInterpolator(new DecelerateInterpolator(1.2f));
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { v.setRotation(0f); }
            @Override public void onAnimationCancel(Animator an) { v.setRotation(0f); }
        }); a.start();
    }
    private void bounceDrop(final View v) {
        if (v == null) return;
        v.post(new Runnable() { @Override public void run() {
            if (!v.isAttachedToWindow() || reducedMotion()) { resetViewState(v); return; }
            ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationY",
                -dp(46), 0f, -dp(16), 0f, -dp(6), 0f);
            a.setDuration(680); a.setInterpolator(new DecelerateInterpolator(1.1f));
            a.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator an) { resetViewState(v); }
                @Override public void onAnimationCancel(Animator an) { resetViewState(v); }
            }); a.start();
        }});
    }
    private void slideUpSheet(final View v) {
        if (v == null) return;
        v.post(new Runnable() { @Override public void run() {
            if (!v.isAttachedToWindow() || reducedMotion()) { resetViewState(v); return; }
            v.setAlpha(0f); v.setTranslationY(dp(150)); v.setScaleX(0.94f); v.setScaleY(0.94f);
            v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(520).setInterpolator(new OvershootInterpolator(1.15f))
                .setListener(resetOnDone(v)).start();
        }});
    }
    private void exitDown(final View overlay, final View box, final Runnable after) {
        if (overlay == null || reducedMotion() || !overlay.isAttachedToWindow()) {
            if (overlay != null && overlay.getParent() == root) root.removeView(overlay);
            if (after != null) after.run(); return;
        }
        box.animate().cancel();
        box.animate().alpha(0f).translationY(dp(130)).scaleX(0.94f).scaleY(0.94f)
            .setDuration(260).setInterpolator(new DecelerateInterpolator(1.5f))
            .setListener(new AnimatorListenerAdapter() {
                private boolean done;
                private void finish() { if (done) return; done = true;
                    if (overlay.getParent() == root) root.removeView(overlay);
                    if (after != null) after.run(); }
                @Override public void onAnimationEnd(Animator a) { finish(); }
                @Override public void onAnimationCancel(Animator a) { finish(); }
            }).start();
    }
    private void alphaPulseLoop(final View v, long delay) {
        if (v == null || reducedMotion()) return;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "alpha", 0.45f, 1f);
        a.setDuration(760); a.setStartDelay(delay);
        a.setRepeatCount(ValueAnimator.INFINITE); a.setRepeatMode(ValueAnimator.REVERSE);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        java.util.List<ObjectAnimator> list = new ArrayList<>(); list.add(a);
        startLoop(v, list);
    }

    private void stagger(ViewGroup parent, long baseDelay) {
        int n = parent.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = parent.getChildAt(i);
            // Only the first visible items animate; long lists below
            // the fold appear in final state (no stutter, no blink).
            // Never hardware-layer a huge subtree (the 154-row product
            // list): translating it as one layer is the main tab-switch
            // lag/blink source. It appears in final state; headings,
            // chips and cards around it still animate.
            if (i < 8 && descendantCount(child, 40) <= 40)
                enter(child, baseDelay + i * 45L);
            else { child.animate().cancel(); resetViewState(child); }
        }
    }

    private int descendantCount(View v, int cap) {
        if (!(v instanceof ViewGroup)) return 1;
        int n = 1;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount() && n <= cap; i++)
            n += descendantCount(g.getChildAt(i), cap);
        return n;
    }

    private void pressable(final View v) {
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                // A press interrupted by a screen change must not leave
                // the view stuck scaled or its animators running.
                view.removeOnAttachStateChangeListener(this);
                view.setScaleX(1f); view.setScaleY(1f);
            }
        });
        v.setOnTouchListener(new View.OnTouchListener() {
            private ObjectAnimator sx, sy;
            private void scaleTo(float target, long dur) {
                if (sx != null) sx.cancel();
                if (sy != null) sy.cancel();
                sx = ObjectAnimator.ofFloat(v, "scaleX", v.getScaleX(), target);
                sy = ObjectAnimator.ofFloat(v, "scaleY", v.getScaleY(), target);
                sx.setDuration(dur); sy.setDuration(dur);
                sx.setInterpolator(new DecelerateInterpolator(1.5f));
                sy.setInterpolator(new DecelerateInterpolator(1.5f));
                sx.start(); sy.start();
            }
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (reducedMotion()) return false;
                if (e.getAction() == MotionEvent.ACTION_DOWN) scaleTo(0.955f, 80);
                else if (e.getAction() == MotionEvent.ACTION_UP
                        || e.getAction() == MotionEvent.ACTION_CANCEL) scaleTo(1f, 180);
                return false;
            }
        });
    }

    private void shake(final View v) {
        ObjectAnimator old = shakeAnimators.remove(v);
        if (old != null) old.cancel();
        float d = dp(8);
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationX",
                0f, -d, d, -d * 0.6f, d * 0.6f, 0f);
        a.setDuration(340);
        a.setInterpolator(new DecelerateInterpolator(1.2f));
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) {
                v.setTranslationX(0f); shakeAnimators.remove(v);
            }
            @Override public void onAnimationCancel(Animator an) {
                v.setTranslationX(0f); shakeAnimators.remove(v);
            }
        });
        shakeAnimators.put(v, a);
        a.start();
    }

    /** Gentle infinite loops (float/pulse). Tracked per view, old
     *  loop cancelled before a new one starts, and cancelled+reset
     *  on detach so a removed screen never keeps animating. */
    private void startLoop(final View v, java.util.List<ObjectAnimator> anims) {
        stopLoop(v);
        loopAnimators.put(v, anims);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                view.removeOnAttachStateChangeListener(this);
                stopLoop(view);
                resetViewState(view);
            }
        });
        for (ObjectAnimator a : anims) a.start();
    }

    private void stopLoop(View v) {
        java.util.List<ObjectAnimator> anims = loopAnimators.remove(v);
        if (anims != null) for (ObjectAnimator a : anims) a.cancel();
    }

    private void floatLoop(final View v, float amountDp, long duration) {
        if (reducedMotion()) { resetViewState(v); return; }
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationY", 0f, -dp(amountDp));
        a.setDuration(Math.max(900, duration));
        a.setStartDelay(480); // let any entrance finish first
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.REVERSE);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        java.util.List<ObjectAnimator> list = new ArrayList<>();
        list.add(a);
        startLoop(v, list);
    }

    private void pulseLoop(final View v) {
        if (reducedMotion()) { resetViewState(v); return; }
        java.util.List<ObjectAnimator> list = new ArrayList<>();
        for (String prop : new String[]{"scaleX", "scaleY"}) {
            ObjectAnimator a = ObjectAnimator.ofFloat(v, prop, 1f, 1.07f);
            a.setDuration(720);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.setInterpolator(new AccelerateDecelerateInterpolator());
            list.add(a);
        }
        startLoop(v, list);
    }

    private void countUp(final TextView tv, final int target) {
        // Stable counts: recounting caused 153 -> 152 flicker during
        // section switches. Cancel any old count and show final value.
        ValueAnimator old = countAnimators.remove(tv);
        if (old != null) old.cancel();
        tv.animate().cancel();
        tv.setText(String.valueOf(Math.max(0, target)));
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
        Bitmap bmp = assetBitmap(path, 3);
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
    private static final float[][] BLOB_POS = {
    {0.16f, 0.14f, 0.44f}, {0.88f, 0.26f, 0.38f},
    {0.74f, 0.84f, 0.48f}, {0.10f, 0.90f, 0.36f}};
    private static final int[] BLOB_COLS_LIGHT = {
    Color.argb(88, 255, 95, 168), Color.argb(72, 224, 33, 138),
    Color.argb(78, 255, 160, 200), Color.argb(62, 184, 18, 110)};
    private static final int[] BLOB_COLS_DARK = {
    Color.argb(66, 255, 95, 168), Color.argb(52, 224, 33, 138),
    Color.argb(58, 255, 160, 200), Color.argb(44, 184, 18, 110)};

    private static final int[] WASH_COLS_LIGHT = {
    Color.argb(78, 255, 143, 191), Color.argb(30, 255, 240, 247),
    Color.argb(70, 255, 182, 217)};
    private static final int[] WASH_COLS_DARK = {
    Color.argb(72, 224, 33, 138), Color.argb(26, 58, 15, 42),
    Color.argb(64, 255, 95, 168)};

    private class LivePinkBackgroundView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path petalPath = new Path();
        private final int petalCount;
        private final int blobCount;
        private final boolean wash;
        private final float[] px, py, ps, pv, pr, pa;
        private float phase;
        private long lastDraw;
        private final android.graphics.Rect visibleRect = new android.graphics.Rect();
        private boolean running = true;

        LivePinkBackgroundView() { this(8, 2, true); }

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
            // v8.6: subtle slow petals restored. 20fps throttle,
            // low alpha, dt-based motion (frame-rate independent),
            // stops on detach/hide/off-screen - no blink loop.
            running = true;
            lastDraw = 0;
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            running = visibility == View.VISIBLE && isAttachedToWindow()
                    && getVisibility() == View.VISIBLE;
            if (running) { lastDraw = 0; invalidate(); }
        }

        @Override protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            running = visibility == View.VISIBLE && isAttachedToWindow();
            if (running) { lastDraw = 0; invalidate(); }
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            long now = System.currentTimeMillis();
            float dt = lastDraw == 0 ? 0f
                    : Math.min(0.12f, (now - lastDraw) / 1000f);
            phase += dt * 0.22f; // very slow wash/blob drift
            lastDraw = now;

            // 1) Animated gradient wash: endpoints drift in a slow Lissajous.
            if (wash) {
                float gx = (float) Math.sin(phase * 0.7f) * w * 0.35f;
                float gy = (float) Math.cos(phase * 0.55f) * h * 0.25f;
                int[] cols = dark ? WASH_COLS_DARK : WASH_COLS_LIGHT;
                paint.setShader(new LinearGradient(-gx, -gy, w + gx, h + gy,
                        cols, null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
            }

            // 2) Drifting glow blobs (pre-allocated, no per-frame arrays).
            float[][] blobs = BLOB_POS;
            int[] blobCols = dark ? BLOB_COLS_DARK : BLOB_COLS_LIGHT;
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
                float sway = (float) Math.sin(now / 2600f + i * 1.3f) * 0.012f;
                pr[i] += dt * 16f;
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
                c.translate((px[i] + sway) * w, py[i] * h);
                c.rotate(pr[i]);
                c.drawPath(petalPath, paint);
                c.restore();
            }
            if (running && isAttachedToWindow() && isShown()) {
                if (getGlobalVisibleRect(visibleRect) && !visibleRect.isEmpty())
                    // Full-screen wash ~20fps; small cards ~10fps (several
                    // run at once on Dashboard - keep low-end phones smooth).
                    postInvalidateDelayed(wash ? 66 : 150);
                else
                    postInvalidateDelayed(300); // off-screen: just re-check
            }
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

    /** Remove any open back-overlay before a new one replaces it, so
     *  dialogs never stack into a ghost that back-press cannot close. */
    private void dismissBackOverlay() {
        if (backOverlay != null) {
            View old = backOverlay;
            backOverlay = null;
            old.animate().cancel();
            if (old.getParent() == root) root.removeView(old);
        }
    }

    /** Animated in-app toast sliding up from the bottom. */
    private void toast(String msg) {
        if (root == null) return;
        View oldToast = root.findViewWithTag("a1_toast");
        if (oldToast != null) { oldToast.animate().cancel(); root.removeView(oldToast); }
        final TextView t = text(msg, 14, Color.WHITE, true);
        t.setTag("a1_toast");
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), dp(13), dp(20), dp(13));
        t.setBackground(rounded(cPrimary, 999));
        elevate(t, 10, 999);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.setMargins(dp(24), 0, dp(24), dp(96));
        root.addView(t, p);
        t.setAlpha(0f);
        t.setTranslationY(dp(24)); t.setScaleX(0.85f); t.setScaleY(0.85f);
        if (reducedMotion()) { t.setAlpha(1f); t.setTranslationY(0f); t.setScaleX(1f); t.setScaleY(1f); }
        else t.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(2.2f))
                .setListener(resetOnDone(t)).start();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!t.isAttachedToWindow()) return;
                t.animate().alpha(0f).translationY(dp(18)).scaleX(0.9f).scaleY(0.9f).setDuration(220)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override public void onAnimationEnd(Animator a) {
                                root.removeView(t);
                            }
                            @Override public void onAnimationCancel(Animator a) {
                                root.removeView(t);
                            }
                        }).start();
            }
        }, 2350);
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
        sw.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP && !reducedMotion()) {
                    v.postDelayed(new Runnable() { @Override public void run() { springPop(v, 0.82f); wiggle(v); } }, 60);
                }
                return false;
            }
        });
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

    /** Shrink-to-fit text (API 26+) so labels are never clipped at
     *  large system font sizes; older phones keep the fixed size. */
    private void autoSize(TextView t, int minSp, int maxSp) {
        if (Build.VERSION.SDK_INT >= 26) {
            t.setAutoSizeTextTypeUniformWithConfiguration(
                    minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP);
        }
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
        if (label != null && label.trim().startsWith("+")) bounceDrop(b);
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
        // Same height/padding as primaryButton: side-by-side pairs
        // (Cancel/Create, Call/WhatsApp, draft buttons) stay equal
        // and bottom-aligned instead of 48dp next to 52dp.
        b.setPadding(dp(16), dp(13), dp(16), dp(13));
        b.setMinHeight(dp(52));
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
                if (reducedMotion()) { v.setScaleX(1f); v.setScaleY(1f); }
                else v.animate().scaleX(hasFocus ? 1.025f : 1f)
                        .scaleY(hasFocus ? 1.06f : 1f).setDuration(320)
                        .setInterpolator(new OvershootInterpolator(1.8f)).start();
            }
        });
        return e;
    }

    private void styleChoiceButton(Button b, boolean active) {
        if (active) springPop(b, 0.8f);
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
            cancelViewTreeAnimations(old);
            root.removeView(old);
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
        popIn(box);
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
        apiAttempt(method, path, body, cb, 0);
    }
    private void apiAttempt(final String method, final String path, final JSONObject body, final ApiCallback cb, final int attempt) {
        final ApiCallback wrapped = new ApiCallback() {
            @Override public void onOk(JSONObject json) { cb.onOk(json); }
            @Override public void onError(String message, int code) {
                boolean retryable = !"POST".equals(method)
                        || (body != null && body.has("client_request_id"));
                if (attempt < 2 && retryable && (code == 0 || code >= 500)) {
                    toast("Connection dropped. Retrying (" + (attempt + 2) + "/3)...");
                    main.postDelayed(new Runnable() {
                        @Override public void run() { apiAttempt(method, path, body, cb, attempt + 1); }
                    }, 1500L * (attempt + 1));
                } else cb.onError(message, code);
            }
        };
        apiOnce(method, path, body, wrapped);
    }
    private void apiOnce(final String method, final String path, final JSONObject body, final ApiCallback cb) {
        lastApiRetryAfter = 0;
        lastApiAttemptsRemaining = -1;
        lastApiErrorCode = "";
        io.execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(API_BASE + path);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(method);
                    conn.setConnectTimeout(20000);
                    // Serialize once; stream with fixed length so a multi-MB
                    // video upload is not buffered/copied repeatedly.
                    final byte[] payload = body == null ? null
                            : body.toString().getBytes(StandardCharsets.UTF_8);
                    final double payloadMB = payload == null ? 0 : payload.length / 1048576.0;
                    boolean bigUpload = payload != null && payload.length > 500000;
                    conn.setReadTimeout(bigUpload
                            ? (int) Math.min(300000, Math.max(120000, 60000 + payloadMB * 35000))
                            : 45000);
                    conn.setRequestProperty("Accept", "application/json");
                    conn.setRequestProperty("User-Agent", "A1DecorationAdmin/" + APP_VERSION);
                    if (!token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
                    if (payload != null) {
                        conn.setDoOutput(true);
                        conn.setFixedLengthStreamingMode(payload.length);
                        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                        OutputStream os = conn.getOutputStream();
                        os.write(payload);
                        os.flush();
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
                    final String rawText = text;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (fcode >= 200 && fcode < 300 && result.optBoolean("ok", true)) {
                                cb.onOk(result);
                            } else {
                                String err = result.optString("error", "");
                                if (err.isEmpty()) {
                                    String snippet = rawText == null ? "" : rawText.replaceAll("<[^>]+>", " ").trim();
                                    if (snippet.length() > 140) snippet = snippet.substring(0, 140);
                                    err = "Server error HTTP " + fcode
                                            + (snippet.isEmpty() ? ". Please try again." : ": " + snippet);
                                }
                                lastApiErrorCode = result.optString("code", "");
                                lastApiRetryAfter = result.optInt("retry_after", 0);
                                lastApiAttemptsRemaining = result.has("attempts_remaining")
                                        ? result.optInt("attempts_remaining", -1) : -1;
                                cb.onError(err, fcode);
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            String detail = e.getClass().getSimpleName()
                                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
                            String msg = e instanceof java.net.SocketTimeoutException
                                    ? "Upload timed out. It may still have saved - check the product list before saving again (saving the same product again will not duplicate it). Try Wi-Fi, or remove one video/photo. (" + detail + ")"
                                    : "Could not reach the server. It may not have saved - check the product list before saving again. (" + detail + ")";
                            cb.onError(msg, 0);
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
                                target.setAlpha(0.25f);
                                target.setScaleX(1f);
                                target.setScaleY(1f);
                                target.animate().alpha(1f).setDuration(230)
                                        .setInterpolator(new DecelerateInterpolator(1.4f))
                                        .setListener(resetOnDone(target)).start();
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
        if (s.startsWith("/api/")) {
            url = API_BASE + s;
        } else if (s.startsWith("http://") || s.startsWith("https://")) {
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
            // Inactive-product media needs the admin token (worker 404s
            // it publicly); only ever send it to our own API origin.
            if (url.startsWith(API_BASE + "/") && token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            long expected = conn.getContentLengthLong();
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream(
                    expected > 0 && expected < 4 * 1024 * 1024 ? (int) expected : 16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                if (n > 0) {
                    bos.write(buf, 0, n);
                    // A runaway/huge response must not OOM the loader
                    // (and then retry and OOM again).
                    if (bos.size() > 16 * 1024 * 1024) { is.close(); return null; }
                }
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
        // bounds-decode quirks on some WebP variants. Never full-decode
        // a huge image the sampled path already rejected.
        try {
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, b);
            if (Math.max(b.outWidth, b.outHeight) > 4096) return null;
        } catch (Throwable ignored) { }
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
        dismissBackOverlay();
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
                root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
            }
        });
        final boolean[] zoomed = {false};
        img.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                zoomed[0] = !zoomed[0];
                float s = zoomed[0] ? 2.1f : 1f;
                if (reducedMotion()) { img.setScaleX(s); img.setScaleY(s); }
                else img.animate().scaleX(s).scaleY(s).rotation(zoomed[0] ? 1.5f : 0f)
                        .setDuration(520).setInterpolator(new OvershootInterpolator(1.2f)).start();
            }
        });
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        flipIn(img); slideUpSheet(cap); bounceDrop(hint);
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
            running = true; // gentle shimmer sweep, stops on detach
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            offset += 0.035f;
            if (offset > 1.25f) offset = -0.25f;
            paint.setColor(cSoft);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            float cx = offset * w;
            paint.setShader(new LinearGradient(cx - w * 0.45f, 0, cx + w * 0.45f, 0,
                    new int[]{Color.TRANSPARENT, cPrimary, Color.TRANSPARENT},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            paint.setShader(null);
            if (running && isAttachedToWindow() && isShown())
                postInvalidateDelayed(50);
        }
    }

    /** Determinate splash loading bar: clearly visible track with a
     *  pink fill that grows over the splash duration, plus a soft
     *  shimmer sweep. The old shimmer-only track was so light it
     *  looked empty/stuck. */
    private class SplashProgressView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long startedAt = System.currentTimeMillis();
        private final long durationMs;
        private float sweep = -0.25f;
        SplashProgressView(android.content.Context ctx, long durationMs) {
            super(ctx);
            this.durationMs = Math.max(1, durationMs);
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float progress = Math.min(1f,
                    (System.currentTimeMillis() - startedAt) / (float) durationMs);
            // Visible track in both themes.
            paint.setShader(null);
            paint.setColor(dark ? Color.parseColor("#5C2A47")
                                : Color.parseColor("#F3A9CC"));
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            // Growing pink fill.
            float fillW = Math.max(h, w * progress);
            paint.setShader(new LinearGradient(0, 0, fillW, 0,
                    new int[]{cPrimaryDark, cPrimary, cAccent},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, fillW, h), h / 2, h / 2, paint);
            paint.setShader(null);
            // Shimmer sweep over the filled part.
            sweep += 0.03f;
            if (sweep > 1.25f) sweep = -0.25f;
            float cx = sweep * fillW;
            paint.setShader(new LinearGradient(cx - fillW * 0.35f, 0, cx + fillW * 0.35f, 0,
                    new int[]{Color.TRANSPARENT, Color.argb(140, 255, 255, 255), Color.TRANSPARENT},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, fillW, h), h / 2, h / 2, paint);
            paint.setShader(null);
            if (isAttachedToWindow() && isShown() && progress < 1f)
                postInvalidateDelayed(33);
        }
    }

    /** Animated success checkmark with confetti dots. */
    private class CheckView extends View {
        private float progress = 0f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private ValueAnimator checkAnimator;

        CheckView() {
            super(MainActivity.this);
            progress = 0f;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (checkAnimator != null) checkAnimator.cancel();
            checkAnimator = ValueAnimator.ofFloat(0f, 1f);
            checkAnimator.setDuration(720);
            checkAnimator.setInterpolator(new DecelerateInterpolator(1.4f));
            checkAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    progress = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            checkAnimator.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (checkAnimator != null) { checkAnimator.cancel(); checkAnimator = null; }
            super.onDetachedFromWindow();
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
        if (successOverlay != null) {
            FrameLayout old = successOverlay;
            successOverlay = null; successAfter = null;
            cancelViewTreeAnimations(old);
            if (old.getParent() == root) root.removeView(old);
        }
        final FrameLayout overlay = new FrameLayout(this);
        successOverlay = overlay;
        successAfter = after;
        overlay.setBackgroundColor(Color.argb(120, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(34), dp(22), dp(34), dp(26));
        ImageView successMascot = new ImageView(this);
        successMascot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap successBmp = assetBitmap("mascot/success.webp", 3);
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
        popIn(box); bounceDrop(successMascot); wiggle(successMascot);
        main.postDelayed(new Runnable() {
            @Override public void run() { finishSuccess(overlay); }
        }, 1150);
    }

    /** Close the success overlay and run its navigation exactly once.
     *  Back-press during the success animation finishes it instead of
     *  falling through to the editor draft prompt for a saved product. */
    private void finishSuccess(FrameLayout overlay) {
        if (successOverlay != overlay) return;
        successOverlay = null;
        Runnable after = successAfter;
        successAfter = null;
        if (overlay.getParent() != root) return;
        cancelViewTreeAnimations(overlay);
        root.removeView(overlay);
        if (backOverlay == overlay) backOverlay = null;
        if (after != null) after.run();
    }

    /** Custom pop-in confirm dialog (replaces plain AlertDialog). */
    private void confirmDialog(String title, String message, String positive,
                               final Runnable onPositive) {
        dismissBackOverlay();
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        final LinearLayout box = column();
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
                if (backOverlay == overlay) backOverlay = null;
                exitDown(overlay, box, null);
            }
        });
        btns.addView(cancel, weightedCard(0, 0, 6, 0));
        Button ok = primaryButton(positive);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (backOverlay == overlay) backOverlay = null;
                exitDown(overlay, box, onPositive);
            }
        });
        btns.addView(ok, weightedCard(6, 0, 0, 0));
        box.addView(btns, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        p.setMargins(dp(30), 0, dp(30), 0);
        overlay.addView(box, p);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(overlay); if (backOverlay == overlay) backOverlay = null; }
        });
        box.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        slideUpSheet(box);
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
                    // Proper gear: 8 trapezoid teeth + ring + centre hole
                    // (old spoke lines looked like a sun).
                    for (int i = 0; i < 8; i++) {
                        canvas.save();
                        canvas.rotate(i * 45f, 12*u, 12*u);
                        Path tooth = new Path();
                        tooth.moveTo(10.2f*u, 6.4f*u); tooth.lineTo(10.7f*u, 2.8f*u);
                        tooth.lineTo(13.3f*u, 2.8f*u); tooth.lineTo(13.8f*u, 6.4f*u);
                        tooth.close();
                        canvas.drawPath(tooth, paint);
                        canvas.restore();
                    }
                    canvas.drawCircle(12*u, 12*u, 5.6f*u, paint);
                    canvas.drawCircle(12*u, 12*u, 2.2f*u, paint);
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

    /** Original full A1 logo (panda + A-One Gifts & Decor banner),
     *  never cropped. Shown as a rounded logo chip. */
    private Bitmap logoBitmap() {
        return assetBitmap("logo_hires.webp", 1);
    }

    // ================= splash / opening animation =================
    private void showSplash() {
        inMainShell = false;
        backOverlay = null;
        clearContainer(root);
        FrameLayout splash = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.parseColor("#3A0F2A"), cBg}
                     : new int[]{Color.parseColor("#FFD6EC"), Color.parseColor("#FFF5FA")});
        splash.setBackground(bg);
        // No splash frame image: frame_00.webp has the logo baked in,
        // which showed a second logo behind the centre logo.
        addLiveBackground(splash);

        LinearLayout center = column();
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        final ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap hires = logoBitmap();
        if (hires != null) logo.setImageBitmap(hires);
        else try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 36);
        elevate(logo, 8, 36);
        FrameLayout logoWrap = new FrameLayout(this);
        final View logoRing = new View(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dp(3), cPrimary);
        logoRing.setBackground(ringBg);
        logoRing.setAlpha(0f);
        logoWrap.addView(logoRing, new FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER));
        logoWrap.addView(logo, new FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER));
        center.addView(logoWrap, lp(dp(196), dp(196)));

        // App name, letter by letter
        LinearLayout nameRow = row();
        nameRow.setGravity(Gravity.CENTER);
        String appName = "A1 Gifts & Decor";
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        float nameSize = widthDp < 360 ? 26 : (widthDp < 410 ? 30 : 34);
        for (int i = 0; i < appName.length(); i++) {
            TextView ch = text(String.valueOf(appName.charAt(i)), nameSize, cText, true);
            nameRow.addView(ch);
        }
        center.addView(nameRow, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 20, 0, 0));

        TextView sub = text("Premium Admin Panel", 16,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
        sub.setGravity(Gravity.CENTER);
        center.addView(sub, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));

        SplashProgressView splashBar = new SplashProgressView(this, 1600);
        center.addView(splashBar, lpMargins(dp(190), dp(10), 0, 30, 0, 0));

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
        // Splash entrance: logo pops, name letters rise one by one,
        // subtitle + footer fade up. All finish well before 1600ms.
        // Open-UI Luma splash: centred logo pulses/scales, then
        // settles while text staggers up. Ring expands + fades.
        popIn(logo);
        if (!reducedMotion()) {
            logoRing.setAlpha(0.85f);
            logoRing.setScaleX(0.82f); logoRing.setScaleY(0.82f);
            logoRing.animate().alpha(0f).scaleX(1.28f).scaleY(1.28f)
                    .setDuration(900).setStartDelay(120)
                    .setInterpolator(new DecelerateInterpolator(1.4f)).start();
        }
        for (int i = 0; i < nameRow.getChildCount(); i++)
            enter(nameRow.getChildAt(i), 120 + i * 35L);
        enter(sub, 420);
        enter(footer, 560);

        splashGeneration++;
        final int gen = splashGeneration;
        splashShowing = true;
        splashTransitionDone = false;
        splashView = splash;
        splashDeadlineMs = System.currentTimeMillis() + 1600;
        main.postDelayed(new Runnable() {
            @Override public void run() { attemptSplashTransition(gen); }
        }, 1600);
    }

    /** Move past the splash exactly once. If the splash/root is not
     *  attached yet (slow first layout, backgrounded start), retry
     *  briefly instead of giving up forever; after a grace period,
     *  transition anyway as long as the activity is alive. */
    private void attemptSplashTransition(final int gen) {
        if (gen != splashGeneration || !splashShowing || splashTransitionDone) return;
        if (isFinishing()) return;
        try { if (isDestroyed()) return; } catch (Exception ignored) { }
        boolean attached = root != null && root.isAttachedToWindow()
                && splashView != null && splashView.isAttachedToWindow();
        long now = System.currentTimeMillis();
        if (!attached && now < splashDeadlineMs + 5000) {
            main.postDelayed(new Runnable() {
                @Override public void run() { attemptSplashTransition(gen); }
            }, 150);
            return;
        }
        if (root == null) return;
        splashTransitionDone = true;
        splashShowing = false;
        splashView = null;
        if (!token.isEmpty() && user != null) {
            showMain("dashboard");
            refreshAll(true);
        } else {
            showLogin();
        }
    }

    // ================= login =================
    private void showLogin() {
        inEditor = false;
        inMainShell = false;
        backOverlay = null;
        lastDashboardBackAt = 0;
        clearContainer(root);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(liveBaseGradient());
        ImageView loginBg = assetBackground(dark ? "bg/dark_premium.webp" : "bg/tab_login.webp");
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
        Bitmap mascotBmp = assetBitmap("mascot/login.webp", 2);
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
        TextView sub = text("Restricted Access - Admin Gateway", 15, cMuted, false);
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

        final Button signIn = primaryButton("Access Admin Console");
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
                    body.put("context", "admin");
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
                        if (lastApiRetryAfter > 0) {
                            final int[] left = {lastApiRetryAfter};
                            signIn.setEnabled(false);
                            signIn.setAlpha(0.55f);
                            final Runnable[] tick = new Runnable[1];
                            tick[0] = new Runnable() {
                                @Override public void run() {
                                    if (left[0] <= 0) {
                                        signIn.setEnabled(true);
                                        signIn.setAlpha(1f);
                                        signIn.setText("Access Admin Console");
                                        error.setText("You can try again now.");
                                        return;
                                    }
                                    signIn.setText("Wait " + left[0] + "s");
                                    error.setText("Too many wrong attempts. Please wait "
                                            + left[0] + " seconds, then try again.");
                                    left[0]--;
                                    main.postDelayed(tick[0], 1000);
                                }
                            };
                            tick[0].run();
                        } else {
                            String msg = message;
                            if (lastApiAttemptsRemaining >= 0
                                    && !msg.toLowerCase().contains("attempt")) {
                                msg = msg + " " + lastApiAttemptsRemaining
                                        + " attempt(s) left before a short pause.";
                            }
                            error.setText(msg);
                        }
                        shake(card);
                    }
                });
            }
        });
        page.addView(card);
        TextView secureNote = text("Attempts are logged. 5 wrong attempts pause sign-in for 60 seconds - never permanently, so the shop owner can always try again.",
                12, cMuted, false);
        secureNote.setGravity(Gravity.CENTER);
        page.addView(secureNote, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, 14, 12, 0));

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
    // Short nav labels: 6 equal items on a narrow phone give each
    // ~53dp; "Dashboard"/"Customers" at 10sp bold are wider than
    // that and got clipped by the pill/bar edge.
    private static final String[][] TABS = {
            {"dashboard", "Home"}, {"folders", "Folders"}, {"products", "Products"},
            {"customers", "Users"}, {"orders", "Orders"}, {"settings", "Settings"}};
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
        if (navPillAnimator != null) { navPillAnimator.cancel(); navPillAnimator = null; }
        clearContainer(root);
        FrameLayout shellWrap = new FrameLayout(this);
        shellWrap.setBackground(liveBaseGradient());
        ImageView tabBg = assetBackground(dark ? "bg/dark_premium.webp"
                : "bg/tab_" + tab + ".webp");
        tabBg.setAlpha(dark ? 0.65f : 0.52f);
        shellWrap.addView(tabBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addLiveBackground(shellWrap);
        LinearLayout shell = column();

        // header with gradient strip
        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        final ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap pandaBmp = logoBitmap();
        if (pandaBmp != null) logo.setImageBitmap(pandaBmp);
        else try { logo.setImageDrawable(getDrawable(R.mipmap.ic_launcher)); } catch (Exception ignored) { }
        squircleClip(logo, 14);
        logo.setContentDescription("A1 logo");
        logo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { spinOnce(v, 360f, 700); springPop(v, 0.78f); }
        });
        if (genuineNavigation) flipIn(logo);
        header.addView(logo, lp(dp(52), dp(52)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text("A1 Gifts & Decor", 19, cText, true));
        titles.addView(text("Premium Admin Panel", 13, cMuted, false));
        LinearLayout.LayoutParams tp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1;
        header.addView(titles, tp);
        final FrameLayout refreshBtn = new FrameLayout(this);
        refreshBtn.setContentDescription("Refresh");
        refreshBtn.setBackground(gradient(cAccent, cPrimaryDark, 999));
        elevate(refreshBtn, 5, 999);
        pressable(refreshBtn);
        final IconView refreshIcon = new IconView(this, IconView.REFRESH, Color.WHITE);
        refreshBtn.addView(refreshIcon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                spinOnce(refreshIcon, 720f, 900); springPop(refreshBtn, 0.8f);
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
        navLp.setMargins(dp(10), dp(4), dp(10), dp(12));
        shell.addView(bottomNav(), navLp);
        shellWrap.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(shellWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Entrance once per genuine navigation; same-screen rebuilds
        // (dark toggle) stay instant. Old screen already cleared
        // above, so no ghost/overlap is possible.
        renderTab(genuineNavigation, genuineNavigation);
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
                                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                            pp.setMargins(0, dp(18), 0, 0);
                            root.addView(pill[0], pp);
                        }
                        int pct = Math.min(100, Math.round(100f * dy / threshold));
                        pill[0].setText(dy >= threshold ? "Release to refresh"
                                : "Pull to refresh  " + pct + "%");
                        float sc = 0.85f + 0.15f * Math.min(1f, dy / threshold);
                        pill[0].setScaleX(sc); pill[0].setScaleY(sc);
                        pill[0].setRotation(reducedMotion() ? 0f
                                : -8f + 16f * Math.min(1f, dy / threshold));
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

    /** Bottom navigation: 6 equal items, short labels (Home/Folders/
     *  Products/Users/Orders/Settings) fully visible, active pill
     *  inset INSIDE its item, sliding smoothly from the previous tab
     *  to the active one. Pill width never stretches and it is
     *  clipped by the bar, so labels are never covered/clipped. */
    private View bottomNav() {
        final FrameLayout wrap = new FrameLayout(this);
        GradientDrawable barBg = rounded(cCard, 32);
        barBg.setStroke(dp(1), cBorder);
        wrap.setBackground(barBg);
        wrap.setClipChildren(true);
        wrap.setClipToPadding(true);
        wrap.setPadding(dp(6), dp(6), dp(6), dp(6));
        elevate(wrap, 10, 32);

        final LinearLayout nav = row();
        nav.setClipChildren(false);
        nav.setClipToPadding(false);
        final View pill = new View(this);
        pill.setBackground(gradient(cAccent, cPrimaryDark, 16));
        squircleClip(pill, 16);
        pill.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(44), dp(44),
                Gravity.LEFT | Gravity.CENTER_VERTICAL);
        pillLp.leftMargin = 0;
        pillLp.topMargin = 0;
        // FrameLayout already offsets children by wrap padding (6dp).
        // Adding topMargin on top of that pushed the pill 6dp down
        // (daba/neeche) and translationX double-counted padding,
        // pushing it 6dp right. Gravity centres it vertically;
        // translation below subtracts the padding offset.
        wrap.addView(pill, pillLp);
        wrap.addView(nav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        final int activeIndex = tabIndex(currentTab);
        final int fromIndex = prevTabIndex;
        final LinearLayout[] items = new LinearLayout[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            final String tab = TABS[i][0];
            final int index = i;
            boolean active = i == activeIndex;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(1), dp(5), dp(1), dp(5));
            item.setClipChildren(false);
            item.setClipToPadding(false);
            final IconView icon = new IconView(this, TAB_ICONS[i], active ? Color.WHITE : cMuted);
            item.addView(icon, lp(dp(22), dp(22)));
            TextView labelView = text(TABS[i][1], 9, active ? Color.WHITE : cMuted, true);
            labelView.setSingleLine(true);
            labelView.setMaxLines(1);
            labelView.setEllipsize(null);
            // Font padding on: "Settings" descender was clipped without
            // it. Autosize: at large system fonts "Products"/"Settings"
            // shrink to fit the ~54dp item instead of clipping both sides.
            labelView.setIncludeFontPadding(true);
            autoSize(labelView, 7, 9);
            item.setContentDescription(TABS[i][1]);
            labelView.setLetterSpacing(-0.03f);
            labelView.setGravity(Gravity.CENTER);
            item.addView(labelView, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
            LinearLayout.LayoutParams ip = lp(0, ViewGroup.LayoutParams.MATCH_PARENT);
            ip.weight = 1;
            ip.setMargins(0, 0, 0, 0);
            item.setLayoutParams(ip);
            items[i] = item;
            if (active && shellEntranceArmed && !reducedMotion()) popIn(icon);
            pressable(item);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (index == tabIndex(currentTab)) {
                        if (mainScroll != null) mainScroll.scrollTo(0, 0);
                        return;
                    }
                    categoryFilter = null;
                    stockFilter = null;
                    // Instant tab switch only. No refreshAll here: it
                    // re-rendered the whole list a second later and
                    // looked like blinking. Data refreshes via the
                    // refresh button / pull-to-refresh / login.
                    showMain(tab);
                }
            });
            nav.addView(item);
        }
        // Position pill at layout time, inset 2dp inside the active
        // item; on a genuine tab change it slides from the previous
        // item to the active one (same width, no stretch/jump).
        final boolean[] pillPlaced = {false};
        final Runnable placePill = new Runnable() {
            @Override public void run() {
                if (nav.getWidth() == 0) return;
                View activeItem = items[activeIndex];
                int pillW = Math.max(dp(40), activeItem.getWidth() - dp(10));
                FrameLayout.LayoutParams pp =
                        (FrameLayout.LayoutParams) pill.getLayoutParams();
                pp.width = pillW;
                pp.height = dp(44);
                pp.topMargin = 0;
                pp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
                pill.setLayoutParams(pp);
                float targetX = nav.getLeft() + activeItem.getLeft()
                        + (activeItem.getWidth() - pillW) / 2f;
                float minX = nav.getLeft();
                float maxX = nav.getLeft() + nav.getWidth() - pillW;
                targetX = Math.max(minX, Math.min(targetX, maxX));
                // Pill base left already includes wrap padding; convert
                // desired absolute left into a translation.
                targetX -= wrap.getPaddingLeft();
                pill.setScaleX(1f);
                pill.setScaleY(1f);
                pill.setAlpha(1f);
                pill.setVisibility(View.VISIBLE);
                if (!pillPlaced[0] && shellEntranceArmed && fromIndex != activeIndex
                        && fromIndex >= 0 && fromIndex < items.length) {
                    View fromItem = items[fromIndex];
                    float fromX = nav.getLeft() + fromItem.getLeft()
                            + (fromItem.getWidth() - pillW) / 2f;
                    fromX = Math.max(minX, Math.min(fromX, maxX));
                    fromX -= wrap.getPaddingLeft();
                    if (reducedMotion()) {
                        pill.setTranslationX(targetX);
                        pill.setScaleX(1f); pill.setScaleY(1f);
                    } else {
                    pill.setTranslationX(fromX);
                    if (navPillAnimator != null) navPillAnimator.cancel();
                    final float dist = Math.abs(targetX - fromX);
                    final float settleX = targetX;
                    navPillAnimator = ValueAnimator.ofFloat(fromX, targetX);
                    navPillAnimator.setDuration(420);
                    // Open-UI Neuecast bottom-tabs: pill morphs/slides
                    // with spring overshoot, anchored in the dock.
                    navPillAnimator.setInterpolator(new OvershootInterpolator(0.9f));
                    navPillAnimator.addUpdateListener(
                            new ValueAnimator.AnimatorUpdateListener() {
                                @Override public void onAnimationUpdate(ValueAnimator a) {
                                    pill.setTranslationX((Float) a.getAnimatedValue());
                                    float f = a.getAnimatedFraction();
                                    float stretch = (float) Math.sin(Math.min(1f, f) * Math.PI);
                                    float amt = Math.min(0.22f, dist / Math.max(1f, dp(220)));
                                    pill.setScaleX(1f + stretch * amt);
                                    pill.setScaleY(1f - stretch * amt * 0.35f);
                                }
                            });
                    navPillAnimator.addListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator a) {
                            pill.setTranslationX(settleX);
                            pill.setScaleX(1f); pill.setScaleY(1f);
                        }
                        @Override public void onAnimationCancel(Animator a) {
                            pill.setScaleX(1f); pill.setScaleY(1f);
                        }
                    });
                    navPillAnimator.start();
                    }
                } else {
                    // Resize/rotation/font change: snap to the active
                    // item at the new width instead of keeping a stale
                    // pill width/position that clips labels.
                    if (navPillAnimator != null && pillPlaced[0]) {
                        navPillAnimator.cancel(); navPillAnimator = null;
                    }
                    pill.setTranslationX(targetX);
                }
                pillPlaced[0] = true;
            }
        };
        nav.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int orr, int ob) {
                if (r - l != orr - ol || !pillPlaced[0]) placePill.run();
            }
        });
        return wrap;
    }

    private void renderTab(boolean animateEntrance) {
        renderTab(animateEntrance, false);
    }

    private void renderTab(boolean animateEntrance, boolean scrollTop) {
        if (contentBox == null) return;
        // In-place re-renders (refresh, chips, dark toggle, delete)
        // keep the scroll position; only genuine navigation and
        // sub-page open/close jump to the top. Rebuilding collapses
        // the content height, so restore after layout.
        final int keepScrollY = (!scrollTop && mainScroll != null)
                ? mainScroll.getScrollY() : 0;
        // Old views cancelled+removed before new ones are added:
        // entrance animates ONLY the new screen, never a ghost.
        // If data has not arrived yet, defer the one entrance to the
        // real content (skeleton -> content), not the placeholder.
        boolean deferEntrance = animateEntrance && products.isEmpty()
                && !"settings".equals(currentTab);
        if (deferEntrance) pendingEntranceToken = screenInstanceSeq;
        else if (pendingEntranceToken != screenInstanceSeq || animateEntrance) {
            entrancePlayedToken = screenInstanceSeq;
            pendingEntranceToken = -1;
        }
        clearContainer(contentBox);
        if (mainScroll != null && scrollTop) mainScroll.scrollTo(0, 0);
        entranceMotionArmed = animateEntrance && !deferEntrance;
        if ("dashboard".equals(currentTab)) renderDashboard();
        else if ("folders".equals(currentTab)) renderFolders();
        else if ("products".equals(currentTab)) renderProducts();
        else if ("customers".equals(currentTab)) renderCustomers();
        else if ("orders".equals(currentTab)) renderOrders();
        else renderSettings();
        // Single-layer transition: cancel/reset the container itself.
        // No whole-content directional slide on top of child stagger;
        // that double transform left old/new ghost overlap in video.
        contentBox.animate().cancel();
        resetViewState(contentBox);
        if (entranceMotionArmed) stagger(contentBox, 30);
        entranceMotionArmed = false;
        if (keepScrollY > 0 && mainScroll != null) {
            final ScrollView sc = mainScroll;
            sc.post(new Runnable() {
                @Override public void run() { sc.scrollTo(0, keepScrollY); }
            });
        }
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
        Bitmap emptyBmp = assetBitmap("mascot/empty.webp", 3);
        if (emptyBmp != null) mascot.setImageBitmap(emptyBmp);
        squircleClip(mascot, 28);
        card.addView(mascot, lp(dp(118), dp(118)));
        flipIn(mascot); wiggle(mascot);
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
        clearContainer(contentBox);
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
            alphaPulseLoop(card, i * 140L);
        }
        // No skeleton entrance: the real content plays the one entrance
        // when data arrives (pending token), not the placeholder.
        if (entrancePlayedToken != screenInstanceSeq)
            pendingEntranceToken = screenInstanceSeq;
    }

    // ================= data refresh =================
    private void refreshAll(final boolean showSpinner) {
        if (refreshingAll) { refreshQueued = true; return; }
        refreshingAll = true;
        final int generation = ++refreshGeneration;
        if (showSpinner && products.isEmpty()) showSkeletons();
        else if (showSpinner) setLoading(true, "Loading store data...");
        // Six calls below (stats/products/folders/customers/monthly/
        // orders). This was 5, so the last dataset to arrive never
        // rendered and its tab looked stale/ghosted.
        final int[] pending = {6};
        final boolean[] failed = {false};
        ApiCallback done = new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                finish();
            }
            @Override public void onError(String message, int code) {
                if (generation != refreshGeneration) return;
                if (code == 401) {
                    // Six parallel 401s must expire the session once,
                    // not rebuild the login screen six times (blink).
                    if (!failed[0]) {
                        failed[0] = true;
                        refreshingAll = false;
                        refreshQueued = false;
                        sessionExpired();
                    }
                    return;
                }
                if (!failed[0]) { failed[0] = true; toast(message); }
                finish();
            }
            private void finish() {
                pending[0]--;
                if (pending[0] <= 0) {
                    refreshingAll = false;
                    setLoading(false, "");
                    if (refreshQueued) {
                        refreshQueued = false;
                        refreshAll(false);
                        return;
                    }
                    if (!inEditor && inMainShell) {
                        boolean pendingEntrance =
                                pendingEntranceToken == screenInstanceSeq
                                && entrancePlayedToken != screenInstanceSeq;
                        pendingEntranceToken = -1;
                        renderTab(pendingEntrance, pendingEntrance);
                    }
                }
            }
        };
        api("GET", "/api/admin/stats", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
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
                if (generation != refreshGeneration) return;
                products.clear();
                JSONArray arr = json.optJSONArray("products");
                if (arr != null) for (int i = 0; i < arr.length(); i++) products.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
        api("GET", "/api/admin/folders", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                categories.clear();
                JSONArray arr = json.optJSONArray("folders");
                if (arr != null) for (int i = 0; i < arr.length(); i++) categories.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                if (generation != refreshGeneration) return;
                if (c == 401) { done.onError(m, c); return; }
                // Older backend without folder API: fall back to categories.
                api("GET", "/api/categories", null, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                        categories.clear();
                        JSONArray arr = json.optJSONArray("categories");
                        if (arr != null) for (int i = 0; i < arr.length(); i++) categories.add(arr.optJSONObject(i));
                        done.onOk(json);
                    }
                    @Override public void onError(String m2, int c2) { if (generation != refreshGeneration) return; done.onError(m2, c2); }
                });
            }
        });
        api("GET", "/api/admin/customers", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                customers.clear();
                JSONArray arr = json.optJSONArray("customers");
                if (arr != null) for (int i = 0; i < arr.length(); i++) customers.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) { done.onError(m, c); }
        });
        api("GET", "/api/admin/login-events/monthly", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                monthlyLogins.clear();
                JSONArray arr = json.optJSONArray("months");
                if (arr != null) for (int i = 0; i < arr.length(); i++) monthlyLogins.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                if (generation != refreshGeneration) return;
                // Older backend without Monthly Logins: show empty state,
                // no error toast for this optional section.
                if (c == 401) { done.onError(m, c); return; }
                monthlyLogins.clear();
                done.onOk(new JSONObject());
            }
        });
        api("GET", "/api/admin/orders", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                if (generation != refreshGeneration) return;
                orders.clear();
                JSONArray arr = json.optJSONArray("orders");
                if (arr != null) for (int i = 0; i < arr.length(); i++) orders.add(arr.optJSONObject(i));
                done.onOk(json);
            }
            @Override public void onError(String m, int c) {
                if (generation != refreshGeneration) return;
                if (c == 401) { done.onError(m, c); return; }
                orders.clear();
                done.onOk(new JSONObject());
            }
        });
    }

    private void sessionExpired() {
        refreshGeneration++; // stale in-flight callbacks must not render
        refreshingAll = false;
        refreshQueued = false;
        setLoading(false, "");
        uploadClose();
        token = "";
        user = null;
        statusFilter = "all"; folderSearch = "";
        products.clear(); categories.clear(); customers.clear();
        monthlyLogins.clear(); orders.clear(); stats = null;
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
        card.addView(new LivePinkBackgroundView(3, 1, false),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout inner = column();
        inner.setPadding(dp(20), dp(16), dp(20), dp(16));
        inner.setGravity(Gravity.BOTTOM);
        TextView countTv = text("0", 30, Color.WHITE, true);
        countUp(countTv, count);
        inner.addView(countTv);
        TextView cardTitle = text(title, 19, Color.WHITE, true);
        cardTitle.setMaxLines(1);
        cardTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoSize(cardTitle, 15, 19);
        inner.addView(cardTitle);
        TextView cardSub = text(subtitle, 12, Color.parseColor("#FFE7F2"), false);
        cardSub.setMaxLines(1);
        cardSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        inner.addView(cardSub);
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
        indicator.setAlpha(1f);
        // Hidden until sized/placed below: the initial 80dp width at
        // the left flashed under "Products" for a frame when
        // Decoration was the selected side.
        indicator.setVisibility(View.INVISIBLE);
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
                    if (index == selected[0] || halfWidth[0] <= 0) {
                        open.run();
                        return;
                    }
                    // Clean single-layer slide: cancel previous first,
                    // no stretch/squash/overshoot (those overlapped both
                    // labels), colours interpolate with indicator position,
                    // navigate exactly once on animation end.
                    selected[0] = index;
                    indicator.animate().cancel();
                    for (int j = 0; j < 2; j++)
                        for (int k = 0; k < 3; k++) labels[j][k].animate().cancel();
                    final float fromX = indicator.getTranslationX();
                    final float toX = index * halfWidth[0];
                    indicator.setScaleX(1f); indicator.setScaleY(1f);
                    if (reducedMotion()) {
                        indicator.setTranslationX(toX);
                        for (int j = 0; j < 2; j++) {
                            boolean sel = j == index;
                            labels[j][0].setTextColor(sel ? selectedTitle : idleTitle);
                            labels[j][1].setTextColor(sel ? selectedSub : idleSub);
                            labels[j][2].setTextColor(sel ? selectedTitle : idleTitle);
                        }
                        open.run();
                        return;
                    }
                    final boolean[] navigated = {false};
                    ValueAnimator slide = ValueAnimator.ofFloat(fromX, toX);
                    slide.setDuration(280);
                    slide.setInterpolator(new DecelerateInterpolator(1.8f));
                    slide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override public void onAnimationUpdate(ValueAnimator a) {
                            float x = (Float) a.getAnimatedValue();
                            indicator.setTranslationX(x);
                            indicator.setScaleX(1f); indicator.setScaleY(1f);
                            // Coverage of each half drives its text colour,
                            // so white text only appears over pink.
                            float cover1 = halfWidth[0] <= 0 ? index
                                    : Math.max(0f, Math.min(1f, x / halfWidth[0]));
                            float[] cover = {1f - cover1, cover1};
                            android.animation.ArgbEvaluator ev =
                                    new android.animation.ArgbEvaluator();
                            for (int j = 0; j < 2; j++) {
                                labels[j][0].setTextColor((Integer) ev.evaluate(
                                        cover[j], idleTitle, selectedTitle));
                                labels[j][1].setTextColor((Integer) ev.evaluate(
                                        cover[j], idleSub, selectedSub));
                                labels[j][2].setTextColor((Integer) ev.evaluate(
                                        cover[j], idleTitle, selectedTitle));
                            }
                        }
                    });
                    slide.addListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator a) {
                            indicator.setTranslationX(toX);
                            indicator.setScaleX(1f); indicator.setScaleY(1f);
                            for (int j = 0; j < 2; j++) {
                                boolean sel = j == index;
                                labels[j][0].setTextColor(sel ? selectedTitle : idleTitle);
                                labels[j][1].setTextColor(sel ? selectedSub : idleSub);
                                labels[j][2].setTextColor(sel ? selectedTitle : idleTitle);
                            }
                            if (!navigated[0] && wrap.isAttachedToWindow()) {
                                navigated[0] = true;
                                open.run();
                            }
                        }
                        @Override public void onAnimationCancel(Animator a) {
                            indicator.setScaleX(1f); indicator.setScaleY(1f);
                        }
                    });
                    slide.start();
                }
            });
            options.addView(side);
        }
        wrap.addView(options, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Size/place the indicator once laid out: exactly half the inner
        // width, clamped inside the bordered oval on both sides.
        wrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int orr, int ob) {
                int inner = wrap.getWidth() - wrap.getPaddingLeft() - wrap.getPaddingRight();
                if (inner <= 0) return;
                float newHalf = inner / 2f;
                // Only place on first layout / real width change. Resetting
                // translation on every layout fought the slide animator
                // and produced ghost frames.
                if (Math.abs(newHalf - halfWidth[0]) < 0.5f
                        && indicator.getVisibility() == View.VISIBLE) return;
                halfWidth[0] = newHalf;
                FrameLayout.LayoutParams ip =
                        (FrameLayout.LayoutParams) indicator.getLayoutParams();
                ip.width = Math.round(halfWidth[0]);
                ip.height = ViewGroup.LayoutParams.MATCH_PARENT;
                indicator.setLayoutParams(ip);
                indicator.setTranslationX(selected[0] * halfWidth[0]);
                indicator.setAlpha(1f);
                indicator.setVisibility(View.VISIBLE);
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
        ImageView heroBg = assetBackground(dark ? "bg/dark.webp" : "bg/rose.webp");
        heroBg.setAlpha(0.55f);
        hero.addView(heroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hero.addView(new LivePinkBackgroundView(4, 2, false),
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
        TextView helloName = text(displayName(), 27, Color.WHITE, true);
        helloName.setMaxLines(1);
        helloName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroInner.addView(helloName);
        TextView tag = text("Your store at a glance - products, folders and customers.", 13,
                Color.parseColor("#FFE7F2"), false);
        tag.setMaxLines(2);
        tag.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tag.setPadding(0, dp(4), 0, 0);
        heroInner.addView(tag);
        hero.addView(heroInner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView heroMascot = new ImageView(this);
        heroMascot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap welcomeBmp = assetBitmap("mascot/welcome.webp", 3);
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
                "1-5 pieces left", lowCount, "bg/rose.webp",
                Color.parseColor("#F5A623"), Color.parseColor("#E8820C"),
                new Runnable() {
                    @Override public void run() {
                        stockFilter = "low"; sectionFilter = "all"; statusFilter = "all"; categoryFilter = null; productSearch = ""; sortMode = "stock_low";
                        showMain("products");
                    }
                }), weightedCard(0, 0, 8, 0));
        stockOptions.addView(sectionOptionCard("Out of Stock",
                "Needs restocking", outCount, "bg/dark.webp",
                Color.parseColor("#F0524F"), Color.parseColor("#B91C1C"),
                new Runnable() {
                    @Override public void run() {
                        stockFilter = "out"; sectionFilter = "all"; statusFilter = "all"; categoryFilter = null; productSearch = ""; sortMode = "stock_low";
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
        List<JSONObject> recent = new ArrayList<>();
        for (JSONObject p : products)
            if ("active".equals(p.optString("status", "active"))) recent.add(p);
        Collections.sort(recent, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                return b.optString("updated_at", "").compareTo(a.optString("updated_at", ""));
            }
        });
        int shown = 0;
        for (JSONObject p : recent) {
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
        card.setMinimumHeight(dp(106));
        TextView t = text(labelText, 12, cText, true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoSize(t, 10, 12);
        card.addView(t, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        pressable(card);
        final FrameLayout badgeRef = badge;
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (reducedMotion()) { action.run(); return; }
                spinOnce(badgeRef, 360f, 520); springPop(badgeRef, 0.7f); wiggle(v);
                main.postDelayed(new Runnable() {
                    @Override public void run() { if (v.isAttachedToWindow()) action.run(); }
                }, 300);
            }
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
        flipIn(badge);
        TextView val = text("0", 29,
                dark ? Color.parseColor("#FF9CCB") : cPrimaryDark, true);
        val.setPadding(0, dp(8), 0, 0);
        card.addView(val);
        countUp(val, value);
        TextView statLabel = text(labelText, 13, cMuted, true);
        statLabel.setMaxLines(1);
        statLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoSize(statLabel, 11, 13);
        card.addView(statLabel);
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
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 10));
        final EditText folderSearchInput = input("Search folders", InputType.TYPE_CLASS_TEXT);
        folderSearchInput.setText(folderSearch);
        folderSearchInput.setSelection(folderSearch.length());
        folderSearchInput.setMinHeight(dp(52));
        folderSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                folderSearch = s.toString();
                if (pendingSearchRender != null) main.removeCallbacks(pendingSearchRender);
                pendingSearchRender = new Runnable() {
                    @Override public void run() { renderTab(false); }
                };
                main.postDelayed(pendingSearchRender, 250);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        contentBox.addView(folderSearchInput, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
        if (!folderSearch.isEmpty()) {
            folderSearchInput.post(new Runnable() {
                @Override public void run() {
                    folderSearchInput.requestFocus();
                    folderSearchInput.setSelection(folderSearchInput.getText().length());
                }
            });
        }
        if (categories.isEmpty()) {
            contentBox.addView(emptyCard("No folders yet. Tap Add New Folder to create your first folder."));
            return;
        }
        List<JSONObject> visibleFolders = new ArrayList<>();
        String fq = folderSearch.trim().toLowerCase(Locale.US);
        for (JSONObject c0 : categories) {
            if (fq.isEmpty() || c0.optString("name", "").toLowerCase(Locale.US).contains(fq))
                visibleFolders.add(c0);
        }
        if (visibleFolders.isEmpty()) {
            contentBox.addView(emptyCard("No folder found for \"" + folderSearch.trim() + "\"."));
            return;
        }
        LinearLayout gridRow = null;
        for (int i = 0; i < visibleFolders.size(); i++) {
            if (i % 2 == 0) {
                gridRow = row();
                gridRow.setGravity(Gravity.TOP);
                contentBox.addView(gridRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
            }
            final JSONObject cat = visibleFolders.get(i);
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
            name.setMaxLines(3);
            name.setMinLines(2);
            autoSize(name, 13, 16);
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
                    if (!reducedMotion()) {
                        v.setCameraDistance(dp(900));
                        v.animate().rotationY(16f).scaleX(0.94f).scaleY(0.94f)
                            .setDuration(220).setInterpolator(new DecelerateInterpolator(1.4f)).start();
                    }
                    categoryFilter = cat.optString("name", "");
                    // The folder's own section must win: a leftover
                    // Decoration/Products filter showed an empty list
                    // under this folder's heading.
                    statusFilter = "all";
                    sectionFilter = "decoration".equals(
                            cat.optString("section", "product"))
                            ? "decoration" : "product";
                    stockFilter = null;
                    if (reducedMotion()) showMain("products");
                    else main.postDelayed(new Runnable() {
                        @Override public void run() { showMain("products"); }
                    }, 230);
                }
            });
            gridRow.addView(card, weightedCard(i % 2 == 0 ? 0 : 6, 0, i % 2 == 0 ? 6 : 0, 0));
        }
        if (visibleFolders.size() % 2 == 1 && gridRow != null) {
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
                    "\"" + name + "\" has " + total + " product(s). "
                            + "Move them to another folder or delete them first, then this folder can be deleted.",
                    "OK", null);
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
        dismissBackOverlay();
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(text("Create New Folder", 19, cText, true));
        TextView msg = text("Enter a folder name. The product will go into this folder.", 14, cMuted, false);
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
            @Override public void onClick(View v) { root.removeView(overlay); if (backOverlay == overlay) backOverlay = null; }
        });
        btns.addView(cancel, weightedCard(0, 0, 6, 0));
        Button create = primaryButton("Create Folder");
        create.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String name = folderName.getText().toString().trim();
                if (name.length() < 2) { toast("Folder name is required."); shake(folderName); return; }
                root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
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
        dismissBackOverlay();
        final FrameLayout overlay = new FrameLayout(this);
        backOverlay = overlay;
        overlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        overlay.setClickable(true);
        LinearLayout box = column();
        box.setBackground(rounded(cCard, 34));
        squircleClip(box, 34);
        box.setPadding(dp(22), dp(20), dp(22), dp(18));
        box.addView(text("Which folder should this go in?", 19, cText, true));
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
            item.setMaxLines(2);
            item.setEllipsize(null);
            autoSize(item, 12, 15);
            if (catName.equals(editorFolder)) styleChoiceButton(item, true);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    editorFolder = catName;
                    editorFolderSection = editorSection;
                    root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
                    if (onPicked != null) onPicked.run();
                }
            });
            list.addView(item, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        }
        if (shown == 0) {
            list.addView(text("There is no folder in this section yet. Create a new folder.",
                    14, cMuted, false));
        }
        listScroll.addView(list);
        box.addView(listScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(Math.min(320, Math.max(64, shown * 60)))));
        Button createNew = primaryButton("+  Create New Folder");
        createNew.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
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
            @Override public void onClick(View v) { root.removeView(overlay); if (backOverlay == overlay) backOverlay = null; }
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
                    renderTab(false, true);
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
        searchRow.addView(searchIconWrap, lp(dp(54), dp(54)));
        final EditText search = input("Search products or Order ID", InputType.TYPE_CLASS_TEXT);
        search.setText(productSearch);
        search.setSelection(productSearch.length());
        search.setMinHeight(dp(54));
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

        final String[][] statusOptions = {{"all", "All Status"}, {"active", "Live Only"}, {"inactive", "Hidden Only"}};
        LinearLayout statusChips = row();
        for (int i = 0; i < statusOptions.length; i++) {
            final String value = statusOptions[i][0];
            Button chip = softButton(statusOptions[i][1]);
            chip.setTextSize(13);
            styleChoiceButton(chip, value.equals(statusFilter));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    statusFilter = value;
                    renderTab(false);
                }
            });
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1;
            cp.setMargins(dp(i == 0 ? 0 : 4), 0, dp(i == statusOptions.length - 1 ? 0 : 4), 0);
            statusChips.addView(chip, cp);
        }
        contentBox.addView(statusChips, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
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
                    confirmDialog("Delete draft?",
                            "Delete the saved product draft on this phone?",
                            "Delete", new Runnable() {
                                @Override public void run() {
                                    prefs.edit().remove("product_draft").apply();
                                    toast("Draft deleted.");
                                    renderTab(false);
                                }
                            });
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
                debounceSearch(new Runnable() {
                    @Override public void run() {
                        if (listBox.isAttachedToWindow()) fillProductList(listBox);
                    }
                });
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    /** Debounce search re-renders: rebuilding 150+ rows per keystroke
     *  is lag/blink; 180ms after typing stops is still instant-feeling. */
    private void debounceSearch(final Runnable render) {
        if (pendingSearchRender != null) main.removeCallbacks(pendingSearchRender);
        pendingSearchRender = render;
        main.postDelayed(render, 180);
    }

    private void fillProductList(LinearLayout listBox) {
        clearContainer(listBox);
        String q = productSearch.trim().toLowerCase();
        List<JSONObject> filtered = new ArrayList<>();
        boolean searching = !q.isEmpty();
        for (JSONObject p : products) {
            // Search finds existing items anywhere (incl. inactive "kk"):
            // while searching, folder/section/status/stock filters are ignored.
            if (!searching && categoryFilter != null && !categoryFilter.equals(p.optString("category", ""))) continue;
            if (!searching && !"all".equals(sectionFilter)
                    && !sectionFilter.equals(p.optString("section", "product"))) continue;
            if (!searching && !"all".equals(statusFilter)
                    && !statusFilter.equals(p.optString("status", "active"))) continue;
            if (!searching && stockFilter != null) {
                if (!"active".equals(p.optString("status", "active"))) continue;
                int st = p.optInt("stock", 0);
                if ("low".equals(stockFilter) && (st < 1 || st > 5)) continue;
                if ("out".equals(stockFilter) && st != 0) continue;
            }
            if (searching) {
                String hay = (p.optString("name", "") + " " + p.optString("category", "")
                        + " " + p.optString("sku", "") + " " + p.optString("description", "")
                        + " " + p.optString("section", "") + " " + p.optString("status", "")
                        + " a1-" + p.optInt("id", 0)).toLowerCase()
                        .replaceAll("[^a-z0-9]+", " ");
                boolean ok = true;
                for (String tok : q.replaceAll("[^a-z0-9]+", " ").trim().split(" ")) {
                    if (!tok.isEmpty() && !hay.contains(tok)) { ok = false; break; }
                }
                if (!ok) continue;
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
            @Override public void onClick(View v) { spinOnce(v, 360f, 560); springPop(v, 0.72f); shareProduct(p); }
        });
        shareBtn.setContentDescription("Share product");
        side.addView(shareBtn, lp(dp(48), dp(48)));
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
        searchRow.addView(searchIconWrap, lp(dp(54), dp(54)));
        final EditText search = input("Search name, mobile, code, address or message",
                InputType.TYPE_CLASS_TEXT);
        search.setText(orderSearch);
        search.setSelection(orderSearch.length());
        search.setMinHeight(dp(54));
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
                debounceSearch(new Runnable() {
                    @Override public void run() {
                        if (listBox.isAttachedToWindow()) fillOrderList(listBox);
                    }
                });
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void fillOrderList(final LinearLayout listBox) {
        final int keepY = mainScroll != null ? mainScroll.getScrollY() : 0;
        clearContainer(listBox);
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
                    + o.optString("customer_address", "") + " "
                    + o.optString("customer_message", "") + " "
                    + o.optString("status", "pending") + " "
                    + o.optString("code", "")).toLowerCase();
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            LinearLayout card = column();
            card.setBackground(cardBg());
            elevate(card, 3);
            card.setPadding(dp(18), dp(14), dp(18), dp(16));
            card.addView(text(o.optString("customer_name", "Customer"), 17, cText, true));
            card.addView(text(o.optString("code", "") + "  -  " + o.optString("created_at", ""), 12, cMuted, false));
            // Order status badge: Pending (amber) / Accepted (green).
            // Orders from an older backend have no status yet and are
            // treated as pending.
            final boolean orderAccepted =
                    "accepted".equalsIgnoreCase(o.optString("status", "pending").trim());
            LinearLayout statusRow = row();
            statusRow.setPadding(0, dp(8), 0, 0);
            TextView statusBadge = text(orderAccepted ? "Accepted" : "Pending",
                    12, Color.WHITE, true);
            statusBadge.setPadding(dp(12), dp(4), dp(12), dp(4));
            statusBadge.setBackground(rounded(orderAccepted ? cGreen : cAmber, 999));
            squircleClip(statusBadge, 999);
            statusRow.addView(statusBadge, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            String acceptedAt = o.optString("accepted_at", "").trim();
            if (orderAccepted && !acceptedAt.isEmpty() && !"null".equals(acceptedAt)) {
                TextView acceptedAtView = text("  " + acceptedAt, 12, cMuted, false);
                acceptedAtView.setMaxLines(1);
                acceptedAtView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams aap = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                aap.weight = 1;
                statusRow.addView(acceptedAtView, aap);
            }
            card.addView(statusRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            String custAddress = o.optString("customer_address", "").trim();
            if (!custAddress.isEmpty())
                card.addView(text("Address: " + custAddress, 13, cText, false),
                        lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));
            String custMessage = o.optString("customer_message", "").trim();
            if (!custMessage.isEmpty())
                card.addView(text("Message: " + custMessage, 13, cText, false),
                        lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 0));
            JSONArray items = o.optJSONArray("items");
            final boolean expanded = expandedOrders.contains(o.optString("code", ""));
            if (expanded) springPop(card, 0.94f);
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
                    TextView itemName = text(it.optString("name", "Product"), 14, cText, true);
                    itemName.setMaxLines(2);
                    itemName.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    info.addView(itemName);
                    info.addView(text("Order ID: " + it.optString("sku", "") + "  -  Qty " + it.optInt("qty", 1), 12, cMuted, false));
                    LinearLayout.LayoutParams iip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                    iip.weight = 1;
                    rowItem.addView(info, iip);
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
            if (!orderAccepted) {
                final Button acceptOrder = primaryButton("Order Accepted");
                acceptOrder.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String code = o.optString("code", "").trim();
                        if (code.isEmpty()) {
                            toast("No order code for this order.");
                            return;
                        }
                        // One tap only: disable while the request runs
                        // so a double tap cannot accept twice.
                        acceptOrder.setEnabled(false);
                        acceptOrder.setText("Accepting...");
                        api("POST", "/api/orders/" + Uri.encode(code) + "/accept",
                                new JSONObject(), new ApiCallback() {
                            @Override public void onOk(JSONObject json) {
                                try {
                                    o.put("status", "accepted");
                                    JSONObject updated = json.optJSONObject("order");
                                    String at = updated != null
                                            ? updated.optString("accepted_at", "")
                                            : json.optString("accepted_at", "");
                                    if (!at.isEmpty()) o.put("accepted_at", at);
                                } catch (Exception ignored) { }
                                toast("Order accepted.");
                                if (listBox.isAttachedToWindow()) fillOrderList(listBox);
                                refreshOrdersOnly(listBox);
                            }
                            @Override public void onError(String m, int c) {
                                acceptOrder.setEnabled(true);
                                acceptOrder.setText("Order Accepted");
                                toast(m);
                            }
                        });
                    }
                });
                card.addView(acceptOrder, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
            }
            // Normalize like the Customers tab: stored numbers may
            // already carry +91, which used to become +91+91... in
            // the dialer / wa.me link and fail.
            String digits = o.optString("customer_mobile", "").replaceAll("[^0-9]", "");
            if (digits.length() == 10) digits = "91" + digits;
            final String mobile = digits;
            LinearLayout actions = row();
            Button call = softButton("Call Customer");
            call.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (mobile.length() < 10) { toast("No valid mobile number for this order."); return; }
                    try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:+" + mobile))); }
                    catch (Exception e) { toast("Calling is not available."); }
                }
            });
            LinearLayout.LayoutParams ap = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT); ap.weight = 1;
            actions.addView(call, ap);
            Button wa = softButton("WhatsApp");
            wa.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (mobile.length() < 10) { toast("No valid mobile number for this order."); return; }
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + mobile))); }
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
                                    + Uri.encode(o.optString("code", ""))))); }
                    catch (Exception e) { toast("Browser is not available."); }
                }
            });
            card.addView(viewFull, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            Button copyLink = softButton("Copy Order Link");
            copyLink.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        ClipboardManager cm = (ClipboardManager)
                                getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                        String oc = o.optString("code", "");
                        if (oc.isEmpty() || cm == null) {
                            toast("No order link for this order."); return;
                        }
                        cm.setPrimaryClip(ClipData.newPlainText("A1 order link",
                                "https://aonegiftsanddecor.pages.dev/order?code="
                                        + Uri.encode(oc)));
                        toast("Order link copied.");
                    } catch (Exception e) { toast("Could not copy the link."); }
                }
            });
            card.addView(copyLink, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            Button deleteOrder = softButton("Delete Order");
            deleteOrder.setTextColor(cRed);
            deleteOrder.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmDialog("Delete order?", "Delete order " + o.optString("code", "") + "?", "Delete",
                            new Runnable() {
                                @Override public void run() {
                                    api("DELETE", "/api/admin/orders/" + Uri.encode(o.optString("code", "")), null, new ApiCallback() {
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
        if (keepY > 0 && mainScroll != null) {
            final ScrollView sc = mainScroll;
            sc.post(new Runnable() {
                @Override public void run() { sc.scrollTo(0, keepY); }
            });
        }
    }

    /** Re-fetch only the orders list (e.g. after accepting an order)
     *  and repaint it in place, keeping search text and scroll. A
     *  failed refresh keeps the locally updated list instead of
     *  blanking it. */
    private void refreshOrdersOnly(final LinearLayout listBox) {
        api("GET", "/api/admin/orders", null, new ApiCallback() {
            @Override public void onOk(JSONObject json) {
                JSONArray arr = json.optJSONArray("orders");
                if (arr != null) {
                    orders.clear();
                    for (int i = 0; i < arr.length(); i++)
                        orders.add(arr.optJSONObject(i));
                }
                if (listBox.isAttachedToWindow()) fillOrderList(listBox);
            }
            @Override public void onError(String m, int c) {
                if (c == 401) sessionExpired();
            }
        });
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
                @Override public void onClick(View v) { monthlyPageOpen = false; renderTab(false, true); }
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
            @Override public void onClick(View v) { monthlyPageOpen = true; renderTab(false, true); }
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
        searchRow.addView(searchIconWrap, lp(dp(54), dp(54)));
        final EditText search = input("Search customer name or mobile number",
                InputType.TYPE_CLASS_TEXT);
        search.setText(customerSearch);
        search.setSelection(customerSearch.length());
        search.setMinHeight(dp(54));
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
                debounceSearch(new Runnable() {
                    @Override public void run() {
                        if (listBox.isAttachedToWindow()) fillCustomerList(listBox);
                    }
                });
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void fillCustomerList(LinearLayout listBox) {
        clearContainer(listBox);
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
            String mobileText = c.optString("mobile", "").replaceAll("[^0-9]", "");
            if (mobileText.length() > 10) mobileText = mobileText.substring(mobileText.length() - 10);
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
                    if (mobile.length() < 10) { toast("No valid mobile number for this customer."); return; }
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
                TextView monthlyName = text(masked.isEmpty() ? name : name + "  " + masked,
                        14, cText, true);
                monthlyName.setMaxLines(1);
                monthlyName.setEllipsize(android.text.TextUtils.TruncateAt.END);
                custInfo.addView(monthlyName);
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
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(false);
            // GitHub API rejects requests without a User-Agent.
            conn.setRequestProperty("User-Agent", "A1DecorationAdmin/" + APP_VERSION);
            if (githubApi) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirect without location");
                }
                current = new URL(new URL(current), location).toString();
                if (!current.startsWith("https://")) {
                    throw new IOException("Insecure redirect");
                }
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

    /** Score an asset name: higher is a better update-APK match. */
    private static int updateAssetScore(String name, String version) {
        if (name == null) return -1;
        String n = name.toLowerCase(Locale.US);
        if (!n.endsWith(".apk")) return -1;
        int score = 1;
        if (UPDATE_ASSET_NAME.equalsIgnoreCase(name)) score += 4;
        if (n.contains("gifts") && n.contains("decor")) score += 3;
        if (version != null && n.contains("v" + version)) score += 5;
        // A versioned asset for a DIFFERENT (stale) version must lose
        // to the legacy-name asset carrying the new build.
        Matcher vm = Pattern.compile("v(\\d+(?:\\.\\d+)+)\\.apk$").matcher(n);
        if (vm.find() && version != null && !vm.group(1).equals(version)) score -= 8;
        return score;
    }

    private static String readAll(HttpURLConnection conn) throws IOException {
        InputStream is = conn.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** A downloaded-but-not-installed update survives process death:
     *  Settings can offer Install again instead of re-downloading. */
    private void restorePendingUpdate() {
        try {
            File dir = new File(getCacheDir(), "updates");
            File part = new File(dir, UPDATE_ASSET_NAME + ".part");
            if (part.exists()) part.delete();
            File f = new File(dir, UPDATE_ASSET_NAME);
            if (!f.exists()) return;
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (info != null && getPackageName().equals(info.packageName)
                    && info.versionCode > APP_VERSION_CODE
                    && info.versionName != null) {
                pendingInstallFile = f;
                pendingInstallVersion = info.versionName;
            } else {
                // Already installed (or not ours): do not keep a stale
                // APK in cache forever.
                f.delete();
            }
        } catch (Exception ignored) { }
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
                // Honest, specific failure text. Never blame the internet
                // for a server/asset problem.
                String failureMessage = null;
                boolean rateLimited = false;

                // Up to 3 attempts for transient network/server errors.
                for (int attempt = 0; attempt < 3 && remoteVersion == null; attempt++) {
                    if (attempt > 0) {
                        try { Thread.sleep(900L * attempt); }
                        catch (InterruptedException ignored) { }
                    }
                    HttpURLConnection conn = null;
                    try {
                        conn = openGet(UPDATE_API_URL, true);
                        JSONObject release = new JSONObject(readAll(conn));
                        remoteVersion = parseReleaseVersion(release.optString("name", ""));
                        if (remoteVersion == null) {
                            remoteVersion = parseReleaseVersion(
                                    release.optString("body", ""));
                        }
                        if (remoteVersion == null) {
                            failureMessage = "Could not read the latest version "
                                    + "from the update server. Please try again later.";
                            break;
                        }
                        // Accept ANY .apk asset (versioned or legacy name),
                        // best match wins. Exact-name-only matching caused
                        // the false "internet problem" error.
                        JSONArray assets = release.optJSONArray("assets");
                        int bestScore = -1;
                        if (assets != null) {
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject asset = assets.optJSONObject(i);
                                if (asset == null) continue;
                                int score = updateAssetScore(
                                        asset.optString("name", ""), remoteVersion);
                                if (score > bestScore) {
                                    bestScore = score;
                                    downloadUrl = asset.optString(
                                            "browser_download_url", "");
                                    assetSize = asset.optLong("size", -1);
                                }
                            }
                        }
                        failureMessage = null;
                    } catch (Exception e) {
                        String msg = e.getMessage() == null ? "" : e.getMessage();
                        if (msg.contains("HTTP 403") || msg.contains("HTTP 429")) {
                            // Unauthenticated GitHub API rate limit.
                            rateLimited = true;
                            break;
                        } else if (e instanceof java.net.UnknownHostException
                                || e instanceof java.net.ConnectException
                                || e instanceof java.net.SocketTimeoutException) {
                            failureMessage = "Could not check for updates. "
                                    + "Check your internet connection and try again.";
                        } else {
                            failureMessage = "Could not check for updates ("
                                    + msg + "). Please try again.";
                        }
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }

                // API rate-limited: fall back to the public assets page,
                // which is not subject to the API limit.
                if (rateLimited && remoteVersion == null) {
                    HttpURLConnection conn = null;
                    try {
                        conn = openGet(UPDATE_FALLBACK_URL, false);
                        String html = readAll(conn);
                        Matcher m = Pattern.compile(
                                "A1-Gifts-Decor-Admin-v(\\d+(?:\\.\\d+)+)\\.apk")
                                .matcher(html);
                        // Several versioned APKs can be listed (old +
                        // new): the newest wins, not the first match.
                        while (m.find()) {
                            if (remoteVersion == null
                                    || compareVersions(m.group(1), remoteVersion) > 0) {
                                remoteVersion = m.group(1);
                            }
                        }
                        if (remoteVersion != null) {
                            downloadUrl = UPDATE_DOWNLOAD_BASE
                                    + "A1-Gifts-Decor-Admin-v" + remoteVersion + ".apk";
                            failureMessage = null;
                        } else if (html.contains(UPDATE_ASSET_NAME)) {
                            downloadUrl = UPDATE_DOWNLOAD_BASE + UPDATE_ASSET_NAME;
                            failureMessage = "Could not read the latest version "
                                    + "right now. Please try again in some time.";
                        }
                    } catch (Exception ignored) { }
                    finally {
                        if (conn != null) conn.disconnect();
                    }
                    if (remoteVersion == null && failureMessage == null) {
                        failureMessage = "The update server is busy right now. "
                                + "Please try again in some time.";
                    }
                }

                if (remoteVersion != null
                        && compareVersions(remoteVersion, APP_VERSION) > 0
                        && (downloadUrl == null || downloadUrl.isEmpty())) {
                    failureMessage = "Update v" + remoteVersion + " is available, "
                            + "but its download file is missing on the server. "
                            + "Please inform the developer.";
                }

                final String fVersion = remoteVersion;
                final String fUrl = downloadUrl;
                final long fSize = assetSize;
                final String fFailure = failureMessage;
                main.post(new Runnable() {
                    @Override public void run() {
                        updateChecking = false;
                        if (fFailure != null) {
                            setUpdateStatus(fFailure);
                            if (manual) toast(fFailure);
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
        dismissBackOverlay();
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
               .append(String.format(Locale.US, "%.1f MB", size / 1048576.0));
        }
        msg.append("\n\nThe update will download in the app, then Android "
                + "will ask you to confirm the installation.");
        TextView msgView = text(msg.toString(), 15, cMuted, false);
        msgView.setPadding(0, dp(8), 0, dp(18));
        box.addView(msgView);
        Button download = primaryButton("Download & Install");
        download.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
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
                root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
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
        popIn(box);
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
            public void onClick(View v) {
                updateDownloadCancelled = true;
                // Disconnect too: only flagging it left Cancel looking
                // stuck until the current read timed out (up to 60s).
                HttpURLConnection c = activeUpdateConn;
                if (c != null) c.disconnect();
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
        popIn(box);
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
                    activeUpdateConn = conn;
                    long total = expectedSize > 0 ? expectedSize : conn.getContentLengthLong();
                    InputStream is = conn.getInputStream();
                    FileOutputStream fos = new FileOutputStream(partFile);
                    byte[] buf = new byte[65536];
                    long downloaded = 0;
                    int lastPercent = -1;
                    int n;
                    try {
                        while ((n = is.read(buf)) != -1) {
                            if (n == 0) continue;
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
                                        if (updateProgressBar != null) {
                                            updateProgressBar.setIndeterminate(percent < 0);
                                            if (percent >= 0) {
                                                updateProgressBar.setProgress(percent);
                                            }
                                        }
                                        if (updateProgressText != null) {
                                            String text = percent >= 0
                                                    ? "Downloading... " + percent + "%"
                                                    : "Downloading...";
                                            text += "  (" + String.format(Locale.US,
                                                    "%.1f MB", fDownloaded / 1048576.0);
                                            if (fTotal > 0) {
                                                text += " of " + String.format(Locale.US,
                                                        "%.1f MB", fTotal / 1048576.0);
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
                    if (updateDownloadCancelled) cancelled = true;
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
                        if (info.versionName != null
                                && compareVersions(info.versionName, version) < 0) {
                            throw new IOException("Downloaded build v"
                                    + info.versionName + " is older than v" + version);
                        }
                        if (!sameSigningCert(partFile)) {
                            throw new IOException("Downloaded build is not "
                                    + "signed by the same key as this app");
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
                    // A disconnect from the Cancel button surfaces as an
                    // IO error here; that is a cancel, not a failure.
                    if (updateDownloadCancelled) cancelled = true;
                    else failure = e.getMessage();
                    if (partFile != null && partFile.exists()) partFile.delete();
                } finally {
                    activeUpdateConn = null;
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

    /** The update must carry the same signing certificate as the
     *  installed app (Android would reject it at install anyway;
     *  failing here gives an honest in-app message). Skipped only
     *  when a certificate cannot be read on this Android version. */
    private boolean sameSigningCert(File apk) {
        try {
            int flags = Build.VERSION.SDK_INT >= 28
                    ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                    : android.content.pm.PackageManager.GET_SIGNATURES;
            android.content.pm.PackageInfo archive = getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            android.content.pm.PackageInfo installed = getPackageManager()
                    .getPackageInfo(getPackageName(), flags);
            android.content.pm.Signature[] a = signaturesOf(archive);
            android.content.pm.Signature[] b = signaturesOf(installed);
            if (a == null || b == null || a.length == 0 || b.length == 0)
                return true;
            for (android.content.pm.Signature sa : a)
                for (android.content.pm.Signature sb : b)
                    if (sa.equals(sb)) return true;
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    private android.content.pm.Signature[] signaturesOf(
            android.content.pm.PackageInfo info) {
        if (info == null) return null;
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            android.content.pm.Signature[] s =
                    info.signingInfo.getApkContentsSigners();
            if (s != null && s.length > 0) return s;
        }
        return info.signatures;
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
        Bitmap logoBmp = assetBitmap("mascot/settings.webp", 3);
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

        Button changePasswordBtn = primaryButton(changePasswordOpen
                ? "Change Password  \u2304" : "Change Password  >");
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
            passError.setVisibility(View.GONE);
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
                        passError.setVisibility(View.VISIBLE);
                        shake(security);
                        return;
                    }
                    if (next.length() < 6) {
                        passError.setText("New password must be at least 6 characters.");
                        passError.setVisibility(View.VISIBLE);
                        shake(newPass);
                        return;
                    }
                    if (!next.equals(confirm)) {
                        passError.setText("New passwords do not match.");
                        passError.setVisibility(View.VISIBLE);
                        shake(confirmPass);
                        return;
                    }
                    passError.setText("");
                    passError.setVisibility(View.GONE);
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
                        public void onError(String message, int code) {
                            setLoading(false, "");
                            passError.setText(message);
                            passError.setVisibility(View.VISIBLE);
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
        LinearLayout motionRow = row();
        LinearLayout motionInfo = column();
        motionInfo.addView(text("Reduce Animations", 16, cText, true));
        motionInfo.addView(text("Calmer motion, faster feel", 13, cMuted, false));
        LinearLayout.LayoutParams mip = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        mip.weight = 1;
        motionRow.addView(motionInfo, mip);
        Switch motionSwitch = new Switch(this);
        styleSwitch(motionSwitch);
        motionSwitch.setChecked(prefs.getBoolean("reduce_motion", false));
        motionSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton button, boolean isChecked) {
                prefs.edit().putBoolean("reduce_motion", isChecked).apply();
                toast(isChecked ? "Animations reduced." : "Animations on.");
            }
        });
        motionRow.addView(motionSwitch, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        appCard.addView(motionRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));

        Button openPdf = softButton("Catalogue PDF Editor (browser sign-in)");
        openPdf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://aonegiftsanddecor.pages.dev/PDF"))); }
                catch (Exception e) { toast("Could not open the catalogue editor."); }
            }
        });
        appCard.addView(openPdf, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16, 0, 0));
        Button openStore = softButton("Open Live Store");
        openStore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://aonegiftsanddecor.pages.dev/"))); }
                catch (Exception e) { toast("Could not open the store."); }
            }
        });
        appCard.addView(openStore, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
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
        refreshGeneration++;
        refreshingAll = false;
        refreshQueued = false;
        token = "";
        user = null;
        products.clear();
        customers.clear();
        categories.clear();
        orders.clear();
        monthlyLogins.clear();
        expandedOrders.clear();
        stats = null;
        categoryFilter = null;
        stockFilter = null;
        sectionFilter = "all";
        productSearch = "";
        customerSearch = "";
        orderSearch = "";
        monthlyPageOpen = false;
        changePasswordOpen = false;
        prefs.edit().remove("token").remove("user").apply();
        toast("Signed out.");
        showLogin();
    }

    // ================= product editor =================
    private void showEditor(final JSONObject product) {
        inEditor = true;
        inMainShell = false;
        backOverlay = null;
        lastEditorMediaCount = -1;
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
        clearContainer(root);
        FrameLayout shellWrap = new FrameLayout(this);
        shellWrap.setBackground(liveBaseGradient());
        ImageView editorBg = assetBackground(dark ? "bg/dark_premium.webp" : "bg/tab_editor.webp");
        editorBg.setAlpha(dark ? 0.65f : 0.52f);
        shellWrap.addView(editorBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addLiveBackground(shellWrap);
        LinearLayout shell = column();
        LinearLayout header = row();
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        Button back = softButton("<  Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (uploadBusy) { toast("Please wait, work is in progress..."); uploadShow(); return; }
                leaveEditorWithDraftCheck();
            }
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

        Button pick = primaryButton("Add Photos & Videos");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (uploadBusy) { toast("Please wait, work is in progress..."); uploadShow(); return; }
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
        editorMediaInfo = text("", 13, cMuted, false);
        editorMediaInfo.setPadding(dp(2), dp(8), 0, 0);
        page.addView(editorMediaInfo);
        editorMediaGrid = column();
        page.addView(editorMediaGrid, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
                // Existing media must not pop on open (it double-animated
                // with the page stagger); only genuinely added cells pop.
                lastEditorMediaCount = editorMedia.length();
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

        if (product != null) {
            editorSection = "decoration".equals(product.optString("section", "product"))
                    ? "decoration" : "product";
        } else if ("decoration".equals(sectionFilter)
                || "product".equals(sectionFilter)) {
            // Adding from the Decoration/Products list keeps that section.
            editorSection = sectionFilter;
        } else {
            editorSection = "product";
        }
        editorFolder = product != null ? product.optString("category", "")
                : (categoryFilter != null ? categoryFilter : "");
        editorFolderSection = editorSection;
        if (!editorFolder.isEmpty()) {
            // A pre-filled folder carries its own section.
            for (JSONObject cat : categories) {
                if (editorFolder.equals(cat.optString("name", ""))) {
                    editorFolderSection = "decoration".equals(
                            cat.optString("section", "product"))
                            ? "decoration" : "product";
                    if (product == null) editorSection = editorFolderSection;
                    break;
                }
            }
        }
        page.addView(label("Folder - which folder should this go in?"));
        editorFolderButton = softButton("Select Folder  >");
        editorFolderButton.setTextSize(16);
        editorFolderButton.setMaxLines(2);
        editorFolderButton.setEllipsize(null);
        autoSize(editorFolderButton, 13, 16);
        updateEditorFolderButton();
        editorFolderButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                folderPickerDialog(new Runnable() {
                    @Override public void run() { updateEditorFolderButton(); }
                });
            }
        });
        page.addView(editorFolderButton, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
        TextView folderNote = text("Choosing a folder is required. For a new folder, tap "
                + "+ Create New Folder inside Select Folder.", 12, cMuted, false);
        folderNote.setPadding(dp(2), dp(6), 0, 0);
        page.addView(folderNote);

        page.addView(label("Section - where should this item appear?"));
        LinearLayout sectionRow = row();
        final Button productChoice = softButton("Product");
        final Button decorationChoice = softButton("Decoration");
        editorProductChoice = productChoice;
        editorDecorationChoice = decorationChoice;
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
        editorPriceInput = price;
        if (product != null) price.setText(String.valueOf(product.optInt("price", 0)));
        priceCol.addView(price, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        priceRow.addView(priceCol, weightedCard(0, 0, 8, 0));
        LinearLayout mrpCol = column();
        mrpCol.addView(label("MRP"));
        final EditText mrp = input("0", InputType.TYPE_CLASS_NUMBER);
        editorMrpInput = mrp;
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
        editorStockInput = stock;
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
        LinearLayout.LayoutParams stockP = lp(0, dp(54));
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
        editorStatusSwitch = statusSwitch;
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
                if (uploadBusy) { toast("Please wait, work is in progress..."); uploadShow(); return; }
                String n = name.getText().toString().trim();
                String cat = editorFolder.trim();
                if (n.length() < 2) { toast("Product name is required."); shake(name); return; }
                if (cat.isEmpty()) {
                    toast("Choose a folder first.");
                    shake(editorFolderButton);
                    folderPickerDialog(new Runnable() {
                        @Override public void run() { updateEditorFolderButton(); }
                    });
                    return;
                }
                JSONObject body = new JSONObject();
                JSONArray mediaOut = new JSONArray();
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
                    // Poster: if only a video was added, its thumbnail
                    // becomes the main photo (worker also does this for
                    // older app versions that only send "thumb").
                    mediaOut = new JSONArray();
                    boolean hasImage = false; String videoThumb = "";
                    for (int i = 0; i < editorMedia.length(); i++) {
                        JSONObject m = editorMedia.optJSONObject(i);
                        if (m == null) continue;
                        if ("image".equals(m.optString("type", ""))) hasImage = true;
                        if (videoThumb.isEmpty()) videoThumb = m.optString("thumb", "");
                        JSONObject mo = new JSONObject()
                                .put("type", m.optString("type", "image"))
                                .put("src", m.optString("src", ""));
                        // Keep the video poster frame: stripping it lost
                        // the thumbnail on every app save.
                        if (!m.optString("thumb", "").isEmpty())
                            mo.put("thumb", m.optString("thumb", ""));
                        mediaOut.put(mo);
                    }
                    String mainImage = editorImageData;
                    if (!hasImage && !videoThumb.isEmpty()) {
                        JSONArray withPoster = new JSONArray();
                        withPoster.put(new JSONObject().put("type", "image").put("src", videoThumb));
                        for (int i = 0; i < mediaOut.length() && withPoster.length() < 10; i++)
                            withPoster.put(mediaOut.optJSONObject(i));
                        mediaOut = withPoster;
                        mainImage = videoThumb;
                    }
                    body.put("image_data", mainImage);
                    body.put("media", mediaOut);
                } catch (Exception ignored) { }
                // Stable id for an identical re-save after a lost response,
                // so the server de-duplicates instead of creating a second
                // product. Any change to the payload gets a fresh id.
                String bodyJson = body.toString();
                String fingerprint = bodyJson.length() + "-"
                        + sha256Hex(bodyJson);
                if (pendingSaveId == null || !fingerprint.equals(pendingSaveFingerprint)) {
                    pendingSaveFingerprint = fingerprint;
                    pendingSaveId = "app-" + System.currentTimeMillis()
                            + "-" + (int) (Math.random() * 1000000);
                }
                try { body.put("client_request_id", pendingSaveId); }
                catch (Exception ignored) { }
                if (bodyJson.length() > 13500000) {
                    toast("Photos and videos together are too large ("
                            + (bodyJson.length() / 1048576)
                            + " MB). Remove one item or use a shorter video.");
                    return;
                }
                final boolean savingWithMedia = mediaOut.length() > 0;
                if (savingWithMedia) {
                    List<UploadItem> saveItems = new ArrayList<>();
                    for (int i = 0; i < mediaOut.length(); i++) {
                        JSONObject m = mediaOut.optJSONObject(i);
                        boolean vid = m != null && "video".equals(m.optString("type", ""));
                        saveItems.add(new UploadItem(
                                (vid ? "Video " : "Photo ") + (i + 1),
                                vid ? "MP4" : "JPG", 0));
                    }
                    uploadStart("Saving to live store",
                            "Uploading photos and videos. Please keep this page open.",
                            saveItems, true);
                    for (int i = 0; i < saveItems.size(); i++)
                        uploadUpdate(i, "uploading", 0, "Saving to the live store\u2026");
                } else {
                    setLoading(true, "Saving product...");
                }
                String method = product == null ? "POST" : "PUT";
                String path = product == null ? "/api/admin/products"
                        : "/api/admin/products/" + product.optInt("id", 0);
                api(method, path, body, new ApiCallback() {
                    @Override public void onOk(JSONObject json) {
                        setLoading(false, "");
                        pendingSaveId = null; pendingSaveFingerprint = null;
                        prefs.edit().remove("product_draft").apply();
                        final Runnable go = new Runnable() {
                            @Override public void run() {
                                showSuccess(product == null ? "Product added!" : "Product saved!",
                                        new Runnable() {
                                            @Override public void run() {
                                                showMain("products");
                                                refreshAll(false);
                                            }
                                        });
                            }
                        };
                        if (savingWithMedia) {
                            for (int i = 0; i < uploadItems.size(); i++)
                                uploadUpdate(i, "done", 100, "Saved to live store");
                            uploadFinishAll("Saved to live store",
                                    "All photos and videos are live now.");
                            final int gen = uploadGeneration;
                            main.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (gen != uploadGeneration) return;
                                    uploadClose(); go.run();
                                }
                            }, 950);
                        } else go.run();
                    }
                    @Override public void onError(String message, int code) {
                        setLoading(false, "");
                        if (savingWithMedia) {
                            for (int i = 0; i < uploadItems.size(); i++)
                                uploadUpdate(i, "failed", 0, message);
                            uploadFinishAll("Could not save", message);
                        }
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
        stagger(page, 30); // editor entrance, first visible items only
    }


    private void refreshEditorMediaPreview() {
        String firstImage = "", videoThumb = "";
        int photos = 0, videos = 0;
        for (int i = 0; i < editorMedia.length(); i++) {
            JSONObject m = editorMedia.optJSONObject(i);
            if (m == null) continue;
            if ("video".equals(m.optString("type", ""))) {
                videos++;
                if (videoThumb.isEmpty()) videoThumb = m.optString("thumb", "");
            } else { photos++; if (firstImage.isEmpty()) firstImage = m.optString("src", ""); }
        }
        // Video-only product: thumbnail is the main photo / poster.
        if (firstImage.isEmpty()) firstImage = videoThumb;
        editorImageData = firstImage;
        if (editorPreview != null) loadImage(editorPreview, firstImage);
        if (editorMediaInfo != null) {
            editorMediaInfo.setText(editorMedia.length() == 0
                    ? "No photo or video yet. Add up to 10. First photo is the main photo. "
                    + "Video of any size compresses automatically in the app."
                    : photos + " photo(s), " + videos + " video(s) added. First photo is the main photo. "
                    + "Tap Make Main to change it.");
        }
        buildEditorMediaGrid();
    }

    /** Native thumbnail grid: preview, MAIN/VIDEO badge, Remove, Make Main. */
    private void buildEditorMediaGrid() {
        if (editorMediaGrid == null) return;
        clearContainer(editorMediaGrid);
        String firstImage = editorImageData;
        boolean mainShown = false;
        LinearLayout gridRow = null;
        for (int i = 0; i < editorMedia.length(); i++) {
            final int index = i;
            final JSONObject m = editorMedia.optJSONObject(i);
            if (m == null) continue;
            if (i % 3 == 0) {
                gridRow = row();
                gridRow.setGravity(Gravity.TOP);
                editorMediaGrid.addView(gridRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : 10, 0, 0));
            }
            boolean isVideo = "video".equals(m.optString("type", ""));
            boolean isMain = !isVideo && !mainShown && !firstImage.isEmpty()
                    && m.optString("src", "").equals(firstImage);
            if (isMain) mainShown = true;
            LinearLayout cell = column();
            cell.setBackground(cardBg());
            squircleClip(cell, 24);
            cell.setPadding(dp(6), dp(6), dp(6), dp(8));
            FrameLayout thumbWrap = new FrameLayout(this);
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(rounded(cSoft, 20));
            squircleClip(thumb, 20);
            String thumbSrc = isVideo ? m.optString("thumb", "") : m.optString("src", "");
            if (!thumbSrc.isEmpty()) loadImage(thumb, thumbSrc);
            thumbWrap.addView(thumb, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));
            TextView badge = text(isMain ? "MAIN" : (isVideo ? "\u25B6 VIDEO" : "PHOTO"),
                    10, Color.WHITE, true);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            badge.setBackground(rounded(isMain ? cPrimary : Color.argb(170, 43, 18, 32), 999));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            bp.setMargins(dp(6), dp(6), 0, 0);
            thumbWrap.addView(badge, bp);
            cell.addView(thumbWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));
            thumb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if ("video".equals(m.optString("type", "")))
                        toast("Video added. It will play on the website product page.");
                    else showPhotoFullscreen(m.optString("src", ""), "Product photo");
                }
            });
            Button makeMain = softButton(isMain ? "Main Photo" : "Make Main");
            makeMain.setTextSize(12);
            makeMain.setMinHeight(dp(44));
            makeMain.setPadding(dp(6), dp(6), dp(6), dp(6));
            autoSize(makeMain, 9, 12);
            makeMain.setEnabled(!isMain && !isVideo);
            if (!makeMain.isEnabled()) {
                // Disabled must LOOK disabled (background has no state
                // list, so it previously looked tappable but did nothing).
                makeMain.setAlpha(0.55f);
                makeMain.setTextColor(cMuted);
            }
            makeMain.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (uploadBusy) { toast("Please wait, work is in progress..."); uploadShow(); return; }
                    JSONArray reordered = new JSONArray();
                    reordered.put(editorMedia.optJSONObject(index));
                    for (int j = 0; j < editorMedia.length(); j++)
                        if (j != index) reordered.put(editorMedia.optJSONObject(j));
                    editorMedia = reordered;
                    refreshEditorMediaPreview();
                    toast("Main photo changed.");
                }
            });
            cell.addView(makeMain, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));
            Button remove = softButton("Remove");
            remove.setTextSize(12);
            remove.setTextColor(cRed);
            remove.setMinHeight(dp(44));
            remove.setPadding(dp(6), dp(6), dp(6), dp(6));
            autoSize(remove, 9, 12);
            remove.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (uploadBusy) { toast("Please wait, work is in progress..."); uploadShow(); return; }
                    JSONArray kept = new JSONArray();
                    for (int j = 0; j < editorMedia.length(); j++)
                        if (j != index) kept.put(editorMedia.optJSONObject(j));
                    editorMedia = kept;
                    refreshEditorMediaPreview();
                    toast("Removed.");
                }
            });
            cell.addView(remove, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1;
            cp.setMargins(dp(i % 3 == 0 ? 0 : 5), 0, dp(i % 3 == 2 ? 0 : 5), 0);
            gridRow.addView(cell, cp);
            // Only a genuinely NEW cell pops (count grew); remove /
            // make-main re-renders must not replay any cell.
            if (i == editorMedia.length() - 1
                    && editorMedia.length() > lastEditorMediaCount) popIn(cell);
        }
        // Fill last row so cells stay equal width
        if (gridRow != null && editorMedia.length() % 3 != 0) {
            for (int k = editorMedia.length() % 3; k < 3; k++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams sp = lp(0, 1);
                sp.weight = 1;
                sp.setMargins(dp(5), 0, dp(k == 2 ? 0 : 5), 0);
                gridRow.addView(spacer, sp);
            }
        }
        lastEditorMediaCount = editorMedia.length();
    }

    // ================= cloud upload animation (web parity) =================
    private static class UploadItem {
        String name, kind, status = "waiting", message = "Up next";
        long size;
        int progress = 0;
        TextView tileView, nameView, metaView, stateView;
        UploadItem(String name, String kind, long size) {
            this.name = name; this.kind = kind; this.size = size;
        }
    }

    private boolean reducedMotion() {
        if (prefs != null && prefs.getBoolean("reduce_motion", false)) return true;
        try {
            return Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Exception e) { return false; }
    }

    private String fmtSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return Math.round(bytes / 1024f) + " KB";
        return String.format(Locale.US, "%.1f MB", bytes / 1048576f);
    }

    private String middleTruncate(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int keep = (max - 1) / 2;
        return s.substring(0, keep) + "\u2026" + s.substring(s.length() - keep);
    }

    /** Glossy pink cloud: liquid rises with real progress, file tile
     *  feeds in, green check + sparks on success. Drawn in place;
     *  rapid progress updates only change fields + invalidate, so
     *  rows/tiles never rebuild or flicker (web video bug lesson). */
    private class CloudUploadView extends View {
        float fraction = 0f, shownFraction = 0f, gulp = 0f, sweep = 0f;
        boolean success = false, failed = false, indeterminate = false;
        String activeKind = "";
        float activeProgress = 0f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CloudUploadView(android.content.Context ctx) { super(ctx); }
        void setFraction(float f) {
            fraction = Math.max(0f, Math.min(1f, f));
            invalidate();
        }
        private ValueAnimator gulpAnim;
        void doGulp() {
            if (reducedMotion()) return;
            if (gulpAnim != null) gulpAnim.cancel();
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f, 0f);
            gulpAnim = a;
            a.setDuration(420);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator an) {
                    gulp = (Float) an.getAnimatedValue(); invalidate();
                }
            });
            a.start();
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            // Smooth liquid towards target without rebuilding anything.
            if (Math.abs(shownFraction - fraction) > 0.004f) {
                shownFraction += (fraction - shownFraction) * 0.14f;
                if (isAttachedToWindow()) postInvalidateDelayed(16);
            } else shownFraction = fraction;
            if (indeterminate && !reducedMotion() && isAttachedToWindow()) {
                sweep = (sweep + 0.012f) % 1.4f;
                postInvalidateDelayed(30);
            }
            // Recessed well
            paint.setShader(null);
            paint.setColor(dark ? Color.parseColor("#2A1220") : Color.parseColor("#FFF0F7"));
            canvas.drawRoundRect(new RectF(0, 0, w, h), dp(28), dp(28), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(cBorder);
            canvas.drawRoundRect(new RectF(dp(1), dp(1), w - dp(1), h - dp(1)), dp(28), dp(28), paint);
            paint.setStyle(Paint.Style.FILL);
            float cx = w / 2f, cy = h * 0.44f;
            float cw = Math.min(w * 0.62f, dp(210)), ch = cw * 0.58f;
            float squash = 1f - gulp * 0.10f, stretch = 1f + gulp * 0.06f;
            canvas.save();
            canvas.translate(cx, cy + ch / 2f);
            canvas.scale(stretch, squash);
            canvas.translate(-cx, -(cy + ch / 2f));
            // Cloud silhouette path
            Path cloud = new Path();
            float l = cx - cw / 2f, r = cx + cw / 2f, b = cy + ch / 2f, t = cy - ch / 2f;
            cloud.moveTo(l + cw * 0.18f, b);
            cloud.arcTo(new RectF(l, cy - ch * 0.18f, l + cw * 0.42f, b), 90, 180);
            cloud.arcTo(new RectF(l + cw * 0.16f, t, l + cw * 0.62f, cy + ch * 0.30f), 180, 180);
            cloud.arcTo(new RectF(l + cw * 0.48f, t + ch * 0.10f, r, b), 180, 180);
            cloud.close();
            // Base cloud
            paint.setShader(new LinearGradient(l, t, l, b,
                    new int[]{Color.WHITE, dark ? Color.parseColor("#F8C8DE") : Color.parseColor("#FFD6EC")},
                    null, Shader.TileMode.CLAMP));
            canvas.drawPath(cloud, paint);
            // Liquid clipped inside cloud
            canvas.save();
            canvas.clipPath(cloud);
            float level = indeterminate ? 0.55f : shownFraction;
            float liquidTop = b - ch * level;
            int liquidTopColor = success ? Color.parseColor("#2ECC71")
                    : failed ? Color.parseColor("#F1948A") : Color.parseColor("#FF7EBB");
            int liquidBotColor = success ? Color.parseColor("#12A150")
                    : failed ? Color.parseColor("#D92D20") : Color.parseColor("#D81B7A");
            paint.setShader(new LinearGradient(l, liquidTop, l, b,
                    new int[]{liquidTopColor, liquidBotColor}, null, Shader.TileMode.CLAMP));
            Path liquid = new Path();
            liquid.moveTo(l, b);
            liquid.lineTo(l, liquidTop);
            for (float x = l; x <= r; x += dp(6)) {
                float wave = reducedMotion() ? 0
                        : (float) Math.sin((x / dp(22)) + sweep * 6.28f) * dp(2.5f);
                liquid.lineTo(x, liquidTop + wave);
            }
            liquid.lineTo(r, b);
            liquid.close();
            if (level > 0.01f) canvas.drawPath(liquid, paint);
            if (indeterminate) {
                float sx = l + sweep * cw;
                paint.setShader(new LinearGradient(sx - cw * 0.25f, 0, sx + cw * 0.25f, 0,
                        new int[]{Color.TRANSPARENT, Color.argb(120, 255, 255, 255), Color.TRANSPARENT},
                        null, Shader.TileMode.CLAMP));
                canvas.drawRect(l, t, r, b, paint);
            }
            // Gloss highlight
            paint.setShader(null);
            paint.setColor(Color.argb(90, 255, 255, 255));
            canvas.drawOval(new RectF(l + cw * 0.20f, t + ch * 0.10f,
                    l + cw * 0.52f, t + ch * 0.34f), paint);
            canvas.restore();
            // Cloud outline
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(success ? cGreen : cPrimary);
            canvas.drawPath(cloud, paint);
            paint.setStyle(Paint.Style.FILL);
            // Glyph: up arrow, or check on success
            paint.setColor(level > 0.45f || success ? Color.WHITE : cPrimaryDark);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(5));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path glyph = new Path();
            if (success) {
                glyph.moveTo(cx - dp(17), cy + dp(1));
                glyph.lineTo(cx - dp(5), cy + dp(13));
                glyph.lineTo(cx + dp(19), cy - dp(14));
            } else {
                glyph.moveTo(cx, cy + dp(15));
                glyph.lineTo(cx, cy - dp(13));
                glyph.moveTo(cx - dp(11), cy - dp(3));
                glyph.lineTo(cx, cy - dp(14));
                glyph.lineTo(cx + dp(11), cy - dp(3));
            }
            canvas.drawPath(glyph, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
            // Sparks on success
            if (success && !reducedMotion()) {
                paint.setColor(Color.parseColor("#F5B301"));
                float[][] pts = {{-0.42f,-0.34f},{0.42f,-0.30f},{-0.36f,0.22f},{0.38f,0.26f},{0f,-0.48f}};
                for (float[] pt : pts) {
                    float px = cx + pt[0] * cw, py = cy + pt[1] * ch * 1.6f;
                    canvas.drawCircle(px, py, dp(3), paint);
                }
            }
            // Active file tile feeding into cloud
            if (!activeKind.isEmpty() && !success) {
                float tileW = dp(52), tileH = dp(40);
                float feed = Math.max(0f, Math.min(1f, activeProgress));
                float tx = cx - tileW / 2f;
                float ty = h - dp(14) - tileH - feed * dp(34);
                paint.setShader(new LinearGradient(tx, ty, tx, ty + tileH,
                        new int[]{Color.parseColor("#FF7EBB"), Color.parseColor("#D81B7A")},
                        null, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(new RectF(tx, ty, tx + tileW, ty + tileH), dp(12), dp(12), paint);
                paint.setShader(null);
                paint.setColor(Color.WHITE);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(dp(11));
                canvas.drawText(activeKind, cx, ty + tileH / 2f + dp(4), paint);
            }
        }
    }

    private void uploadStart(String title, String subtitle,
                             List<UploadItem> items, boolean saving) {
        uploadClose();
        uploadGeneration++;
        uploadItems.clear();
        uploadItems.addAll(items);
        uploadBusy = true;
        uploadSavingMode = saving;
        uploadAllSuccess = false;
        uploadOverlay = new FrameLayout(this);
        uploadOverlay.setBackgroundColor(Color.argb(130, 40, 5, 25));
        uploadOverlay.setClickable(true);
        LinearLayout card = column();
        card.setBackground(rounded(cCard, 34));
        squircleClip(card, 34);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        uploadTitleView = text(title, 19, cText, true);
        card.addView(uploadTitleView);
        uploadSubView = text(subtitle, 13, cMuted, false);
        uploadSubView.setPadding(0, dp(4), 0, dp(10));
        card.addView(uploadSubView);
        uploadCloud = new CloudUploadView(this);
        uploadCloud.indeterminate = saving;
        int cloudH = getResources().getDisplayMetrics().heightPixels < dp(640)
                ? dp(118) : dp(168);
        card.addView(uploadCloud, lp(ViewGroup.LayoutParams.MATCH_PARENT, cloudH));
        uploadPillView = text(saving ? "Saving to live store\u2026" : "Preparing\u2026 0%",
                13, cPrimaryDark, true);
        uploadPillView.setGravity(Gravity.CENTER);
        uploadPillView.setPadding(dp(14), dp(6), dp(14), dp(6));
        uploadPillView.setBackground(rounded(cSoft, 999));
        LinearLayout pillRow = row();
        pillRow.setGravity(Gravity.CENTER);
        pillRow.addView(uploadPillView, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 10));
        card.addView(pillRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout queue = column();
        for (UploadItem it : uploadItems) {
            LinearLayout rowView = row();
            rowView.setPadding(dp(8), dp(7), dp(8), dp(7));
            rowView.setBackground(rounded(dark ? cSoft : Color.parseColor("#FFF7FA"), 20));
            it.tileView = text(it.kind, 10, Color.WHITE, true);
            it.tileView.setGravity(Gravity.CENTER);
            it.tileView.setBackground(gradient(cAccent, cPrimaryDark, 16));
            squircleClip(it.tileView, 16);
            rowView.addView(it.tileView, lp(dp(46), dp(42)));
            LinearLayout copy = column();
            it.nameView = text(middleTruncate(it.name, 34), 13, cText, true);
            it.nameView.setMaxLines(1);
            copy.addView(it.nameView);
            it.metaView = text((it.size > 0 ? fmtSize(it.size) + " \u00B7 " : "") + it.message,
                    12, cMuted, false);
            copy.addView(it.metaView);
            LinearLayout.LayoutParams copyP = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            copyP.weight = 1;
            copyP.setMargins(dp(10), 0, dp(8), 0);
            rowView.addView(copy, copyP);
            it.stateView = text("", 13, cPrimaryDark, true);
            it.stateView.setGravity(Gravity.CENTER);
            rowView.addView(it.stateView, lp(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT));
            queue.addView(rowView, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 7));
        }
        ScrollView queueScroll = new ScrollView(this);
        noScrollBars(queueScroll);
        queueScroll.addView(queue);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int queueCap = Math.max(dp(58), screenH - dp(470));
        int queueH = Math.min(Math.min(dp(252), queueCap),
                Math.max(dp(58), uploadItems.size() * dp(63)));
        card.addView(queueScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, queueH));
        uploadHideBtn = softButton("Hide");
        uploadHideBtn.setMinHeight(dp(52));
        uploadHideBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (uploadBusy) uploadHide(); else uploadClose();
            }
        });
        card.addView(uploadHideBtn, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        cp.setMargins(dp(18), dp(24), dp(18), dp(24));
        uploadOverlay.addView(card, cp);
        root.addView(uploadOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        popIn(card);
        uploadRefreshOverall();
    }

    private void uploadRefreshOverall() {
        if (uploadCloud == null || uploadItems.isEmpty()) return;
        float sum = 0f;
        int done = 0;
        UploadItem active = null;
        for (UploadItem it : uploadItems) {
            if ("done".equals(it.status) || "failed".equals(it.status)) { sum += 1f; done++; }
            else if ("uploading".equals(it.status)) {
                sum += Math.max(0f, Math.min(100, it.progress)) / 100f;
                if (active == null) active = it;
            }
        }
        float frac = sum / uploadItems.size();
        uploadCloud.setFraction(frac);
        uploadCloud.activeKind = active == null ? "" : active.kind;
        uploadCloud.activeProgress = active == null ? 0f : active.progress / 100f;
        uploadCloud.invalidate();
        if (uploadPillView != null && uploadBusy) {
            uploadPillView.setText(uploadSavingMode
                    ? "Saving to live store\u2026"
                    : "Preparing\u2026 " + Math.round(frac * 100) + "%");
        }
        if (uploadMiniPill != null && uploadBusy) {
            uploadMiniPill.setText(uploadSavingMode
                    ? "Saving\u2026 Show" : "Uploading " + Math.round(frac * 100) + "% \u00B7 Show");
        }
    }

    /** Update one row in place. Safe to call rapidly (video progress). */
    private void uploadUpdate(final int index, final String status,
                              final int progress, final String message) {
        main.post(new Runnable() {
            @Override public void run() {
                if (index < 0 || index >= uploadItems.size()) return;
                UploadItem it = uploadItems.get(index);
                boolean wasDone = "done".equals(it.status);
                it.status = status;
                it.progress = Math.max(0, Math.min(100, progress));
                if (message != null && !message.isEmpty()) it.message = message;
                if (it.metaView != null) {
                    it.metaView.setText((it.size > 0 ? fmtSize(it.size) + " \u00B7 " : "")
                            + it.message);
                    it.metaView.setTextColor("failed".equals(status) ? cRed : cMuted);
                }
                if (it.stateView != null) {
                    if ("done".equals(status)) {
                        it.stateView.setText("\u2713");
                        it.stateView.setTextColor(cGreen);
                    } else if ("failed".equals(status)) {
                        it.stateView.setText("!");
                        it.stateView.setTextColor(cRed);
                    } else if ("uploading".equals(status)) {
                        it.stateView.setText(it.progress > 0 ? it.progress + "%" : "\u2026");
                        it.stateView.setTextColor(cPrimaryDark);
                    } else {
                        it.stateView.setText("");
                    }
                }
                if ("done".equals(status) && !wasDone && uploadCloud != null)
                    uploadCloud.doGulp();
                uploadRefreshOverall();
            }
        });
    }

    private void uploadFinishAll(final String title, final String message) {
        final int gen = uploadGeneration;
        main.post(new Runnable() {
            @Override public void run() {
                if (gen != uploadGeneration) return;
                uploadBusy = false;
                int ok = 0, fail = 0;
                for (UploadItem it : uploadItems) {
                    if ("done".equals(it.status)) ok++;
                    else if ("failed".equals(it.status)) fail++;
                }
                uploadAllSuccess = fail == 0 && ok > 0;
                if (uploadCloud != null) {
                    uploadCloud.indeterminate = false;
                    uploadCloud.success = uploadAllSuccess;
                    uploadCloud.failed = fail > 0 && ok == 0;
                    uploadCloud.activeKind = "";
                    uploadCloud.setFraction(1f);
                    uploadCloud.invalidate();
                }
                if (uploadTitleView != null) uploadTitleView.setText(title);
                if (uploadSubView != null) uploadSubView.setText(message);
                if (uploadPillView != null) {
                    uploadPillView.setText(ok + " ready"
                            + (fail > 0 ? " \u00B7 " + fail + " could not be added" : " \u00B7 100%"));
                    uploadPillView.setTextColor(uploadAllSuccess ? cGreen : cPrimaryDark);
                }
                if (uploadHideBtn != null) uploadHideBtn.setText("Close");
                // Errors must be seen: reopen if hidden. Full success
                // auto-closes so the editor is right there.
                if (fail > 0) uploadShow();
                else if (uploadAllSuccess) {
                    main.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (gen == uploadGeneration && !uploadBusy) uploadClose();
                        }
                    }, 1100);
                }
                uploadRefreshOverall();
            }
        });
    }

    private void uploadHide() {
        if (uploadOverlay != null) uploadOverlay.setVisibility(View.GONE);
        if (uploadMiniPill == null) {
            uploadMiniPill = primaryButton("Uploading\u2026 Show");
            uploadMiniPill.setTextSize(13);
            uploadMiniPill.setMinHeight(dp(48));
            uploadMiniPill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { uploadShow(); }
            });
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            p.setMargins(dp(18), 0, dp(18), dp(28));
            root.addView(uploadMiniPill, p);
        }
        uploadMiniPill.setVisibility(View.VISIBLE);
        uploadRefreshOverall();
    }

    private void uploadShow() {
        if (uploadOverlay != null) uploadOverlay.setVisibility(View.VISIBLE);
        if (uploadMiniPill != null) uploadMiniPill.setVisibility(View.GONE);
    }

    private void uploadClose() {
        if (uploadOverlay != null) {
            cancelViewTreeAnimations(uploadOverlay);
            if (uploadOverlay.getParent() == root) root.removeView(uploadOverlay);
            uploadOverlay = null;
        }
        if (uploadMiniPill != null) {
            if (uploadMiniPill.getParent() == root) root.removeView(uploadMiniPill);
            uploadMiniPill = null;
        }
        uploadCloud = null;
        uploadBusy = false;
        uploadGeneration++;
        uploadItems.clear();
        uploadTitleView = null; uploadSubView = null;
        uploadPillView = null; uploadHideBtn = null;
    }

    private String queryDisplayName(Uri uri) {
        try {
            Cursor c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && !n.trim().isEmpty()) return n.trim();
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) { }
        String seg = uri.getLastPathSegment();
        return seg == null || seg.isEmpty() ? "File" : seg;
    }

    private long querySize(Uri uri) {
        try {
            Cursor c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.SIZE}, null, null, null);
            if (c != null) {
                try { if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0); }
                finally { c.close(); }
            }
        } catch (Exception ignored) { }
        return 0;
    }

    private String kindLabel(String name, String mime) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        int dot = n.lastIndexOf('.');
        if (dot >= 0 && dot < n.length() - 1) {
            String ext = n.substring(dot + 1).toUpperCase(Locale.US);
            if (ext.length() <= 4) return ext;
        }
        if (mime != null && mime.startsWith("video/")) return "MP4";
        if (mime != null && mime.startsWith("image/")) return "JPG";
        return "FILE";
    }

    private void showCompressProgress(final int percent, final String label) {
        main.post(new Runnable() {
            @Override public void run() {
                if (compressDialog == null) {
                    LinearLayout box = column();
                    box.setPadding(dp(24), dp(20), dp(24), dp(20));
                    compressText = text(label, 15, cText, true);
                    box.addView(compressText);
                    compressBar = new ProgressBar(MainActivity.this, null,
                            android.R.attr.progressBarStyleHorizontal);
                    compressBar.setMax(100);
                    styleProgress(compressBar);
                    box.addView(compressBar, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(14), 0, 14, 0, 0));
                    compressDialog = new android.app.AlertDialog.Builder(MainActivity.this)
                            .setView(box).setCancelable(false).create();
                    compressDialog.show();
                }
                if (compressBar != null) compressBar.setProgress(percent);
                if (compressText != null) compressText.setText(label + " " + percent + "%");
            }
        });
    }

    private void hideCompressProgress() {
        main.post(new Runnable() {
            @Override public void run() {
                if (compressDialog != null) { compressDialog.dismiss(); compressDialog = null; }
                compressBar = null; compressText = null;
            }
        });
    }

    private boolean editorHasUnsavedWork() {
        if (editingProduct != null) {
            // Existing product: ANY field change counts as unsaved.
            // (Previously only name/media counted, so a price, stock,
            // folder or description edit was silently discarded on Back.)
            if (editorNameInput != null
                    && !editorNameInput.getText().toString().trim()
                            .equals(editingProduct.optString("name", ""))) return true;
            if (editorOrderIdInput != null
                    && !editorOrderIdInput.getText().toString().trim()
                            .equals(editingProduct.optString("sku", ""))) return true;
            String origDesc = editingProduct.optString("description", "")
                    .replaceFirst("(?i)^Order ID:\\s*[^.\\n]+\\.\\s*", "");
            if (editorDescInput != null
                    && !editorDescInput.getText().toString().trim()
                            .equals(origDesc.trim())) return true;
            if (editorPriceInput != null
                    && parseInt(editorPriceInput.getText().toString())
                            != editingProduct.optInt("price", 0)) return true;
            if (editorMrpInput != null
                    && parseInt(editorMrpInput.getText().toString())
                            != editingProduct.optInt("mrp", 0)) return true;
            if (editorStockInput != null
                    && parseInt(editorStockInput.getText().toString())
                            != editingProduct.optInt("stock", 0)) return true;
            if (!editorFolder.equals(editingProduct.optString("category", ""))) return true;
            if (!editorSection.equals(editingProduct.optString("section", "product"))) return true;
            boolean origActive = "active".equals(editingProduct.optString("status", "active"));
            if (editorStatusSwitch != null
                    && editorStatusSwitch.isChecked() != origActive) return true;
            // Compare the actual media sequence, not just the count:
            // remove+add, replace, or Make-Main reorder at the same
            // count is still unsaved work.
            JSONArray orig = editingProduct.optJSONArray("media");
            StringBuilder origSeq = new StringBuilder();
            if (orig != null) {
                for (int i = 0; i < orig.length(); i++) {
                    JSONObject m = orig.optJSONObject(i);
                    if (m != null && !m.optString("src", "").isEmpty())
                        origSeq.append(m.optString("type", "image")).append(':')
                                .append(m.optString("src", "")).append('|');
                }
            }
            if (origSeq.length() == 0
                    && !editingProduct.optString("image_data", "").isEmpty())
                origSeq.append("image:")
                        .append(editingProduct.optString("image_data", "")).append('|');
            StringBuilder nowSeq = new StringBuilder();
            for (int i = 0; i < editorMedia.length(); i++) {
                JSONObject m = editorMedia.optJSONObject(i);
                if (m != null) nowSeq.append(m.optString("type", "image")).append(':')
                        .append(m.optString("src", "")).append('|');
            }
            return !origSeq.toString().equals(nowSeq.toString());
        }
        if (editorMedia.length() > 0) return true;
        EditText[] fields = {editorNameInput, editorOrderIdInput, editorDescInput,
                editorPriceInput, editorMrpInput, editorStockInput};
        for (EditText f : fields)
            if (f != null && !f.getText().toString().trim().isEmpty()
                    && !"0".equals(f.getText().toString().trim())) return true;
        // A folder pre-filled from the Folders tab is not user work;
        // prompting "save draft?" on an untouched editor was a glitch.
        String presetFolder = categoryFilter == null ? "" : categoryFilter;
        return !editorFolder.isEmpty() && !editorFolder.equals(presetFolder);
    }

    private void saveProductDraft() {
        try {
            JSONObject d = new JSONObject();
            d.put("name", editorNameInput == null ? "" : editorNameInput.getText().toString());
            d.put("orderId", editorOrderIdInput == null ? "" : editorOrderIdInput.getText().toString());
            d.put("description", editorDescInput == null ? "" : editorDescInput.getText().toString());
            d.put("category", editorFolder == null ? "" : editorFolder);
            d.put("section", editorSection == null ? "product" : editorSection);
            d.put("price", editorPriceInput == null ? "" : editorPriceInput.getText().toString());
            d.put("mrp", editorMrpInput == null ? "" : editorMrpInput.getText().toString());
            d.put("stock", editorStockInput == null ? "" : editorStockInput.getText().toString());
            d.put("active", editorStatusSwitch == null || editorStatusSwitch.isChecked());
            d.put("productId", editingProduct == null ? 0 : editingProduct.optInt("id", 0));
            d.put("media", editorMedia);
            prefs.edit().putString("product_draft", d.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void resumeProductDraft() {
        try {
            JSONObject d = new JSONObject(prefs.getString("product_draft", "{}"));
            // A draft saved while editing must resume EDITING that
            // product, not create a duplicate new one.
            JSONObject draftProduct = null;
            int draftId = d.optInt("productId", 0);
            if (draftId > 0) {
                for (JSONObject p : products)
                    if (p != null && p.optInt("id", 0) == draftId) { draftProduct = p; break; }
            }
            showEditor(draftProduct);
            if (editorNameInput != null) editorNameInput.setText(d.optString("name", ""));
            if (editorOrderIdInput != null) editorOrderIdInput.setText(d.optString("orderId", ""));
            if (editorDescInput != null) editorDescInput.setText(d.optString("description", ""));
            editorFolder = d.optString("category", "");
            editorSection = d.optString("section", "product");
            editorFolderSection = editorSection;
            if (editorPriceInput != null) editorPriceInput.setText(d.optString("price", ""));
            if (editorMrpInput != null) editorMrpInput.setText(d.optString("mrp", ""));
            if (editorStockInput != null) editorStockInput.setText(d.optString("stock", ""));
            if (editorStatusSwitch != null) editorStatusSwitch.setChecked(d.optBoolean("active", true));
            updateEditorFolderButton();
            if (editorProductChoice != null)
                styleChoiceButton(editorProductChoice, "product".equals(editorSection));
            if (editorDecorationChoice != null)
                styleChoiceButton(editorDecorationChoice, "decoration".equals(editorSection));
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

    private static String sha256Hex(String s) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format(Locale.US, "%02x", b));
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private int parseInt(String s) {
        try {
            long v = Long.parseLong(s.trim());
            if (v < 0) return 0;
            // A too-long price/stock must clamp, not silently become 0.
            return (int) Math.min(v, 999999999L);
        } catch (Exception e) { return 0; }
    }


    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_PHOTO || resultCode != RESULT_OK || data == null) return;
        final java.util.List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri u = data.getClipData().getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        } else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        if (uris.size() > 20) {
            toast("Only the first 20 files were taken. Maximum 10 per product.");
            while (uris.size() > 20) uris.remove(uris.size() - 1);
        }
        final List<UploadItem> pickItems = new ArrayList<>();
        for (Uri uri : uris) {
            String nm = queryDisplayName(uri);
            String mt = null;
            try { mt = getContentResolver().getType(uri); } catch (Exception ignored) { }
            pickItems.add(new UploadItem(nm, kindLabel(nm, mt), querySize(uri)));
        }
        uploadStart("Uploading photos & videos",
                uris.size() + (uris.size() == 1 ? " file" : " files")
                        + " selected. Prepared one by one. Please keep this page open.",
                pickItems, false);
        final JSONArray targetMedia = editorMedia;
        io.execute(new Runnable() {
            @Override public void run() {
                String dataUri = null;
                String error = null;
                int added = 0;
                for (int fileIndex = 0; fileIndex < uris.size(); fileIndex++) {
                Uri uri = uris.get(fileIndex);
                uploadActiveIndex = fileIndex;
                if (targetMedia.length() >= 10) {
                    error = "Maximum 10 photos and videos per product.";
                    uploadUpdate(fileIndex, "failed", 0, error);
                    continue;
                }
                uploadUpdate(fileIndex, "uploading", 0, "Preparing\u2026");
                try {
                    String mime = getContentResolver().getType(uri);
                    if (mime == null) {
                        String u = uri.toString().toLowerCase();
                        if (u.endsWith(".mp4") || u.endsWith(".m4v")) mime = "video/mp4";
                        else if (u.endsWith(".mov")) mime = "video/quicktime";
                        else if (u.endsWith(".webm")) mime = "video/webm";
                        else if (u.endsWith(".mkv")) mime = "video/x-matroska";
                        else if (u.endsWith(".3gp")) mime = "video/3gpp";
                    }
                    if (mime != null && !mime.startsWith("video/")
                            && !mime.startsWith("image/")) {
                        error = "Only photos and videos are allowed.";
                        uploadUpdate(fileIndex, "failed", 0, error);
                        continue;
                    }
                    if (mime != null && mime.startsWith("video/")) {
                        // Native in-app compression (MediaCodec): any size
                        // in, ~2 MB MP4 out, with real progress in the
                        // cloud queue (updated in place, no flicker).
                        uploadUpdate(fileIndex, "uploading", 0, "Compressing video\u2026");
                        VideoCompressor.Result res = VideoCompressor.compress(
                                MainActivity.this, uri, mime,
                                new VideoCompressor.Progress() {
                                    @Override public void onProgress(int percent) {
                                        uploadUpdate(uploadActiveIndex, "uploading",
                                                percent, "Compressing video\u2026");
                                    }
                                });
                        String videoSrc;
                        try { videoSrc = VideoCompressor.toDataUri(res.file); }
                        finally { res.file.delete(); }
                        JSONObject vm = new JSONObject()
                                .put("type", "video")
                                .put("src", videoSrc);
                        if (!res.thumbDataUri.isEmpty()) vm.put("thumb", res.thumbDataUri);
                        boolean dupVideo = false;
                        for (int i = 0; i < targetMedia.length(); i++) {
                            JSONObject ex = targetMedia.optJSONObject(i);
                            if (ex != null && videoSrc.equals(ex.optString("src", ""))) dupVideo = true;
                        }
                        if (dupVideo) {
                            error = "That video is already added.";
                            uploadUpdate(fileIndex, "failed", 0, "Already added");
                            continue;
                        }
                        targetMedia.put(vm);
                        if (res.audioDropped)
                            error = "Video added without sound (its audio format "
                                    + "is not supported in MP4).";
                        added++;
                        uploadUpdate(fileIndex, "done", 100,
                                res.audioDropped ? "Ready (without sound)" : "Ready");
                        continue;
                    }
                    uploadUpdate(fileIndex, "uploading", 25, "Preparing photo\u2026");
                    InputStream is = getContentResolver().openInputStream(uri);
                    if (is == null) throw new Exception("Could not open that photo.");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 48 * 1024 * 1024) {
                            is.close();
                            throw new Exception("That photo is too large. Please choose a smaller photo.");
                        }
                    }
                    is.close();
                    byte[] photoBytes = bos.toByteArray();
                    if (photoBytes.length > 48 * 1024 * 1024)
                        throw new Exception("That photo is too large. Please choose a smaller photo.");
                    uploadUpdate(fileIndex, "uploading", 55, "Preparing photo\u2026");
                    Bitmap bmp = decodeSampled(photoBytes, 1000);
                    if (bmp == null) throw new Exception(
                            "This photo format is not supported on this phone. Please choose a JPG or PNG.");
                    // Gallery photos often carry EXIF rotation only;
                    // without this portrait photos uploaded sideways.
                    try {
                        android.media.ExifInterface exif = new android.media.ExifInterface(
                                new ByteArrayInputStream(photoBytes));
                        int orient = exif.getAttributeInt(
                                android.media.ExifInterface.TAG_ORIENTATION,
                                android.media.ExifInterface.ORIENTATION_NORMAL);
                        int degrees = orient == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                                : orient == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                                : orient == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                        if (degrees != 0) {
                            android.graphics.Matrix mx = new android.graphics.Matrix();
                            mx.postRotate(degrees);
                            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0,
                                    bmp.getWidth(), bmp.getHeight(), mx, true);
                            if (rotated != bmp) { bmp.recycle(); bmp = rotated; }
                        }
                    } catch (Exception ignored) { }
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
                    boolean dupImage = false;
                    for (int i = 0; i < targetMedia.length(); i++) {
                        JSONObject ex = targetMedia.optJSONObject(i);
                        if (ex != null && dataUri.equals(ex.optString("src", ""))) dupImage = true;
                    }
                    if (dupImage) {
                        error = "That photo is already added.";
                        uploadUpdate(fileIndex, "failed", 0, "Already added");
                        continue;
                    }
                    uploadUpdate(fileIndex, "uploading", 90, "Preparing photo\u2026");
                    targetMedia.put(new JSONObject().put("type", "image").put("src", dataUri));
                    added++;
                    uploadUpdate(fileIndex, "done", 100, "Ready");
                } catch (Throwable e) {
                    // OutOfMemoryError included: an uncaught Error here
                    // left the loading overlay stuck forever.
                    error = e.getMessage() != null && e.getMessage().length() > 3
                            ? e.getMessage()
                            : "Could not read a photo or video. Please choose another one.";
                    uploadUpdate(fileIndex, "failed", 0, error);
                }
                }
                final String result = added > 0 ? "added" : null;
                final String err = error;
                final int addedCount = added;
                main.post(new Runnable() {
                    @Override public void run() {
                        uploadFinishAll(addedCount > 0
                                        ? (err == null ? "All files ready" : "Some files ready")
                                        : "Upload finished",
                                addedCount > 0
                                        ? "Tap Save to upload to live store."
                                        : "No file could be added. Check the reasons below.");
                        if (editorMedia != targetMedia || !inEditor
                                || editorMediaGrid == null
                                || !editorMediaGrid.isAttachedToWindow()) return;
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
        // 0) Cloud upload: back hides while busy, closes when done.
        if (uploadOverlay != null && uploadOverlay.getParent() == root
                && uploadOverlay.getVisibility() == View.VISIBLE) {
            if (uploadBusy) uploadHide(); else uploadClose();
            return;
        }
        // 0a) Success animation: finish it (and its navigation) now.
        if (successOverlay != null && successOverlay.getParent() == root) {
            finishSuccess(successOverlay);
            return;
        }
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
            root.removeView(overlay); if (backOverlay == overlay) backOverlay = null;
            return;
        }
        backOverlay = null;
        // 2) Editor returns to the product list. While a save/media/
        // delete is in flight, back must not leave: its callback
        // would ghost-navigate over whatever screen replaced it.
        if (inEditor && ((loadingOverlay != null
                && loadingOverlay.getParent() == root) || uploadBusy)) {
            toast("Please wait, work is in progress...");
            return;
        }
        if (inEditor) {
            leaveEditorWithDraftCheck();
            return;
        }
        // 3) Splash / login: back exits normally.
        if (!inMainShell) {
            super.onBackPressed();
            return;
        }
        // 3b) Sub-pages close first instead of jumping to Dashboard.
        if ("customers".equals(currentTab) && monthlyPageOpen) {
            monthlyPageOpen = false;
            renderTab(false);
            return;
        }
        if ("settings".equals(currentTab) && changePasswordOpen) {
            changePasswordOpen = false;
            renderTab(false);
            return;
        }
        if ("products".equals(currentTab) && stockFilter != null) {
            stockFilter = null;
            renderTab(false, true);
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
