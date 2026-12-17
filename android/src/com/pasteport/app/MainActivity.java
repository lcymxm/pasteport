package com.pasteport.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * PastePort 安卓端。
 *
 * 它本身不实现同步逻辑，界面就是电脑上跑的那套网页（局域网内直接访问）。
 * 原生这层只做四件网页做不到的事：
 *   1. UDP 广播自动发现电脑（不用手输 IP）
 *   2. 真正的剪贴板读写（http 页面拿不到 navigator.clipboard）
 *   3. 记住地址和令牌，下次直接进
 *   4. 从别的 App「分享 → PastePort」直接发到电脑
 */
public class MainActivity extends Activity {

    private static final int C_BG = 0xFF0A0C0F;
    private static final int C_CARD = 0xFF131920;
    private static final int C_LINE = 0xFF1E2833;
    private static final int C_FG = 0xFFE8EEF4;
    private static final int C_DIM = 0xFF9AA8B6;
    private static final int C_ACC = 0xFF2DD4BF;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private WebView web;
    private LinearLayout deviceList;
    private ProgressBar spinner;
    private TextView hint;
    private boolean scanning;
    private boolean onConnecting;

    private static final String VERSION = "0.3.6";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().setBackgroundDrawable(new ColorDrawable(C_BG));
            getWindow().setStatusBarColor(C_BG);
            getWindow().setNavigationBarColor(C_BG);

            if (handleShare(getIntent())) return;

