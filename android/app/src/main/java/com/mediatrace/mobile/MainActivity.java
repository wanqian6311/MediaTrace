package com.mediatrace.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MediaTrace 安卓版主界面：内置浏览器（WebView）+ 媒体发现面板 + DLNA 投屏面板。
 * 发现与投屏方法移植自 MediaTrace 扩展：网络请求拦截（对应 webRequest）+ 页面注入脚本（对应 content.js / traffic-main.js）
 * + 原生 SSDP/DLNA（对应 native-host）。
 */
public class MainActivity extends Activity {
    private static final String HOME_URL = "file:///android_asset/home.html";
    private static final int COLOR_PRIMARY = Color.parseColor("#007AFF");
    private static final int COLOR_SECONDARY = Color.parseColor("#6B6B70");
    private static final int COLOR_DANGER = Color.parseColor("#FF3B30");

    private WebView webView;
    private EditText urlInput;
    private ProgressBar progressBar;
    private Switch detectSwitch;
    private TextView btnMedia;
    private TextView btnDevices;
    private TextView btnBack;
    private TextView btnForward;
    private TextView btnReload;
    private TextView btnHome;
    private TextView castInfo;
    private TextView castStop;
    private SeekBar castSeek;
    private LinearLayout castBar;
    private View sheetScrim;
    private LinearLayout sheetRoot;
    private TextView sheetTitle;
    private TextView btnClose;
    private TextView tabMedia;
    private TextView tabDevices;
    private LinearLayout panelMedia;
    private LinearLayout panelDevices;
    private TextView mediaSummary;
    private TextView mediaEmpty;
    private TextView btnClear;
    private ListView mediaList;
    private TextView deviceStatus;
    private TextView btnRefresh;
    private CheckBox rememberDevice;
    private CheckBox autoCastNext;
    private TextView btnToggleManual;
    private LinearLayout manualForm;
    private EditText deviceName;
    private EditText deviceUrl;
    private TextView btnAddDevice;
    private TextView btnToggleLog;
    private TextView logText;
    private TextView deviceEmpty;
    private ListView deviceList;
    private Switch adBlockSwitch;
    private TextView adBlockStatus;
    private FrameLayout fullscreenContainer;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private int orientationBeforeFullscreen = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;

    private MediaAdapter mediaAdapter;
    private DeviceAdapter deviceAdapter;
    private MediaStore store;
    private Prefs prefs;
    private List<FavoriteSite> favoriteSites = new ArrayList<>();
    private List<CastRecord> castHistory = new ArrayList<>();
    private List<WatchRecord> watchHistory = new ArrayList<>();
    private String currentPageTitle = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService ioPool;

    private String injectJs = "";
    private AdBlocker adBlocker;
    private volatile boolean adBlockEnabled = true;
    private final AtomicInteger adBlockedCount = new AtomicInteger(0);
    private String currentPageUrl = "";
    private List<DlnaDevice> devices = new ArrayList<>();
    private String selectedDeviceId;
    private Set<String> connectedIds = new LinkedHashSet<>();
    private boolean sheetOpen = false;
    private boolean devicesTab = false;
    private boolean urlBarFocused = false;

    private boolean castingActive = false;
    private DlnaDevice castingDevice;
    private String castingMediaUrl = "";
    private Double castingDuration;
    private int positionFailures = 0;
    private long lastSeekAt = 0;
    private boolean userDraggingSeek = false;
    private String autoCastSessionPage = "";
    private String autoCastSessionMedia = "";
    private boolean autoCastInFlight = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        ioPool = Executors.newCachedThreadPool();
        injectJs = readAsset("inject.js");
        adBlocker = AdBlocker.parse(readAsset("adblock.txt"));
        adBlockEnabled = prefs.isAdBlockEnabled();
        setContentView(R.layout.activity_main);
        bindViews();
        setupListeners();

        devices = prefs.getDevices();
        selectedDeviceId = prefs.getSelectedDeviceId();
        connectedIds = new LinkedHashSet<>(prefs.getConnectedDeviceIds());
        if (findDevice(selectedDeviceId) == null) selectedDeviceId = null;
        favoriteSites = prefs.getSites();
        castHistory = prefs.getCastHistory();
        watchHistory = prefs.getWatchHistory();

        store = new MediaStore(new MediaStore.Scheduler() {
            @Override public void postDelayed(Runnable runnable, long delayMs) {
                handler.postDelayed(runnable, delayMs);
            }
        }, new MediaStore.Listener() {
            @Override public void onMediaChanged() {
                onStoreChanged();
            }
        });
        store.setDetectionEnabled(prefs.isDetectionEnabled());
        detectSwitch.setChecked(prefs.isDetectionEnabled());

        initWebView();
        refreshMediaUi();
        refreshDeviceUi();

        String startUrl = savedInstanceState == null ? null : savedInstanceState.getString("pageUrl");
        if (savedInstanceState != null) {
            devicesTab = savedInstanceState.getBoolean("devicesTab", false);
            if (savedInstanceState.getBoolean("sheetOpen", false)) openSheet(devicesTab);
        }
        webView.loadUrl(startUrl == null || startUrl.isEmpty() ? HOME_URL : startUrl);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("pageUrl", currentPageUrl);
        outState.putBoolean("sheetOpen", sheetOpen);
        outState.putBoolean("devicesTab", devicesTab);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (ioPool != null) ioPool.shutdownNow();
        if (webView != null) {
            webView.removeJavascriptInterface("MediaTrace");
            webView.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) { exitFullscreen(); return; }
        if (sheetOpen) { closeSheet(); return; }
        if (webView != null && webView.canGoBack()) { webView.goBack(); return; }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------------
    // 视图初始化
    // ---------------------------------------------------------------------

