package uz.addon.youtube;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

/** YouTube on the whole screen: no Telegram bars, a small exit button, pull down at the top for the home page. */
public class YouTube extends BaseFragment {

    private static final String HOME = "https://m.youtube.com/";

    private FrameLayout root;
    private SwipeRefreshLayout refresh;
    private WebView web;
    private TextView exit;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public View createView(Context context) {
        actionBar.setAddToContainer(false);
        root = new FrameLayout(context);
        root.setBackgroundColor(Color.BLACK);

        try {
            web = makeWeb(context);
        } catch (Throwable e) { // the phone's WebView is missing or updating: say so instead of closing the app
            TextView t = new TextView(context);
            t.setText("YouTube hozir ochilmadi. Bir ozdan keyin qayta urinib ko‘ring.");
            t.setTextColor(Color.WHITE);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(24), 0, dp(24), 0);
            root.addView(t, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            addExit(context);
            fragmentView = root;
            return root;
        }

        refresh = new SwipeRefreshLayout(context);
        refresh.addView(web, new ViewGroup.LayoutParams(-1, -1));
        refresh.setOnChildScrollUpCallback((parent, child) -> web != null && web.getScrollY() > 0);
        refresh.setOnRefreshListener(() -> {
            if (web != null) web.loadUrl(HOME);
            AndroidUtilities.runOnUIThread(() -> {
                if (refresh != null) refresh.setRefreshing(false);
            }, 1500);
        });
        FrameLayout.LayoutParams lp = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT);
        lp.topMargin = AndroidUtilities.statusBarHeight;
        root.addView(refresh, lp);
        addExit(context);

        web.loadUrl(HOME);
        fragmentView = root;
        return root;
    }

    private void addExit(Context context) {
        exit = new TextView(context);
        exit.setText("✕");
        exit.setTextColor(Color.WHITE);
        exit.setTextSize(15);
        exit.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x99000000);
        exit.setBackground(bg);
        exit.setContentDescription("Chiqish");
        exit.setOnClickListener(v -> finishFragment());
        FrameLayout.LayoutParams ep = LayoutHelper.createFrame(30, 30, Gravity.BOTTOM | Gravity.LEFT, 12, 0, 0, 70);
        root.addView(exit, ep);
    }

    /** The page's own process died (memory, a WebView update): a fresh WebView takes its place, the app stays open. */
    private void renewWeb(WebView dead) {
        try {
            if (customView != null) hideFull();
            if (refresh != null) refresh.removeView(dead);
            dead.destroy();
        } catch (Throwable ignored) {
        }
        if (web == dead) web = null;
        Activity a = getParentActivity();
        if (a == null || refresh == null || isFinishing()) return;
        try {
            web = makeWeb(a);
            refresh.addView(web, new ViewGroup.LayoutParams(-1, -1));
            web.loadUrl(HOME);
        } catch (Throwable e) {
            finishFragment();
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView makeWeb(Context context) {
        WebView web = new WebView(context);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (android.os.Build.VERSION.SDK_INT >= 23) s.setOffscreenPreRaster(true); // smoother scrolling of the feed
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(Color.BLACK);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return outside(request.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (refresh != null) refresh.setRefreshing(false);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                AndroidUtilities.runOnUIThread(() -> renewWeb(view));
                return true; // never take the whole app down with the page
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                showFull(view, callback);
            }

            @Override
            public void onHideCustomView() {
                hideFull();
            }
        });
        return web;
    }

    /** Pages outside YouTube and Google sign-in open in the phone's browser. */
    private boolean outside(Uri uri) {
        if (uri == null) return true;
        String scheme = uri.getScheme();
        if (!"https".equals(scheme) && !"http".equals(scheme)) return true;
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")
                || host.endsWith(".google.com") || host.equals("google.com") || host.endsWith(".gstatic.com")
                || host.endsWith(".googleusercontent.com") || host.endsWith(".ytimg.com") || host.endsWith(".ggpht.com")) {
            return false;
        }
        Activity a = getParentActivity();
        if (a != null) Browser.openUrl(a, uri);
        return true;
    }

    private void showFull(View view, WebChromeClient.CustomViewCallback callback) {
        if (customView != null) {
            callback.onCustomViewHidden();
            return;
        }
        customView = view;
        customCallback = callback;
        root.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        refresh.setVisibility(View.GONE);
        exit.setVisibility(View.GONE);
        Activity a = getParentActivity();
        if (a != null) {
            a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            bars(a.getWindow(), false);
        }
    }

    private void hideFull() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        refresh.setVisibility(View.VISIBLE);
        exit.setVisibility(View.VISIBLE);
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
        Activity a = getParentActivity();
        if (a != null) {
            a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            bars(a.getWindow(), true);
        }
    }

    private static void bars(Window w, boolean show) {
        if (w == null) return;
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
        if (show) {
            c.show(WindowInsetsCompat.Type.systemBars());
        } else {
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsetsCompat.Type.systemBars());
        }
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        return false;
    }

    @Override
    public boolean isLightStatusBar() {
        return false;
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (customView != null) {
            if (invoked) hideFull();
            return false;
        }
        if (web != null && web.canGoBack()) {
            if (invoked) web.goBack();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        hideFull();
        if (web != null) {
            try {
                web.stopLoading();
                ViewGroup p = (ViewGroup) web.getParent();
                if (p != null) p.removeView(web);
                web.destroy();
            } catch (Throwable ignore) {
            }
            web = null;
        }
        super.onFragmentDestroy();
    }
}