            String url = Prefs.url(this);
            if (url != null) {
                showConnecting(url);
            } else {
                showDiscover();
            }
        } catch (Throwable t) {
            // WebView 缺失、ROM 异常时不要静默闪退：把原因显示出来，并给一条退路
            showFatal(t);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    /* ---------------- 分享进入 ---------------- */

    private boolean handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return false;
        if (!"text/plain".equals(intent.getType())) return false;
        CharSequence cs = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (cs == null || cs.toString().trim().isEmpty()) return false;

        final String text = cs.toString();
        final String base = Prefs.url(this);
        final String token = Prefs.token(this);
        if (base == null || token == null) {
            toast("请先连接一次电脑");
            return false;
        }
        toast("正在发送到电脑…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Net.postClip(base, token, text);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(ok ? "已发送到电脑剪贴板" : "发送失败，确认电脑还开着且在同一 Wi-Fi");
                        finish();
                    }
                });
            }
        }).start();
        return true;
    }

    /* ---------------- 快速启动 ---------------- */

    /**
     * 启动先用最多 0.9 秒 ping 上次的电脑：
     * 通了就直接进控制台；不通马上进发现页开始搜，不让用户对着白屏干等。
     */
    private void showConnecting(final String savedUrl) {
        onConnecting = true;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setPadding(dp(22), dp(36), dp(22), dp(28));

        TextView title = new TextView(this);
        title.setText("PastePort");
        title.setTextColor(C_FG);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 27);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("正在连接上次的电脑…\n" + shortUrl(savedUrl));
        sub.setTextColor(C_DIM);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(10), 0, dp(18));
        root.addView(sub);

        ProgressBar bar = new ProgressBar(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(26), dp(26));
        blp.bottomMargin = dp(12);
        root.addView(bar, blp);

        Button skip = makeButton("没连上？重新搜索电脑", false);
        skip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onConnecting = false;
                showDiscover();
            }
        });
        root.addView(skip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(C_BG);
        scroll.addView(root);
        setContentView(scroll);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Net.ping(savedUrl);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!onConnecting || isFinishing()) return;
                        onConnecting = false;
                        if (ok) {
                            openWeb(savedUrl);
                        } else {
                            showDiscover();
                        }
                    }
                });
            }
        }).start();
    }

    private static String shortUrl(String u) {
        String s = u == null ? "" : u.replace("http://", "").replace("https://", "");
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /* ---------------- 发现页 ---------------- */

    private void showDiscover() {
        onConnecting = false;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(C_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(36), dp(22), dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("PastePort");
        title.setTextColor(C_FG);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 27);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("连接同一 Wi-Fi 下的电脑，之后复制粘贴直接互通");
        sub.setTextColor(C_DIM);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setPadding(0, dp(6), 0, dp(22));
        root.addView(sub);

        spinner = new ProgressBar(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(26), dp(26));
        sp.bottomMargin = dp(12);
        spinner.setLayoutParams(sp);
        root.addView(spinner);

        hint = new TextView(this);
        hint.setText("正在搜索局域网…");
        hint.setTextColor(C_DIM);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setPadding(0, 0, 0, dp(16));
        root.addView(hint);

        deviceList = new LinearLayout(this);
        deviceList.setOrientation(LinearLayout.VERTICAL);
        root.addView(deviceList);

        // 上次连过的电脑留一个快捷按钮：连不上时可以手动再试，不用重新输地址
        final String last = Prefs.url(this);
        if (last != null) {
            Button recent = makeButton("最近连接：" + shortUrl(last), true);
            recent.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWeb(last);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            rlp.topMargin = dp(4);
            root.addView(recent, rlp);
        }

        Button rescan = makeButton("重新搜索", false);
        rescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scan(true, false);
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        rp.topMargin = dp(10);
        root.addView(rescan, rp);

        // 手动输入：有些路由器会拦掉 UDP 广播
        TextView or = new TextView(this);
        or.setText("找不到？手动输入电脑上显示的地址");
        or.setTextColor(C_DIM);
        or.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        or.setPadding(0, dp(28), 0, dp(10));
        root.addView(or);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        final EditText input = new EditText(this);
        input.setHint("192.168.1.5:8787");
        input.setHintTextColor(0xFF4B5764);
        input.setTextColor(C_FG);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        input.setBackground(makeCard(12, C_BG, C_LINE));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        ilp.rightMargin = dp(8);
        row.addView(input, ilp);

        Button go = makeButton("连接", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String raw = input.getText().toString().trim();
                if (raw.isEmpty()) {
                    toast("先填电脑地址");
                    return;
                }
                openWeb(normalize(raw));
            }
        });
        row.addView(go, new LinearLayout.LayoutParams(dp(88), dp(46)));
        root.addView(row);

        TextView foot = new TextView(this);
        foot.setText("PastePort " + VERSION + " · 只申请网络相关权限 · 数据只在局域网内直连");
        foot.setTextColor(0xFF4B5764);
        foot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        foot.setPadding(0, dp(34), 0, 0);
        foot.setGravity(Gravity.CENTER);
        root.addView(foot);

        setContentView(scroll);
        scan(false, true);
    }

    private void scan(final boolean allowSweep, final boolean autoConnect) {
        if (scanning || deviceList == null) return;
        scanning = true;
        deviceList.removeAllViews();
        spinner.setVisibility(View.VISIBLE);
        hint.setText("正在搜索局域网…");

        new Thread(new Runnable() {
            @Override
            public void run() {
                WifiManager.MulticastLock lock = null;
                try {
                    // 有些机器的 Wi-Fi 芯片默认丢弃组播/广播，拿个锁再扫
                    try {
                        WifiManager wm = (WifiManager) getApplicationContext()
                                .getSystemService(Context.WIFI_SERVICE);
                        if (wm != null) {
                            lock = wm.createMulticastLock("pasteport-discovery");
                            lock.setReferenceCounted(false);
                            lock.acquire();
                        }
                    } catch (Exception ignored) {
                        // 拿不到锁也继续，广播多半还是能收到的
                    }

                    List<Discovery.Device> found = Discovery.scan(2500);
                    // 广播被路由器挡住时，只有用户点了「重新搜索」才退到网段扫描；
                    // 首次自动搜索不扫，免得一打开 App 就卡十几秒。
                    if (found.isEmpty() && allowSweep) {
                        if (isWifiConnected()) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    hint.setText("广播没回应，正在扫描本网段…");
                                }
                            });
                            found = Discovery.sweepSubnet(lastPort());
                        } else {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    hint.setText("当前不是 Wi-Fi 网络，请连到和电脑同一个 Wi-Fi 再试");
                                }
                            });
                        }
                    }

                    final List<Discovery.Device> result = found;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            scanning = false;
                            spinner.setVisibility(View.GONE);
                            // 网段里只有一台电脑就直接进，省掉一次点击
                            if (autoConnect && result.size() == 1) {
                                Discovery.Device d = result.get(0);
                                openWeb("http://" + d.host + ":" + d.port + "/");
                            } else {
                                renderDevices(result);
                            }
                        }
                    });
                } catch (Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            scanning = false;
                            spinner.setVisibility(View.GONE);
                            hint.setText("搜索出错：" + t.getClass().getSimpleName() + "。可手动输入电脑地址。");
                        }
                    });
                } finally {
                    if (lock != null) {
                        try { lock.release(); } catch (Exception ignored) { }
                    }
                }
            }
        }).start();
    }

    /**
     * 只有真的连着 Wi-Fi 才做网段扫描。
     * 手机流量网段也是 10.x.x.x，扫它既没意义又慢。
     */
    @SuppressWarnings("deprecation")
    private boolean isWifiConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            NetworkInfo ni = cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true; // 判断不了就别拦着用户
        }
    }

    private void renderDevices(List<Discovery.Device> found) {
        deviceList.removeAllViews();
        if (found.isEmpty()) {
            hint.setText("没找到电脑。确认电脑上的 PastePort 正在运行、手机和电脑在同一个 Wi-Fi；" +
                    "点「重新搜索」会扫描整个网段，或者直接在下面手动输入地址。");
            return;
        }
        hint.setText("点一下就连过去");
        for (final Discovery.Device d : found) {
            Button b = makeButton(d.name + "\n" + d.host + ":" + d.port, false);
            b.setAllCaps(false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            b.setLineSpacing(dp(4), 1f);
            b.setPadding(dp(16), dp(12), dp(16), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWeb("http://" + d.host + ":" + d.port + "/");
                }
            });
            deviceList.addView(b, lp);
        }
    }

    /* ---------------- 网页 ---------------- */

    /**
     * 上次连过的端口。电脑的默认端口被占用时会顺延，所以网段扫描也要试一下它。
     * 解析失败返回 0。
     */
    private int lastPort() {
        String url = Prefs.url(this);
        if (url == null) return 0;
        try {
            int port = new java.net.URL(url).getPort();
            return port > 0 ? port : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private void openWeb(String url) {
        onConnecting = false;
        try {
            if (web == null) {
                web = new WebView(this);
                web.setBackgroundColor(C_BG);

                WebSettings s = web.getSettings();
                s.setJavaScriptEnabled(true);
                s.setDomStorageEnabled(true);
                s.setAllowFileAccess(false);
                s.setAllowContentAccess(false);
                s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                s.setUserAgentString(s.getUserAgentString() + " PastePort/" + VERSION);

                web.addJavascriptInterface(new Bridge(this), "PastePort");
                web.setWebViewClient(Build.VERSION.SDK_INT >= 26
                        ? new WebClient26() : new WebClientBase());
                web.setOverScrollMode(View.OVER_SCROLL_NEVER);
            }
            setContentView(web);
            String target = url.endsWith("/") ? url : url + "/";
            // 把上次配对拿到的令牌带上：电脑 IP 变了也能直接接上，不用重新扫码/输码
            String token = Prefs.token(this);
            if (token != null && token.length() > 0) {
                target = target + (target.contains("?") ? "&" : "?") + "t=" + Uri.encode(token);
            }
            web.loadUrl(target);
        } catch (Throwable t) {
            showFatal(t);
        }
    }

    private class WebClientBase extends WebViewClient {
        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            showWebError(description, failingUrl);
        }
    }

    /**
     * Android 8.0+：WebView 渲染进程可能因内存不足或驱动问题被杀。
     * 不处理的话整个 App 会跟着闪退；这里销毁旧 WebView 并重建，连接记录还在。
     */
    private class WebClient26 extends WebClientBase {
        @Override
        public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
            try {
                if (view == web) {
                    web = null;
                    view.destroy();
                    String url = Prefs.url(MainActivity.this);
                    if (url != null) openWeb(url);
                    else showDiscover();
                }
            } catch (Throwable ignored) {
                // 兜底页都画不出来的极端情况
            }
            return true;
        }
    }

    /** 网页打不开时的兜底页：给「重试 / 重新搜索 / 用系统浏览器打开」三条路。 */
    private void showWebError(String description, final String url) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setPadding(dp(22), dp(36), dp(22), dp(28));

        TextView title = new TextView(this);
        title.setText("打不开电脑上的页面");
        title.setTextColor(C_FG);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        root.addView(title);

        TextView body = new TextView(this);
        body.setText(description + "\n" + url
                + "\n\n确认电脑上的 PastePort 还在运行，并且手机和电脑连的是同一个 Wi-Fi。");
        body.setTextColor(C_DIM);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        body.setPadding(0, dp(12), 0, dp(18));
        body.setTextIsSelectable(true);
        root.addView(body);

        Button retry = makeButton("重试", true);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWeb(url);
            }
        });
        root.addView(retry, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        Button rescan = makeButton("重新搜索电脑", false);
        rescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDiscover();
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        rp.topMargin = dp(10);
        root.addView(rescan, rp);

        Button browser = makeButton("用系统浏览器打开", false);
        browser.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInBrowser(url);
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        bp.topMargin = dp(10);
        root.addView(browser, bp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(C_BG);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void showFatal(Throwable t) {
        try {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(C_BG);
            root.setPadding(dp(22), dp(36), dp(22), dp(28));

            TextView title = new TextView(this);
            title.setText("PastePort 启动失败");
            title.setTextColor(C_FG);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
            title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            root.addView(title);

            TextView body = new TextView(this);
            body.setText(String.valueOf(t));
            body.setTextColor(C_DIM);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            body.setPadding(0, dp(12), 0, dp(18));
            body.setTextIsSelectable(true);
            root.addView(body);

            Button reset = makeButton("清除记录并重新搜索", true);
            reset.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.clear(MainActivity.this);
                    web = null;
                    showDiscover();
                }
            });
            root.addView(reset, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

            ScrollView scroll = new ScrollView(this);
            scroll.setBackgroundColor(C_BG);
            scroll.addView(root);
            setContentView(scroll);
        } catch (Throwable ignored) {
            // 连错误页都画不出来就没办法了
        }
    }

    private void openInBrowser(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("没有可用的浏览器");
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            try { web.destroy(); } catch (Exception ignored) { }
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    /* ---------------- 小工具 ---------------- */

    private static String normalize(String raw) {
        String s = raw.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        int schemeEnd = s.indexOf("://") + 3;
        String head = s.substring(0, schemeEnd);
        String rest = s.substring(schemeEnd);
        int slash = rest.indexOf('/');
        String hostPort = slash < 0 ? rest : rest.substring(0, slash);
        if (!hostPort.contains(":")) hostPort = hostPort + ":8787";
        return head + hostPort + "/";
    }

    private Button makeButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setAllCaps(false);
        b.setTextColor(primary ? 0xFF04231F : C_FG);
        if (primary) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(C_ACC);
            g.setCornerRadius(dp(11));
            b.setBackground(g);
        } else {
            b.setBackground(makeCard(12, C_CARD, C_LINE));
        }
        b.setStateListAnimator(null);
        return b;
    }

    private GradientDrawable makeCard(int radiusDp, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