    private void bindViews() {
        webView = (WebView) findViewById(R.id.webview);
        urlInput = (EditText) findViewById(R.id.url_input);
        progressBar = (ProgressBar) findViewById(R.id.progress);
        detectSwitch = (Switch) findViewById(R.id.detect_switch);
        btnMedia = (TextView) findViewById(R.id.btn_media);
        btnDevices = (TextView) findViewById(R.id.btn_devices);
        btnBack = (TextView) findViewById(R.id.btn_back);
        btnForward = (TextView) findViewById(R.id.btn_forward);
        btnReload = (TextView) findViewById(R.id.btn_reload);
        btnHome = (TextView) findViewById(R.id.btn_home);
        castInfo = (TextView) findViewById(R.id.cast_info);
        castStop = (TextView) findViewById(R.id.cast_stop);
        castSeek = (SeekBar) findViewById(R.id.cast_seek);
        castBar = (LinearLayout) findViewById(R.id.cast_bar);
        sheetScrim = findViewById(R.id.sheet_scrim);
        sheetRoot = (LinearLayout) findViewById(R.id.sheet_root);
        sheetTitle = (TextView) findViewById(R.id.sheet_title);
        btnClose = (TextView) findViewById(R.id.btn_close);
        tabMedia = (TextView) findViewById(R.id.tab_media);
        tabDevices = (TextView) findViewById(R.id.tab_devices);
        panelMedia = (LinearLayout) findViewById(R.id.panel_media);
        panelDevices = (LinearLayout) findViewById(R.id.panel_devices);
        mediaSummary = (TextView) findViewById(R.id.media_summary);
        mediaEmpty = (TextView) findViewById(R.id.media_empty);
        btnClear = (TextView) findViewById(R.id.btn_clear);
        mediaList = (ListView) findViewById(R.id.media_list);
        deviceStatus = (TextView) findViewById(R.id.device_status);
        btnRefresh = (TextView) findViewById(R.id.btn_refresh);
        rememberDevice = (CheckBox) findViewById(R.id.remember_device);
        autoCastNext = (CheckBox) findViewById(R.id.auto_cast_next);
        btnToggleManual = (TextView) findViewById(R.id.btn_toggle_manual);
        manualForm = (LinearLayout) findViewById(R.id.manual_form);
        deviceName = (EditText) findViewById(R.id.device_name);
        deviceUrl = (EditText) findViewById(R.id.device_url);
        btnAddDevice = (TextView) findViewById(R.id.btn_add_device);
        btnToggleLog = (TextView) findViewById(R.id.btn_toggle_log);
        logText = (TextView) findViewById(R.id.log_text);
        deviceEmpty = (TextView) findViewById(R.id.device_empty);
        deviceList = (ListView) findViewById(R.id.device_list);
        adBlockSwitch = (Switch) findViewById(R.id.adblock_switch);
        adBlockStatus = (TextView) findViewById(R.id.adblock_status);
        fullscreenContainer = (FrameLayout) findViewById(R.id.fullscreen_container);
    }

    private void setupListeners() {
        mediaAdapter = new MediaAdapter(this, new MediaAdapter.Listener() {
            @Override public void onCast(MediaItem item, TextView button) {
                DlnaDevice device = findDevice(selectedDeviceId);
                if (device == null) {
                    openSheet(true);
                    deviceStatus.setText("请先选择一个 DLNA 设备");
                    toast("请选择设备", "请先选择一个 DLNA 设备", true);
                    return;
                }
                performCast(item, device, button);
            }

            @Override public void onCopy(MediaItem item, TextView button) {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("media-url", item.url));
                button.setText("已复制");
                toast("已复制", item.url, false);
            }
        });
        mediaList.setAdapter(mediaAdapter);

        deviceAdapter = new DeviceAdapter(this, new DeviceAdapter.Listener() {
            @Override public void onSelect(DlnaDevice device) {
                selectedDeviceId = device.id;
                if (prefs.isRememberDevice()) prefs.setSelectedDeviceId(selectedDeviceId);
                refreshDeviceUi();
                toast("已选择设备", device.name, false);
            }

            @Override public void onRemove(DlnaDevice device) {
                devices.remove(device);
                if (device.id.equals(selectedDeviceId)) {
                    selectedDeviceId = null;
                    prefs.setSelectedDeviceId(null);
                }
                connectedIds.remove(device.id);
                prefs.saveDevices(devices);
                prefs.saveConnectedDeviceIds(connectedIds);
                refreshDeviceUi();
                deviceStatus.setText("已删除 · " + device.name);
            }
        });
        deviceList.setAdapter(deviceAdapter);

