package com.supernova.googlecompanion.bridge;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.google.android.libraries.launcherclient.ILauncherOverlay;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Experimental Google Discover provider backed by an isolated WebView session. */
final class WebDiscoverOverlay extends ILauncherOverlay.Stub {
    private static final String TAG = "SupernovaWebDiscover";
    private static final String FEED_URL = "https://www.google.com";

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final WindowManager windowManager;
    private FrameLayout root;
    private WebView webView;
    private WindowManager.LayoutParams windowParams;
    private ILauncherOverlayCallback callback;
    private ValueAnimator animator;
    private float progress;
    private boolean attached;
    private boolean destroyed;

    WebDiscoverOverlay(Context context) {
        this.context = context.getApplicationContext();
        windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    @Override public void startScroll() {
        mainHandler.post(() -> {
            cancelAnimator();
            if (root != null) root.setVisibility(View.VISIBLE);
        });
    }

    @Override public void onScroll(float value) {
        mainHandler.post(() -> applyProgress(value, true));
    }

    @Override public void endScroll() {
        mainHandler.post(() -> animateTo(progress >= 0.5f ? 1f : 0f));
    }

    @Override public void windowAttached(
            WindowManager.LayoutParams launcherParams,
            ILauncherOverlayCallback overlayCallback,
            int flags
    ) {
        mainHandler.post(() -> attach(launcherParams, overlayCallback));
    }

    @Override public void windowAttached2(Bundle bundle, ILauncherOverlayCallback overlayCallback) {
        mainHandler.post(() -> {
            WindowManager.LayoutParams params = null;
            if (bundle != null) {
                bundle.setClassLoader(WindowManager.LayoutParams.class.getClassLoader());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    params = bundle.getParcelable("layout_params", WindowManager.LayoutParams.class);
                } else {
                    //noinspection deprecation
                    params = bundle.getParcelable("layout_params");
                }
            }
            attach(params, overlayCallback);
        });
    }

    private void attach(WindowManager.LayoutParams launcherParams, ILauncherOverlayCallback overlayCallback) {
        if (destroyed || attached) return;
        callback = overlayCallback;
        if (launcherParams == null || launcherParams.token == null) {
            Log.e(TAG, "Launcher window token is missing; WebView overlay cannot attach");
            return;
        }
        ensureView();
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
        windowParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                flags,
                PixelFormat.TRANSLUCENT
        );
        windowParams.token = launcherParams.token;
        windowParams.gravity = Gravity.TOP | Gravity.START;
        windowParams.setTitle("SupernovaWebDiscover");
        windowParams.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            windowParams.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowParams.setFitInsetsTypes(0);
        }
        try {
            windowManager.addView(root, windowParams);
            attached = true;
            root.setVisibility(View.INVISIBLE);
            applyProgress(progress, false);
            Log.i(TAG, "WebView overlay attached to launcher window");
            if (webView.getUrl() == null) webView.loadUrl(FEED_URL);
        } catch (RuntimeException error) {
            attached = false;
            Log.e(TAG, "Unable to attach WebView overlay window", error);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void ensureView() {
        if (root != null) return;
        root = new FrameLayout(context);
        root.setBackgroundColor(Color.WHITE);
        webView = new WebView(context);
        webView.setBackgroundColor(Color.WHITE);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setUserAgentString(buildMobileChromeUserAgent());
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                return scheme != null && !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
            }

            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
                Log.d(TAG, "Page loaded: " + url);
            }
        });
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
    }

    private String buildMobileChromeUserAgent() {
        String defaultUa = WebSettings.getDefaultUserAgent(context);
        Matcher matcher = Pattern.compile("Chrome/([0-9]+)").matcher(defaultUa);
        String major = matcher.find() ? matcher.group(1) : "120";
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/" + major
                + ".0.0.0 Mobile Safari/537.36";
    }

    private void applyProgress(float value, boolean notifyLauncher) {
        progress = Math.max(0f, Math.min(1f, value));
        if (root == null) return;
        int width = root.getWidth();
        if (width <= 0) width = context.getResources().getDisplayMetrics().widthPixels;
        root.setVisibility(progress > 0f || value > 0f ? View.VISIBLE : View.INVISIBLE);
        root.setTranslationX(-width * (1f - progress));
        if (notifyLauncher && callback != null) {
            try {
                callback.overlayScrollChanged(progress);
            } catch (Exception error) {
                Log.w(TAG, "Unable to report overlay progress", error);
            }
        }
    }

    private void animateTo(float target) {
        cancelAnimator();
        if (root == null) return;
        float start = progress;
        animator = ValueAnimator.ofFloat(start, target);
        animator.setDuration(220L);
        animator.addUpdateListener(value -> applyProgress((Float) value.getAnimatedValue(), true));
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (target == 0f && root != null) root.setVisibility(View.INVISIBLE);
                animator = null;
            }
        });
        animator.start();
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override public void windowDetached(boolean isChangingConfigurations) {
        mainHandler.post(() -> {
            cancelAnimator();
            if (root != null && attached) {
                try {
                    windowManager.removeView(root);
                } catch (RuntimeException error) {
                    Log.w(TAG, "Unable to detach WebView overlay", error);
                }
            }
            attached = false;
        });
    }

    @Override public void closeOverlay(int flags) {
        mainHandler.post(() -> animateTo(0f));
    }

    @Override public void openOverlay(int flags) {
        mainHandler.post(() -> {
            if (root != null) {
                root.setVisibility(View.VISIBLE);
                animateTo(1f);
            }
        });
    }

    @Override public void onPause() {
        mainHandler.post(() -> {
            if (webView != null) {
                webView.onPause();
                CookieManager.getInstance().flush();
            }
        });
    }

    @Override public void onResume() {
        mainHandler.post(() -> {
            if (webView != null) webView.onResume();
        });
    }

    @Override public void setActivityState(int activityState) {
        if ((activityState & 2) != 0) onResume(); else onPause();
    }

    @Override public void requestVoiceDetection(boolean start) { }

    @Override public String getVoiceSearchLanguage() { return ""; }

    @Override public boolean isVoiceDetectionRunning() { return false; }

    @Override public boolean hasOverlayContent() { return true; }

    @Override public void unusedMethod() { }

    @Override public boolean startSearch(byte[] data, Bundle bundle) { return false; }

    void destroy() {
        mainHandler.post(() -> {
            if (destroyed) return;
            destroyed = true;
            cancelAnimator();
            if (root != null && attached) {
                try {
                    windowManager.removeView(root);
                } catch (RuntimeException error) {
                    Log.w(TAG, "Unable to remove WebView overlay", error);
                }
            }
            attached = false;
            if (webView != null) {
                webView.stopLoading();
                webView.destroy();
                webView = null;
            }
            root = null;
            callback = null;
        });
    }
}
