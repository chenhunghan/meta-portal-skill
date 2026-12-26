package local.portal.web;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows one website as if it were an app: no address bar or tabs, and links to other sites do nothing.
 *
 * As a "tv" it says it is a smart TV, for YouTube's TV page, which a phone controls. The home app's
 * Dial opens it with the code that connects the phone, in the extra "query". When the phone's video is
 * over it goes back to the home page, unless someone has touched the screen.
 */
public final class WebApp extends Activity {
    private FrameLayout root;
    private WebView web;
    private View video;
    private WebChromeClient.CustomViewCallback videoClosed;

    private static final int LOOK_MS = 5000;
    private static final int LOOKS_WITHOUT_VIDEO = 4;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable look = this::look;
    private final Runnable hideBar = () -> fullScreen(watching());
    private final Runnable back = () -> away = false;
    private static final int BAR_MS = 5000;
    private boolean played;
    /** Out of sight, or loading again: the page's complaints about a lost connection are old news. */
    private boolean away;
    private int without;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(tv() ? Color.WHITE : Color.BLACK); // YouTube's cookie page counts on white.
        root.addView(web);
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        if (tv()) { // YouTube sends anything called "Android" to its phone page.
            s.setUserAgentString(s.getUserAgentString().replaceFirst("\\(.*?\\)", "(Linux; " + android.os.Build.MODEL + ")")
                    .replace(" Version/4.0", "").replace(" Mobile ", " ") + " SMART-TV");
            s.setTextZoom(100); // A TV page has no room for the Portal's larger text.
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return r.isForMainFrame() && !ours(r.getUrl());
            }

            @Override public void onPageFinished(WebView v, String url) {
                away = false;
            }

            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                if (!tv()) return;
                handler.removeCallbacks(hideBar);
                hideBar.run();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            /** Nothing instead of a big grey play sign while a video loads. */
            @Override public Bitmap getDefaultVideoPoster() {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }

            @Override public boolean onJsAlert(WebView v, String url, String message, JsResult result) {
                if (!away) return false;
                result.cancel();
                return true;
            }

            /** Protected video only. The camera, microphone and so on stay off. */
            @Override public void onPermissionRequest(PermissionRequest r) {
                List<String> ok = new ArrayList<>();
                for (String what : r.getResources()) {
                    if (what.equals(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) ok.add(what);
                }
                if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
            }

            @Override public void onShowCustomView(View v, CustomViewCallback done) {
                if (video != null) onHideCustomView();
                video = v;
                videoClosed = done;
                root.addView(v, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                fullScreen(true);
            }

            @Override public void onHideCustomView() {
                if (video == null) return;
                root.removeView(video);
                video = null;
                web.setVisibility(View.VISIBLE);
                fullScreen(false);
                videoClosed.onCustomViewHidden();
            }
        });
        if (tv() || state == null || web.restoreState(state) == null) web.loadUrl(start(getIntent()));
        watchPhone(getIntent());
    }

    private void watchPhone(Intent i) {
        if (!tv() || !i.hasExtra("query")) return;
        played = false;
        without = 0;
        handler.removeCallbacks(look);
        handler.postDelayed(look, LOOK_MS);
    }

    /** YouTube's TV page is at #/watch while it shows a video, also a paused one. */
    private boolean watching() {
        String url = web.getUrl();
        return tv() && url != null && url.contains("/watch");
    }

    private void look() {
        boolean watching = watching();
        played |= watching;
        without = watching ? 0 : without + 1;
        if (played && without >= LOOKS_WITHOUT_VIDEO) {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else {
            handler.postDelayed(look, LOOK_MS);
        }
    }

    /** A touch shows the Home button over the video for a moment. Using the other pages by hand keeps them open. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (tv() && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (watching()) {
                fullScreen(false);
                handler.removeCallbacks(hideBar);
                handler.postDelayed(hideBar, BAR_MS);
            } else {
                handler.removeCallbacks(look);
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private boolean tv() {
        return getResources().getBoolean(R.bool.tv);
    }

    private String start(Intent i) {
        String query = i.getStringExtra("query");
        String url = getString(R.string.url);
        return query == null || !query.matches("[A-Za-z0-9_.%=&-]{1,1000}") ? url : url + "?" + query;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("query")) web.loadUrl(start(i));
        if (i.getBooleanExtra("fresh", false)) { // The home page has just connected this app's VPN again.
            handler.removeCallbacks(back);
            away = true;
            web.reload();
        }
        watchPhone(i);
    }

    /** The site itself and its subdomains, over https. */
    private boolean ours(Uri u) {
        String host = u.getHost();
        String site = getString(R.string.site);
        return "https".equals(u.getScheme()) && host != null && (host.equals(site) || host.endsWith("." + site));
    }

    private void fullScreen(boolean on) {
        root.setSystemUiVisibility(!on ? 0 : View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onBackPressed() {
        if (video != null) web.getWebChromeClient().onHideCustomView();
        else if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** Leaving stops the video, so it doesn't go on playing behind the home page. */
    @Override protected void onStop() {
        super.onStop();
        handler.removeCallbacksAndMessages(null);
        away = true;
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
        web.evaluateJavascript("document.querySelectorAll('video,audio').forEach(m => m.pause())", null);
        web.onPause();
        CookieManager.getInstance().flush();
        if (tv()) finish(); // Otherwise a phone could go on playing videos here, out of sight.
    }

    @Override protected void onStart() {
        super.onStart();
        web.onResume();
        handler.post(back); // Unless onNewIntent, which comes right after this, loads the page again.
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        web.saveState(state);
    }

    @Override protected void onDestroy() {
        root.removeAllViews();
        web.destroy();
        super.onDestroy();
    }
}