        // 地址栏
        findViewById(R.id.btn_go).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navigateFromInput(); }
        });
        urlInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    navigateFromInput();
                    return true;
                }
                return false;
            }
        });
        urlInput.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) { urlBarFocused = hasFocus; }
        });
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (webView.canGoBack()) webView.goBack(); }
        });
        btnForward.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (webView.canGoForward()) webView.goForward(); }
        });
        btnReload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { webView.reload(); }
        });
        btnHome.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { webView.loadUrl(HOME_URL); }
        });

        // 底部栏
        detectSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                prefs.setDetectionEnabled(isChecked);
                store.setDetectionEnabled(isChecked);
                refreshMediaUi();
                if (isChecked) {
                    toast("自动检测已开启", "正在刷新页面以重新捕获媒体", false);
                    webView.reload();
                } else {
                    toast("自动检测已关闭", "已清空当前页面检测结果", false);
                }
            }
        });
        // 广告拦截开关
        adBlockSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (isChecked == adBlockEnabled) return;
                adBlockEnabled = isChecked;
                prefs.setAdBlockEnabled(isChecked);
                refreshAdBlockUi();
                if (isChecked) {
                    toast("广告拦截已开启", "已按内置规则拦截广告与追踪请求，正在刷新页面", false);
                } else {
                    toast("广告拦截已关闭", "正在刷新页面", false);
                }
                webView.reload();
            }
        });
        refreshAdBlockUi();
        btnMedia.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSheet(false); }
        });
        btnDevices.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSheet(true); }
        });

        // 面板
        sheetScrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeSheet(); }
        });
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeSheet(); }
        });
        tabMedia.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTab(false); }
        });
        tabDevices.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTab(true); }
        });
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("清空检测结果？")
                        .setMessage("将清除当前网页已经捕获的全部媒体地址，此操作无法撤销。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface dialog, int which) {
                                store.clearWithSuppress();
                            }
                        }).show();
            }
        });

        // 投屏控制条
        castStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stopCasting(true); }
        });
        castSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { /* 拖动中不处理 */ }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { userDraggingSeek = true; }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                userDraggingSeek = false;
                if (!castingActive || castingDevice == null || castingDuration == null || castingDuration <= 0) return;
                double target = castingDuration * seekBar.getProgress() / 1000.0;
                seekCasting(seekBar.getProgress() == 0 ? 0 : target);
            }
        });

        // 设备面板
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshDevices(); }
        });
        rememberDevice.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                prefs.setRememberDevice(isChecked);
                if (!isChecked) {
                    selectedDeviceId = null;
                    prefs.setSelectedDeviceId(null);
                }
                refreshDeviceUi();
            }
        });
        autoCastNext.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (isChecked && selectedDeviceId == null) {
                    autoCastNext.setChecked(false);
                    toast("请先选择设备", "选择一个 DLNA 设备后再开启下一集投屏", true);
                    return;
                }
                prefs.setAutoCastNext(isChecked);
                if (isChecked) {
                    toast("下一集投屏已开启", "当前视频和之后检测到的新视频将投到所选设备", false);
                    scheduleAutoCast();
                } else {
                    handler.removeCallbacks(autoCastRunnable);
                }
            }
        });
        btnToggleManual.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean show = manualForm.getVisibility() != View.VISIBLE;
                manualForm.setVisibility(show ? View.VISIBLE : View.GONE);
                btnToggleManual.setText(show ? "手动添加设备 ▴" : "手动添加设备 ▾");
            }
        });
        btnAddDevice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { addManualDevice(); }
        });
        btnToggleLog.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean show = logText.getVisibility() != View.VISIBLE;
                logText.setVisibility(show ? View.VISIBLE : View.GONE);
                btnToggleLog.setText(show ? "搜索日志 ▴" : "搜索日志 ▾");
            }
        });
    }

    private String readAsset(String name) {
        try {
            InputStream input = getAssets().open(name);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) > 0) output.write(buffer, 0, count);
            input.close();
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------------------------------------------------------------
    // WebView 与发现
    // ---------------------------------------------------------------------

    private void initWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        webView.setBackgroundColor(Color.WHITE);
        webView.addJavascriptInterface(new Bridge(), "MediaTrace");
        webView.setWebViewClient(new MtWebViewClient());
        webView.setWebChromeClient(new MtChromeClient());
    }

    // ---------------------------------------------------------------------
    // 网页视频全屏（WebChromeClient.onShowCustomView / onHideCustomView）
    // ---------------------------------------------------------------------

    /** 网页请求全屏时调用：把 WebView 提供的视频视图放进全屏容器，并隐藏系统栏、切到横屏。 */
    private void enterFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (view == null) return;
        if (fullscreenView != null) {
            if (callback != null) {
                try { callback.onCustomViewHidden(); } catch (Exception ignored) { /* 忽略重复请求 */ }
            }
            return;
        }
        fullscreenView = view;
        fullscreenCallback = callback;
        orientationBeforeFullscreen = getRequestedOrientation();
        if (sheetOpen) closeSheet();
        fullscreenContainer.removeAllViews();
        fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        fullscreenContainer.setVisibility(View.VISIBLE);
        applyFullscreenWindow(true);
    }

    /** 退出全屏：移除视频视图并恢复系统栏、状态栏与屏幕方向。 */
    private void exitFullscreen() {
        if (fullscreenView == null) return;
        View view = fullscreenView;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenView = null;
        fullscreenCallback = null;
        fullscreenContainer.removeView(view);
        fullscreenContainer.setVisibility(View.GONE);
        applyFullscreenWindow(false);
        if (callback != null) {
            try { callback.onCustomViewHidden(); } catch (Exception ignored) { /* 页面可能已退出全屏 */ }
        }
    }

    private void applyFullscreenWindow(boolean fullscreen) {
        Window window = getWindow();
        if (window == null) return;
        if (fullscreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else {
                window.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.show(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
                }
                window.setDecorFitsSystemWindows(true);
            } else {
                window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
            try { setRequestedOrientation(orientationBeforeFullscreen); } catch (Exception ignored) { /* 恢复方向失败不影响使用 */ }
        }
    }

    private class Bridge {
        @JavascriptInterface
        public void post(String json) {
            if (json == null) return;
            handler.post(new Runnable() {
                @Override public void run() { handleBridgeMessage(json); }
            });
        }
    }

    private void handleBridgeMessage(String json) {
        try {
            JSONObject msg = new JSONObject(json);
            String type = msg.optString("type", "");
            if ("DISCOVERED_URL".equals(type)) {
                String url = msg.optString("url", "");
                String contentType = msg.optString("contentType", "");
                String source = msg.optString("source", "dom");
                String pageUrl = msg.optString("pageUrl", "");
                if (!pageUrl.isEmpty() && !currentPageUrl.isEmpty() && !pageUrl.equals(currentPageUrl)) return;
                store.addCandidate(url, contentType, source, null);
            } else if ("PAGE_NAVIGATION_STARTED".equals(type) || "PAGE_NAVIGATED".equals(type)) {
                String url = msg.optString("url", "");
                if (!url.isEmpty()) onMainFrameUrl(url);
            } else if ("BILIBILI_DASH_METADATA".equals(type)) {
                JSONArray array = msg.optJSONArray("entries");
                List<MediaStore.DashEntry> entries = new ArrayList<>();
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject o = array.optJSONObject(i);
                        if (o == null) continue;
                        MediaStore.DashEntry entry = new MediaStore.DashEntry();
                        entry.key = o.optString("key", "");
                        entry.fileKey = o.optString("fileKey", "");
                        entry.url = o.optString("url", "");
                        entry.mediaTrack = o.optString("mediaTrack", "unknown");
                        entry.width = o.optInt("width", 0);
                        entry.height = o.optInt("height", 0);
                        int qualityId = o.optInt("qualityId", 0);
                        entry.qualityId = qualityId > 0 ? qualityId : null;
                        entry.qualityLabel = o.optString("qualityLabel", "");
                        entry.bandwidth = o.optDouble("bandwidth", 0);
                        entry.size = o.isNull("size") ? null : o.optDouble("size", 0);
                        JSONArray backups = o.optJSONArray("backupUrls");
                        if (backups != null) {
                            for (int j = 0; j < backups.length(); j++) entry.backupUrls.add(backups.optString(j, ""));
                        }
                        entry.frameRate = o.isNull("frameRate") ? null : String.valueOf(o.opt("frameRate"));
                        entry.codecs = o.optString("codecs", "");
                        entry.mimeType = o.optString("mimeType", "");
                        entries.add(entry);
                    }
                }
                store.applyBilibiliDash(entries, msg.optDouble("duration", 0), msg.optString("source", ""));
            } else if ("SAVE_SITES".equals(type)) {
                JSONArray array = msg.optJSONArray("sites");
                List<FavoriteSite> next = new ArrayList<>();
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject o = array.optJSONObject(i);
                        if (o == null) continue;
                        next.add(new FavoriteSite(o.optString("name", ""), o.optString("url", "")));
                    }
                }
                favoriteSites = UserData.normalizeSites(next);
                prefs.saveSites(favoriteSites);
                pushHomeState();
            } else if ("CAST_HISTORY".equals(type)) {
                castHistoryRecord(msg.optString("id", ""));
            } else if ("DELETE_HISTORY".equals(type)) {
                castHistory = UserData.removeRecord(castHistory, msg.optString("id", ""));
                prefs.saveCastHistory(castHistory);
                pushHomeState();
            } else if ("CLEAR_HISTORY".equals(type)) {
                castHistory = new ArrayList<>();
                prefs.saveCastHistory(castHistory);
                pushHomeState();
            } else if ("RENAME_HISTORY".equals(type)) {
                castHistory = UserData.renameCast(castHistory, msg.optString("id", ""), msg.optString("title", ""));
                prefs.saveCastHistory(castHistory);
                pushHomeState();
            } else if ("PAGE_TITLE".equals(type)) {
                String pageUrl = msg.optString("pageUrl", "");
                String title = msg.optString("title", "");
                if (isHttpUrl(pageUrl) && (currentPageUrl.isEmpty() || pageUrl.equals(currentPageUrl))) {
                    currentPageTitle = title;
                }
            } else if ("VIDEO_PLAYING".equals(type)) {
                String pageUrl = msg.optString("pageUrl", "");
                if (!isHttpUrl(pageUrl)) pageUrl = isHttpUrl(currentPageUrl) ? currentPageUrl : "";
                String title = msg.optString("title", "");
                if (title.isEmpty()) title = currentPageTitle;
                String mediaUrl = msg.optString("url", "");
                String kind = mediaUrl.isEmpty() ? "" : (MediaCore.classifyUrl(mediaUrl, "") == null ? "" : MediaCore.classifyUrl(mediaUrl, ""));
                rememberWatch(pageUrl, title, mediaUrl, kind, msg.optDouble("duration", 0));
            } else if ("OPEN_WATCH".equals(type)) {
                WatchRecord record = UserData.findWatch(watchHistory, msg.optString("id", ""));
                if (record != null && isHttpUrl(record.pageUrl)) webView.loadUrl(record.pageUrl);
            } else if ("RENAME_WATCH".equals(type)) {
                watchHistory = UserData.renameWatch(watchHistory, msg.optString("id", ""), msg.optString("title", ""));
                prefs.saveWatchHistory(watchHistory);
                pushHomeState();
            } else if ("DELETE_WATCH".equals(type)) {
                watchHistory = UserData.removeWatch(watchHistory, msg.optString("id", ""));
                prefs.saveWatchHistory(watchHistory);
                pushHomeState();
            } else if ("CLEAR_WATCH".equals(type)) {
                watchHistory = new ArrayList<>();
                prefs.saveWatchHistory(watchHistory);
                pushHomeState();
            }
        } catch (Exception ignored) { /* 忽略格式异常的消息 */ }
    }

    private static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private void onMainFrameUrl(String url) {
        if (url == null || url.isEmpty()) return;
        if (url.equals(currentPageUrl)) return;
        currentPageUrl = url;
        currentPageTitle = "";
        store.setPage(url);
        if (!urlBarFocused) urlInput.setText(isHomeUrl(url) ? "" : url);
        updateNavUi();
        refreshMediaUi();
    }

    private static boolean isHomeUrl(String url) {
        return url != null && url.startsWith(HOME_URL);
    }

    // ---------------------------------------------------------------------
    // 首页数据：常用网站与投屏记录（与 home.html 的 window.MT 交互）
    // ---------------------------------------------------------------------

    private void pushHomeState() {
        if (webView == null || !isHomeUrl(currentPageUrl)) return;
        try {
            JSONObject state = new JSONObject();
            JSONArray sitesJson = new JSONArray();
            for (FavoriteSite site : favoriteSites) {
                JSONObject o = new JSONObject();
                o.put("name", site.name);
                o.put("url", site.url);
                sitesJson.put(o);
            }
            JSONArray historyJson = new JSONArray();
            for (CastRecord record : castHistory) {
                JSONObject o = new JSONObject();
                o.put("id", record.id);
                o.put("title", record.title == null ? "" : record.title);
                o.put("titleEdited", record.titleEdited);
                o.put("url", record.url);
                o.put("audioUrl", record.audioUrl == null ? "" : record.audioUrl);
                o.put("kind", record.kind == null ? "" : record.kind);
                o.put("domain", record.domain == null ? "" : record.domain);
                o.put("duration", record.duration == null ? JSONObject.NULL : record.duration);
                o.put("deviceName", record.deviceName == null ? "" : record.deviceName);
                o.put("castAt", record.castAt);
                historyJson.put(o);
            }
            JSONArray watchJson = new JSONArray();
            for (WatchRecord record : watchHistory) {
                JSONObject o = new JSONObject();
                o.put("id", record.id);
                o.put("title", record.title == null ? "" : record.title);
                o.put("titleEdited", record.titleEdited);
                o.put("pageUrl", record.pageUrl == null ? "" : record.pageUrl);
                o.put("url", record.url == null ? "" : record.url);
                o.put("kind", record.kind == null ? "" : record.kind);
                o.put("domain", record.domain == null ? "" : record.domain);
                o.put("duration", record.duration == null ? JSONObject.NULL : record.duration);
                o.put("watchedAt", record.watchedAt);
                watchJson.put(o);
            }
            state.put("sites", sitesJson);
            state.put("history", historyJson);
            state.put("watch", watchJson);
            DlnaDevice active = castingActive ? castingDevice : findDevice(selectedDeviceId);
            state.put("device", active == null || active.name == null ? "" : active.name);
            String json = state.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
            webView.evaluateJavascript("window.MT && window.MT.setState(" + json + ");", null);
        } catch (Exception ignored) { /* 首页状态推送失败不影响主流程 */ }
    }

    private static String jsQuote(String value) {
        return JSONObject.quote(value == null ? "" : value)
                .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private void notifyCastResult(String id, boolean ok, String message) {
        if (webView == null || !isHomeUrl(currentPageUrl)) return;
        try {
            String js = "window.MT && window.MT.onCastResult(" + jsQuote(id) + ","
                    + (ok ? "true" : "false") + "," + jsQuote(message) + ");";
            webView.evaluateJavascript(js, null);
        } catch (Exception ignored) { /* 首页未就绪时忽略 */ }
    }

    private void onNetworkRequest(String url, Map<String, String> headers) {
        store.rememberHeaders(url, headers);
        store.addCandidate(url, "", "network", headers);
    }

    private void refreshAdBlockUi() {
        if (adBlockSwitch == null || adBlockStatus == null) return;
        if (adBlockSwitch.isChecked() != adBlockEnabled) adBlockSwitch.setChecked(adBlockEnabled);
        int rules = adBlocker == null ? 0 : adBlocker.ruleCount();
        if (adBlockEnabled) {
            adBlockStatus.setText("已拦截 " + adBlockedCount.get() + " 条广告请求 · 规则 " + rules + " 条");
        } else {
            adBlockStatus.setText("广告拦截已关闭 · 规则 " + rules + " 条");
        }
    }

    private void injectJs() {
        if (injectJs == null || injectJs.isEmpty() || webView == null) return;
        webView.evaluateJavascript(injectJs, null);
        // 广告拦截：隐藏页面中的广告占位元素（通用选择器 + 当前站点专用选择器）
        if (adBlockEnabled && adBlocker != null && currentPageUrl != null
                && (currentPageUrl.startsWith("http://") || currentPageUrl.startsWith("https://"))) {
            String script = adBlocker.cosmeticScript(currentPageUrl);
            if (!script.isEmpty()) webView.evaluateJavascript(script, null);
        }
    }

    private static WebResourceResponse blockedResponse() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Cache-Control", "no-store");
        headers.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "utf-8", 200, "OK", headers, new ByteArrayInputStream(new byte[0]));
    }

    private class MtWebViewClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            try {
                Uri uri = request.getUrl();
                String url = uri == null ? "" : uri.toString();
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (request.isForMainFrame() && "GET".equalsIgnoreCase(request.getMethod())) {
                        handler.post(new Runnable() {
                            @Override public void run() { onMainFrameUrl(url); }
                        });
                    }
                    boolean isMedia = MediaCore.classifyUrl(url, "") != null;
                    if (isMedia) {
                        final Map<String, String> headers = DlnaCore.normalizeHeaders(request.getRequestHeaders());
                        handler.post(new Runnable() {
                            @Override public void run() { onNetworkRequest(url, headers); }
                        });
                    }
                    // 广告拦截：主文档与媒体地址永不拦截，其余请求按规则返回空响应
                    if (adBlockEnabled && !request.isForMainFrame() && !isMedia && adBlocker != null
                            && adBlocker.shouldBlock(url, currentPageUrl)) {
                        adBlockedCount.incrementAndGet();
                        handler.post(new Runnable() {
                            @Override public void run() { refreshAdBlockUi(); }
                        });
                        return blockedResponse();
                    }
                }
            } catch (Exception ignored) { /* 拦截失败不影响页面加载 */ }
            return null;
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            progressBar.setVisibility(View.VISIBLE);
            onMainFrameUrl(url);
            injectJs();
            updateNavUi();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            progressBar.setVisibility(View.GONE);
            injectJs();
            updateNavUi();
            if (!urlBarFocused && url != null) urlInput.setText(isHomeUrl(url) ? "" : url);
            if (isHomeUrl(url)) pushHomeState();
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl() == null ? "" : request.getUrl().toString();
            return !(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file:///android_asset/"));
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request.isForMainFrame() && error != null) {
                toast("页面加载失败", String.valueOf(error.getDescription()), true);
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, android.net.http.SslError error) {
            handler.cancel();
            toast("已阻止访问", "网站证书存在错误", true);
        }
    }

    private class MtChromeClient extends WebChromeClient {
        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            enterFullscreen(view, callback);
        }

        @Override
        public void onHideCustomView() {
            // 网页自身退出全屏（播放器退出按钮、视频结束、页面跳转）时 WebView 会回调这里；
            // 此时不再回调 onCustomViewHidden，避免与退出流程互相触发。
            if (fullscreenView == null) return;
            View view = fullscreenView;
            fullscreenView = null;
            fullscreenCallback = null;
            fullscreenContainer.removeView(view);
            fullscreenContainer.setVisibility(View.GONE);
            applyFullscreenWindow(false);
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            super.onReceivedTitle(view, title);
            if (isHttpUrl(currentPageUrl) && title != null && !title.trim().isEmpty()) {
                currentPageTitle = title.trim();
            }
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progressBar.setProgress(newProgress);
            progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, final android.webkit.JsResult result) {
            new AlertDialog.Builder(MainActivity.this).setMessage(message)
                    .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { result.confirm(); }
                    }).setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                        @Override public void onCancel(android.content.DialogInterface dialog) { result.cancel(); }
                    }).show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, final android.webkit.JsResult result) {
            new AlertDialog.Builder(MainActivity.this).setMessage(message)
                    .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { result.confirm(); }
                    })
                    .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { result.cancel(); }
                    })
                    .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                        @Override public void onCancel(android.content.DialogInterface dialog) { result.cancel(); }
                    }).show();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final android.webkit.JsPromptResult result) {
            final EditText input = new EditText(MainActivity.this);
            input.setInputType(InputType.TYPE_CLASS_TEXT);
            input.setText(defaultValue == null ? "" : defaultValue);
            new AlertDialog.Builder(MainActivity.this).setMessage(message).setView(input)
                    .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { result.confirm(input.getText().toString()); }
                    })
                    .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { result.cancel(); }
                    })
                    .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                        @Override public void onCancel(android.content.DialogInterface dialog) { result.cancel(); }
                    }).show();
            return true;
        }
    }

    // ---------------------------------------------------------------------
    // 地址栏与导航
    // ---------------------------------------------------------------------

    private void navigateFromInput() {
        String input = urlInput.getText() == null ? "" : urlInput.getText().toString().trim();
        if (input.isEmpty()) return;
        String target;
        if (input.startsWith("http://") || input.startsWith("https://")) {
            target = input;
        } else if (input.startsWith("file:///android_asset/")) {
            target = input;
        } else if (input.contains(".") && !input.contains(" ")) {
            target = "https://" + input;
        } else {
            try {
                target = "https://www.bing.com/search?q=" + URLEncoder.encode(input, "UTF-8");
            } catch (Exception e) {
                target = "https://www.bing.com/search?q=" + input;
            }
        }
        urlBarFocused = false;
        urlInput.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
        webView.loadUrl(target);
    }

    private void updateNavUi() {
        boolean canBack = webView != null && webView.canGoBack();
        boolean canForward = webView != null && webView.canGoForward();
        btnBack.setAlpha(canBack ? 1f : 0.3f);
        btnForward.setAlpha(canForward ? 1f : 0.3f);
    }

    // ---------------------------------------------------------------------
    // 面板与媒体列表
    // ---------------------------------------------------------------------

    private void openSheet(boolean showDevices) {
        sheetOpen = true;
        sheetScrim.setVisibility(View.VISIBLE);
        showTab(showDevices);
    }

    private void closeSheet() {
        sheetOpen = false;
        sheetScrim.setVisibility(View.GONE);
    }

    private void showTab(boolean showDevices) {
        devicesTab = showDevices;
        panelMedia.setVisibility(showDevices ? View.GONE : View.VISIBLE);
        panelDevices.setVisibility(showDevices ? View.VISIBLE : View.GONE);
        sheetTitle.setText(showDevices ? "投屏设备" : "当前网页媒体");
        tabMedia.setTextColor(showDevices ? COLOR_SECONDARY : COLOR_PRIMARY);
        tabDevices.setTextColor(showDevices ? COLOR_PRIMARY : COLOR_SECONDARY);
        tabMedia.setSelected(!showDevices);
        tabDevices.setSelected(showDevices);
        tabMedia.setTypeface(null, showDevices ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD);
        tabDevices.setTypeface(null, showDevices ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    private void onStoreChanged() {
        refreshMediaUi();
        startEnrichmentForIdleItems();
        scheduleAutoCast();
    }

    private void refreshMediaUi() {
        if (mediaAdapter == null) return;
        boolean enabled = prefs.isDetectionEnabled();
        List<MediaItem> items = enabled ? store.snapshot() : new ArrayList<MediaItem>();
        mediaAdapter.setItems(items);
        if (!enabled) {
            mediaSummary.setText("检测功能已关闭");
            mediaEmpty.setText("打开“自动检测”后，应用会监测 M3U8、MP4、FLV、M4S 和分片流");
            mediaEmpty.setVisibility(View.VISIBLE);
        } else {
            mediaSummary.setText("发现 " + items.size() + " 个媒体资源");
            mediaEmpty.setText("暂未发现媒体流\n请先播放视频，然后重新打开面板");
            mediaEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
        mediaList.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        btnMedia.setText("媒体 (" + items.size() + ")");
        refreshAdBlockUi();
        if (castingActive && castingDevice != null) {
            btnDevices.setText("投屏中: " + castingDevice.name);
        } else {
            DlnaDevice selected = findDevice(selectedDeviceId);
            btnDevices.setText(selected == null ? "设备: 未选择" : "设备: " + selected.name);
        }
    }

    // ---------------------------------------------------------------------
    // 元数据解析（对应 background.js enrich）
    // ---------------------------------------------------------------------

    private void startEnrichmentForIdleItems() {
        for (MediaItem item : store.snapshot()) {
            if (!"idle".equals(item.status)) continue;
            if (!"m3u8".equals(item.kind) && !"mp4".equals(item.kind) && !"flv".equals(item.kind)) continue;
            enrich(item);
        }
    }

    private Map<String, String> buildPlaybackHeaders(MediaItem item) {
        Map<String, String> captured = new LinkedHashMap<>();
        captured.putAll(item.requestHeaders);
        Map<String, String> remembered = store.requestHeadersFor(item.url);
        for (Map.Entry<String, String> entry : remembered.entrySet()) {
            if (!captured.containsKey(entry.getKey())) captured.put(entry.getKey(), entry.getValue());
        }
        if (!captured.containsKey("Cookie")) {
            try {
                String cookie = CookieManager.getInstance().getCookie(item.url);
                if (cookie != null && !cookie.isEmpty()) captured.put("Cookie", cookie);
            } catch (Exception ignored) { /* CookieManager 不可用时忽略 */ }
        }
        Map<String, String> headers = DlnaCore.playbackHeadersForPage(
                currentPageUrl.isEmpty() ? item.pageUrl : currentPageUrl, captured);
        if (!headers.containsKey("User-Agent") && webView != null) {
            headers.put("User-Agent", webView.getSettings().getUserAgentString());
        }
        return headers;
    }

    private void enrich(final MediaItem item) {
        if (!"idle".equals(item.status)) return;
        item.status = "loading";
        item.loadingStartedAt = System.currentTimeMillis();
        final String itemId = item.id;
        final String kind = item.kind;
        final String url = item.url;
        final Map<String, String> headers = buildPlaybackHeaders(item);
        ioPool.execute(new Runnable() {
            @Override public void run() {
                String status = "ready";
                String error = null;
                MediaProbe.M3u8Info m3u8Info = null;
                MediaProbe.Mp4Info mp4Info = null;
                MediaProbe.FlvInfo flvInfo = null;
                try {
                    if ("m3u8".equals(kind)) {
                        m3u8Info = MediaProbe.getM3u8Info(url, DlnaClient.textFetcher(headers));
                    } else if ("mp4".equals(kind)) {
                        mp4Info = MediaProbe.getMp4Duration(url, DlnaClient.rangeFetcher(headers));
                    } else if ("flv".equals(kind)) {
                        flvInfo = MediaProbe.getFlvInfo(url, DlnaClient.limitedFetcher(headers));
                    }
                } catch (Exception e) {
                    status = "error";
                    error = friendlyError(e);
                }
                final String finalStatus = status;
                final String finalError = error;
                final MediaProbe.M3u8Info finalM3u8 = m3u8Info;
                final MediaProbe.Mp4Info finalMp4 = mp4Info;
                final MediaProbe.FlvInfo finalFlv = flvInfo;
                handler.post(new Runnable() {
                    @Override public void run() {
                        applyEnrichment(itemId, finalStatus, finalError, finalM3u8, finalMp4, finalFlv);
                    }
                });
            }
        });
    }

    private static String friendlyError(Exception error) {
        String message = error == null ? "未知错误" : String.valueOf(error.getMessage());
        if (message.startsWith("HTTP 403")) return message + "（可能需要登录或请求头受限）";
        if (message.startsWith("HTTP 404")) return message + "（地址可能已失效）";
        if (error instanceof java.net.SocketTimeoutException) return "元数据读取超时";
        return message;
    }

    private void applyEnrichment(String itemId, String status, String error,
                                 MediaProbe.M3u8Info m3u8Info, MediaProbe.Mp4Info mp4Info, MediaProbe.FlvInfo flvInfo) {
        MediaItem item = store.getById(itemId);
        if (item == null) return;
        item.status = status;
        item.error = error;
        if (m3u8Info != null) {
            item.duration = m3u8Info.duration;
            item.streamType = m3u8Info.streamType;
            Set<String> groups = new LinkedHashSet<>();
            for (String segment : m3u8Info.segments) {
                try { groups.add(MediaCore.streamGroupKey(segment)); } catch (RuntimeException ignored) { /* 非法地址 */ }
            }
            item.hlsChildGroups = new ArrayList<>(groups);
            Set<String> playlists = new LinkedHashSet<>();
            for (String child : m3u8Info.childPlaylists) {
                try { playlists.add(MediaCore.playlistKey(child)); } catch (RuntimeException ignored) { /* 非法地址 */ }
            }
            item.hlsChildPlaylists = new ArrayList<>(playlists);
            store.registerHlsManifestChildren(m3u8Info.segments);
            store.registerHlsChildPlaylists(item, m3u8Info.childPlaylists);
        }
        if (mp4Info != null) {
            item.duration = mp4Info.duration;
            item.bytesRead = mp4Info.bytesRead;
            item.streamType = "vod";
        }
        if (flvInfo != null) {
            item.duration = flvInfo.duration;
            item.bytesRead = flvInfo.bytesRead;
            item.streamType = flvInfo.streamType;
        }
        refreshMediaUi();
    }

    // ---------------------------------------------------------------------
    // 投屏
    // ---------------------------------------------------------------------

    private DlnaDevice findDevice(String deviceId) {
        if (deviceId == null) return null;
        for (DlnaDevice device : devices) if (deviceId.equals(device.id)) return device;
        return null;
    }

    private void performCast(final MediaItem item, final DlnaDevice device, final TextView button) {
        final MediaItem playback = store.pairedPlaybackItem(item);
        if (playback == null) return;
        playback.title = currentPageTitle;
        final Map<String, String> headers = buildPlaybackHeaders(playback);
        if (button != null) {
            button.setEnabled(false);
            button.setText("连接中…");
        }
        autoCastInFlight = true;
        ioPool.execute(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    DlnaClient.cast(device, playback.url, playback.audioUrl, playback.kind, playback.domain, headers);
                } catch (Exception e) {
                    error = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                }
                final String finalError = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        autoCastInFlight = false;
                        if (finalError != null) {
                            if (button != null) {
                                button.setEnabled(true);
                                button.setText("重试");
                            }
                            deviceStatus.setText(finalError);
                            toast("投屏失败", finalError, true);
                            return;
                        }
                        if (button != null) {
                            button.setEnabled(true);
                            button.setText("已投屏");
                        }
                        onCastSuccess(device, playback);
                    }
                });
            }
        });
    }

    private void onCastSuccess(DlnaDevice device, MediaItem playback) {
        connectedIds.add(device.id);
        prefs.saveConnectedDeviceIds(connectedIds);
        if (prefs.isRememberDevice()) {
            selectedDeviceId = device.id;
            prefs.setSelectedDeviceId(device.id);
        }
        autoCastSessionPage = currentPageUrl;
        autoCastSessionMedia = playback.url;
        rememberCast(device, playback);
        rememberWatchForPlayback(playback);
        refreshDeviceUi();
        toast("已发送到设备", "DLNA 播放指令已发送 · " + device.name, false);
        startCastingSession(device, playback);
    }

    /** 记录一次观看（页面地址 + 视频名称）：同一页面只保留最新一条并置顶，手动改过的名称不会被覆盖。 */
    private void rememberWatch(String pageUrl, String title, String url, String kind, Double duration) {
        try {
            if (!isHttpUrl(pageUrl)) return;
            WatchRecord record = new WatchRecord();
            record.pageUrl = pageUrl;
            record.title = title == null ? "" : title;
            record.url = url == null ? "" : url;
            record.kind = kind == null ? "" : kind;
            record.domain = UserData.hostOf(pageUrl);
            record.duration = duration != null && duration > 0 ? duration : null;
            record.watchedAt = System.currentTimeMillis();
            watchHistory = UserData.recordWatch(watchHistory, record);
            prefs.saveWatchHistory(watchHistory);
            pushHomeState();
        } catch (Exception ignored) { /* 记录失败不影响观看 */ }
    }

    private void rememberWatchForPlayback(MediaItem playback) {
        if (playback == null) return;
        String pageUrl = isHttpUrl(currentPageUrl) ? currentPageUrl
                : (playback.pageUrl == null ? "" : playback.pageUrl);
        String title = playback.title != null && !playback.title.trim().isEmpty() ? playback.title : currentPageTitle;
        String kind = playback.kind == null ? "" : playback.kind;
        if (kind.isEmpty() && playback.url != null) {
            String detected = MediaCore.classifyUrl(playback.url, "");
            if (detected != null) kind = detected;
        }
        rememberWatch(pageUrl, title, playback.url, kind, playback.duration);
    }

    /** 投屏成功后写入首页“投屏记录”（同一媒体地址只保留最新一条并置顶）。 */
    private void rememberCast(DlnaDevice device, MediaItem playback) {
        try {
            CastRecord record = new CastRecord();
            record.title = playback.title != null && !playback.title.trim().isEmpty() ? playback.title : currentPageTitle;
            record.titleEdited = false;
            record.url = playback.url == null ? "" : playback.url;
            record.audioUrl = playback.audioUrl == null ? "" : playback.audioUrl;
            record.kind = playback.kind == null ? "" : playback.kind;
            record.domain = playback.domain == null || playback.domain.isEmpty()
                    ? UserData.hostOf(playback.url) : playback.domain;
            boolean httpPage = currentPageUrl != null
                    && (currentPageUrl.startsWith("http://") || currentPageUrl.startsWith("https://"));
            record.pageUrl = httpPage ? currentPageUrl : (playback.pageUrl == null ? "" : playback.pageUrl);
            record.duration = playback.duration;
            record.deviceName = device.name == null ? "" : device.name;
            record.castAt = System.currentTimeMillis();
            record.headers = buildPlaybackHeaders(playback);
            castHistory = UserData.recordCast(castHistory, record);
            prefs.saveCastHistory(castHistory);
            pushHomeState();
        } catch (Exception ignored) { /* 记录失败不影响投屏 */ }
    }

    /** 首页“一键投屏”：按保存的地址、类型与请求头直接投到当前选择的设备。 */
    private void castHistoryRecord(final String id) {
        final CastRecord record = UserData.findRecord(castHistory, id);
        if (record == null) {
            notifyCastResult(id, false, "投屏记录不存在");
            return;
        }
        final DlnaDevice device = findDevice(selectedDeviceId);
        if (device == null) {
            openSheet(true);
            deviceStatus.setText("请先选择一个 DLNA 设备");
            toast("请先选择设备", "请先选择一个 DLNA 设备", true);
            notifyCastResult(id, false, "请先选择设备");
            return;
        }
        final Map<String, String> headers = buildHistoryHeaders(record);
        autoCastInFlight = true;
        ioPool.execute(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    DlnaClient.cast(device, record.url, record.audioUrl, record.kind, record.domain, headers);
                } catch (Exception e) {
                    error = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                }
                final String finalError = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        autoCastInFlight = false;
                        if (finalError != null) {
                            deviceStatus.setText(finalError);
                            toast("投屏失败", finalError, true);
                            notifyCastResult(id, false, finalError);
                            return;
                        }
                        MediaItem playback = new MediaItem();
                        playback.title = record.title == null ? "" : record.title;
                        playback.url = record.url;
                        playback.audioUrl = record.audioUrl;
                        playback.kind = record.kind;
                        playback.domain = record.domain;
                        playback.pageUrl = record.pageUrl;
                        playback.duration = record.duration;
                        playback.status = "ready";
                        playback.requestHeaders = headers;
                        onCastSuccess(device, playback);
                        notifyCastResult(id, true, "");
                    }
                });
            }
        });
    }

    /** 复用记录中的请求头（Referer / Origin / UA 等），Cookie 用当前登录态刷新。 */
    private Map<String, String> buildHistoryHeaders(CastRecord record) {
        Map<String, String> captured = new LinkedHashMap<>();
        if (record.headers != null) captured.putAll(DlnaCore.normalizeHeaders(record.headers));
        try {
            String cookie = CookieManager.getInstance().getCookie(record.url);
            if (cookie != null && !cookie.isEmpty()) captured.put("Cookie", cookie);
        } catch (Exception ignored) { /* CookieManager 不可用时沿用记录中的 Cookie */ }
        Map<String, String> headers = DlnaCore.playbackHeadersForPage(record.pageUrl, captured);
        if (!headers.containsKey("User-Agent") && webView != null) {
            headers.put("User-Agent", webView.getSettings().getUserAgentString());
        }
        return headers;
    }

    private void startCastingSession(DlnaDevice device, MediaItem playback) {
        castingActive = true;
        castingDevice = device;
        castingMediaUrl = playback.url;
        castingDuration = playback.duration;
        positionFailures = 0;
        lastSeekAt = 0;
        castBar.setVisibility(View.VISIBLE);
        castSeek.setMax(1000);
        castSeek.setProgress(0);
        castInfo.setText("正在连接 " + device.name + " …");
        btnDevices.setText("投屏中: " + device.name);
        pushHomeState();
        handler.removeCallbacks(positionPoller);
        handler.postDelayed(positionPoller, 1500);
    }

    private final Runnable positionPoller = new Runnable() {
        @Override public void run() {
            if (!castingActive || castingDevice == null) return;
            final DlnaDevice device = castingDevice;
            ioPool.execute(new Runnable() {
                @Override public void run() {
                    double[] position = null;
                    String error = null;
                    try {
                        position = DlnaClient.position(device);
                    } catch (Exception e) {
                        error = e.getMessage();
                    }
                    final double[] finalPosition = position;
                    final String finalError = error;
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (!castingActive || castingDevice != device) return;
                            if (finalPosition == null) {
                                positionFailures++;
                                if (positionFailures >= 3) {
                                    castingActive = false;
                                    castInfo.setText("设备无响应，已停止同步" + (finalError == null ? "" : "：" + finalError));
                                    toast("投屏同步中断", "设备未响应进度查询", true);
                                    return;
                                }
                            } else {
                                positionFailures = 0;
                                double pos = Math.max(0, finalPosition[0]);
                                double duration = finalPosition[1] > 0 ? finalPosition[1] : (castingDuration == null ? 0 : castingDuration);
                                if (duration > 0) {
                                    castingDuration = duration;
                                    if (!userDraggingSeek && System.currentTimeMillis() - lastSeekAt > 2500) {
                                        castSeek.setProgress((int) Math.min(1000, Math.max(0, Math.round(pos / duration * 1000))));
                                    }
                                    castInfo.setText(device.name + " · " + MediaCore.formatDuration(pos) + " / " + MediaCore.formatDuration(duration));
                                } else {
                                    castInfo.setText(device.name + " · " + MediaCore.formatDuration(pos));
                                }
                            }
                            handler.postDelayed(positionPoller, 4000);
                        }
                    });
                }
            });
        }
    };

    private void seekCasting(final double seconds) {
        if (castingDevice == null) return;
        final DlnaDevice device = castingDevice;
        lastSeekAt = System.currentTimeMillis();
        ioPool.execute(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    DlnaClient.seek(device, seconds);
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String finalError = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (finalError == null) toast("已跳转", MediaCore.formatDuration(seconds), false);
                        else toast("快进失败", finalError, true);
                    }
                });
            }
        });
    }

    private void stopCasting(boolean sendStop) {
        final DlnaDevice device = castingDevice;
        castingActive = false;
        castingDevice = null;
        castingMediaUrl = "";
        castingDuration = null;
        autoCastSessionPage = "";
        autoCastSessionMedia = "";
        handler.removeCallbacks(positionPoller);
        castBar.setVisibility(View.GONE);
        refreshDeviceUi();
        if (sendStop && device != null) {
            ioPool.execute(new Runnable() {
                @Override public void run() {
                    try { DlnaClient.stop(device); } catch (Exception ignored) { /* 设备可能已停止 */ }
                }
            });
            toast("已停止投屏", device.name, false);
        }
    }

    private final Runnable autoCastRunnable = new Runnable() {
        @Override public void run() {
            if (!prefs.isAutoCastNext() || autoCastInFlight) return;
            DlnaDevice device = findDevice(selectedDeviceId);
            if (device == null) return;
            MediaItem latest = null;
            for (MediaItem item : store.snapshot()) {
                if ("m3u8".equals(item.kind) || "mp4".equals(item.kind) || "flv".equals(item.kind) || "youtube".equals(item.kind)) {
                    latest = item;
                    break;
                }
            }
            if (latest == null) return;
            if (latest.pageUrl != null && !latest.pageUrl.isEmpty() && !latest.pageUrl.equals(currentPageUrl)) return;
            if (castingActive && latest.url.equals(castingMediaUrl)) return;
            if (currentPageUrl.equals(autoCastSessionPage) && latest.url.equals(autoCastSessionMedia)) return;
            performCast(latest, device, null);
        }
    };

    private void scheduleAutoCast() {
        if (!prefs.isAutoCastNext() || selectedDeviceId == null) return;
        handler.removeCallbacks(autoCastRunnable);
        handler.postDelayed(autoCastRunnable, 800);
    }

    // ---------------------------------------------------------------------
    // 设备搜索 / 手动添加 / 管理
    // ---------------------------------------------------------------------

    private void refreshDeviceUi() {
        if (selectedDeviceId != null && findDevice(selectedDeviceId) == null) selectedDeviceId = null;
        deviceAdapter.setState(devices, selectedDeviceId, connectedIds);
        deviceEmpty.setVisibility(devices.isEmpty() ? View.VISIBLE : View.GONE);
        deviceList.setVisibility(devices.isEmpty() ? View.GONE : View.VISIBLE);
        rememberDevice.setChecked(prefs.isRememberDevice());
        autoCastNext.setChecked(prefs.isAutoCastNext());
        if (castingActive && castingDevice != null) {
            btnDevices.setText("投屏中: " + castingDevice.name);
        } else {
            DlnaDevice selected = findDevice(selectedDeviceId);
            btnDevices.setText(selected == null ? "设备: 未选择" : "设备: " + selected.name);
        }
        pushHomeState();
    }

    private void refreshDevices() {
        btnRefresh.setEnabled(false);
        btnRefresh.setText("搜索中…");
        deviceStatus.setText("正在搜索局域网设备…");
        final StringBuilder logs = new StringBuilder();
        logs.append('[').append(android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis())).append("] 开始 SSDP 搜索\n");
        logText.setText(logs.toString());
        ioPool.execute(new Runnable() {
            @Override public void run() {
                List<DlnaDevice> found = new ArrayList<>();
                String error = null;
                try {
                    found = DlnaClient.discover(new DlnaClient.LogSink() {
                        @Override public void log(String line) {
                            synchronized (logs) { logs.append(line).append('\n'); }
                        }
                    });
                } catch (Exception e) {
                    error = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                }
                final List<DlnaDevice> finalFound = found;
                final String finalError = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        btnRefresh.setEnabled(true);
                        btnRefresh.setText("刷新搜索");
                        String logString;
                        synchronized (logs) { logString = logs.toString(); }
                        logText.setText(logString);
                        if (finalError != null) {
                            deviceStatus.setText("搜索失败：" + finalError);
                            toast("搜索失败", finalError, true);
                            return;
                        }
                        LinkedHashMap<String, DlnaDevice> merged = new LinkedHashMap<>();
                        for (DlnaDevice device : devices) merged.put(device.id, device);
                        for (DlnaDevice device : finalFound) {
                            DlnaDevice old = merged.get(device.id);
                            if (old != null && old.manual) device.manual = true;
                            merged.put(device.id, device);
                        }
                        devices = new ArrayList<>(merged.values());
                        prefs.saveDevices(devices);
                        refreshDeviceUi();
                        deviceStatus.setText("搜索完成 · " + devices.size() + " 个设备");
                        boolean none = finalFound.isEmpty();
                        toast("搜索完成", none ? "未发现可用设备，请确认设备位于同一局域网（也可手动添加）" : "发现 " + finalFound.size() + " 个可用的 DLNA 设备", none);
                    }
                });
            }
        });
    }

    private void addManualDevice() {
        final String name = deviceName.getText() == null ? "" : deviceName.getText().toString().trim();
        final String address = deviceUrl.getText() == null ? "" : deviceUrl.getText().toString().trim();
        if (address.isEmpty()) {
            toast("无法添加", "请输入设备描述地址或 AVTransport Control URL", true);
            return;
        }
        btnAddDevice.setEnabled(false);
        btnAddDevice.setText("解析中…");
        deviceStatus.setText("正在解析设备描述…");
        ioPool.execute(new Runnable() {
            @Override public void run() {
                DlnaDevice resolved = null;
                String error = null;
                try {
                    resolved = DlnaClient.resolveManualDevice(name, address);
                } catch (Exception e) {
                    error = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                }
                final DlnaDevice finalDevice = resolved;
                final String finalError = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        btnAddDevice.setEnabled(true);
                        btnAddDevice.setText("添加");
                        if (finalError != null || finalDevice == null) {
                            deviceStatus.setText(finalError == null ? "添加失败" : finalError);
                            toast("添加失败", finalError == null ? "设备地址无效" : finalError, true);
                            return;
                        }
                        List<DlnaDevice> next = new ArrayList<>();
                        for (DlnaDevice device : devices) {
                            if (device.id.equals(finalDevice.id) || device.controlURL.equals(finalDevice.controlURL)) continue;
                            next.add(device);
                        }
                        next.add(finalDevice);
                        devices = next;
                        prefs.saveDevices(devices);
                        refreshDeviceUi();
                        manualForm.setVisibility(View.GONE);
                        btnToggleManual.setText("手动添加设备 ▾");
                        deviceName.setText("");
                        deviceUrl.setText("");
                        deviceStatus.setText("已添加 · " + finalDevice.name);
                        toast("设备已添加", finalDevice.controlURL, false);
                    }
                });
            }
        });
    }

    private void toast(String title, String message, boolean warning) {
        String text = message == null || message.isEmpty() ? title : title + "：" + message;
        Toast.makeText(this, text, warning ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }
}
