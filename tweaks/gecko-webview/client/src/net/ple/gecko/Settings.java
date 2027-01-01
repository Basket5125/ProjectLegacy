package net.ple.gecko;

import android.os.Bundle;
import android.webkit.WebSettings;

/**
 * The app's settings of one WebView. Kept as set and read back the same; those that Gecko knows go to the engine.
 * The methods without {@code @Override} are hidden or gone in newer versions of Android, but old apps call them.
 */
@SuppressWarnings("deprecation")
final class Settings extends WebSettings {
    private final GeckoProvider page;
    private String userAgent;
    private boolean supportZoom = true;
    private boolean mediaPlaybackRequiresUserGesture = true;
    private boolean builtInZoomControls;
    private boolean displayZoomControls = true;
    private boolean allowFileAccess = true;
    private boolean allowContentAccess = true;
    private boolean loadWithOverviewMode;
    private boolean enableSmoothTransition;
    private boolean saveFormData = true;
    private boolean savePassword;
    private int textZoom = 100;
    private ZoomDensity defaultZoom = ZoomDensity.MEDIUM;
    private boolean lightTouchEnabled;
    private boolean useWideViewPort;
    private boolean supportMultipleWindows;
    private LayoutAlgorithm layoutAlgorithm = LayoutAlgorithm.NARROW_COLUMNS;
    private String standardFontFamily = "sans-serif";
    private String fixedFontFamily = "monospace";
    private String sansSerifFontFamily = "sans-serif";
    private String serifFontFamily = "serif";
    private String cursiveFontFamily = "cursive";
    private String fantasyFontFamily = "fantasy";
    private int minimumFontSize = 8;
    private int minimumLogicalFontSize = 8;
    private int defaultFontSize = 16;
    private int defaultFixedFontSize = 13;
    private boolean loadsImagesAutomatically = true;
    private boolean blockNetworkImage;
    private boolean blockNetworkLoads;
    private boolean javaScriptEnabled;
    private boolean allowUniversalAccessFromFileURLs;
    private boolean allowFileAccessFromFileURLs;
    private PluginState pluginState = PluginState.OFF;
    private String databasePath = "";
    private String geolocationDatabasePath;
    private boolean databaseEnabled;
    private boolean domStorageEnabled;
    private boolean geolocationEnabled;
    private boolean javaScriptCanOpenWindowsAutomatically;
    private String defaultTextEncodingName = "Latin-1";
    private boolean needInitialFocus;
    private RenderPriority renderPriority;
    private int cacheMode = LOAD_DEFAULT;
    private int mixedContentMode;
    private boolean offscreenPreRaster;
    private boolean safeBrowsingEnabled;
    private int disabledActionModeMenuItems;
    private boolean navDump;
    private boolean useWebViewBackgroundForOverscrollBackground;
    private boolean useDoubleTree;
    private int oldUserAgent;
    private boolean pluginsEnabled;
    private String pluginsPath = "";
    private boolean appCacheEnabled;
    private String appCachePath;
    private long appCacheMaxSize;

    Settings(GeckoProvider page) {
        this.page = page;
    }

    /** What Gecko sends by itself. */
    static String defaultUserAgent() {
        return "Mozilla/5.0 (Android 10; Mobile; rv:162.0) Gecko/162.0 Firefox/162.0";
    }

    /** For the engine. The user agent only when the app has its own. */
    void write(Bundle b) {
        b.putString("userAgent", userAgent);
        b.putBoolean("javaScript", javaScriptEnabled);
        b.putInt("textZoom", textZoom);
        b.putBoolean("wide", useWideViewPort);
        b.putBoolean("gesture", mediaPlaybackRequiresUserGesture);
        b.putBoolean("noImages", blockNetworkImage || !loadsImagesAutomatically);
        b.putBoolean("windows", supportMultipleWindows);
        b.putBoolean("popups", javaScriptCanOpenWindowsAutomatically);
        b.putBoolean("geo", geolocationEnabled);
        b.putBoolean("zoom", builtInZoomControls && supportZoom);
        b.putInt("cache", cacheMode);
    }

    @Override
    public void setUserAgentString(String value) {
        userAgent = value == null || value.length() == 0 ? null : value;
        page.sendSettings();
    }

    @Override
    public String getUserAgentString() {
        return userAgent == null ? defaultUserAgent() : userAgent;
    }

    @Override
    public void setSupportZoom(boolean value) {
        supportZoom = value;
        page.sendSettings();
    }

    @Override
    public boolean supportZoom() {
        return supportZoom;
    }

    @Override
    public void setMediaPlaybackRequiresUserGesture(boolean value) {
        mediaPlaybackRequiresUserGesture = value;
        page.sendSettings();
    }

    @Override
    public boolean getMediaPlaybackRequiresUserGesture() {
        return mediaPlaybackRequiresUserGesture;
    }

    @Override
    public void setBuiltInZoomControls(boolean value) {
        builtInZoomControls = value;
        page.sendSettings();
    }

    @Override
    public boolean getBuiltInZoomControls() {
        return builtInZoomControls;
    }

    @Override
    public void setDisplayZoomControls(boolean value) {
        displayZoomControls = value;
    }

    @Override
    public boolean getDisplayZoomControls() {
        return displayZoomControls;
    }

    @Override
    public void setAllowFileAccess(boolean value) {
        allowFileAccess = value;
    }

    @Override
    public boolean getAllowFileAccess() {
        return allowFileAccess;
    }

    @Override
    public void setAllowContentAccess(boolean value) {
        allowContentAccess = value;
    }

    @Override
    public boolean getAllowContentAccess() {
        return allowContentAccess;
    }

    @Override
    public void setLoadWithOverviewMode(boolean value) {
        loadWithOverviewMode = value;
    }

    @Override
    public boolean getLoadWithOverviewMode() {
        return loadWithOverviewMode;
    }

    @Override
    public void setEnableSmoothTransition(boolean value) {
        enableSmoothTransition = value;
    }

    @Override
    public boolean enableSmoothTransition() {
        return enableSmoothTransition;
    }

    @Override
    public void setSaveFormData(boolean value) {
        saveFormData = value;
    }

    @Override
    public boolean getSaveFormData() {
        return saveFormData;
    }

    @Override
    public void setSavePassword(boolean value) {
        savePassword = value;
    }

    @Override
    public boolean getSavePassword() {
        return savePassword;
    }

    @Override
    public void setTextZoom(int value) {
        textZoom = value;
        page.sendSettings();
    }

    @Override
    public int getTextZoom() {
        return textZoom;
    }

    @Override
    public void setDefaultZoom(ZoomDensity value) {
        defaultZoom = value;
    }

    @Override
    public ZoomDensity getDefaultZoom() {
        return defaultZoom;
    }

    @Override
    public void setLightTouchEnabled(boolean value) {
        lightTouchEnabled = value;
    }

    @Override
    public boolean getLightTouchEnabled() {
        return lightTouchEnabled;
    }

    @Override
    public void setUseWideViewPort(boolean value) {
        useWideViewPort = value;
        page.sendSettings();
    }

    @Override
    public boolean getUseWideViewPort() {
        return useWideViewPort;
    }

    @Override
    public void setSupportMultipleWindows(boolean value) {
        supportMultipleWindows = value;
        page.sendSettings();
    }

    @Override
    public boolean supportMultipleWindows() {
        return supportMultipleWindows;
    }

    @Override
    public void setLayoutAlgorithm(LayoutAlgorithm value) {
        layoutAlgorithm = value;
    }

    @Override
    public LayoutAlgorithm getLayoutAlgorithm() {
        return layoutAlgorithm;
    }

    @Override
    public void setStandardFontFamily(String value) {
        standardFontFamily = value;
    }

    @Override
    public String getStandardFontFamily() {
        return standardFontFamily;
    }

    @Override
    public void setFixedFontFamily(String value) {
        fixedFontFamily = value;
    }

    @Override
    public String getFixedFontFamily() {
        return fixedFontFamily;
    }

    @Override
    public void setSansSerifFontFamily(String value) {
        sansSerifFontFamily = value;
    }

    @Override
    public String getSansSerifFontFamily() {
        return sansSerifFontFamily;
    }

    @Override
    public void setSerifFontFamily(String value) {
        serifFontFamily = value;
    }

    @Override
    public String getSerifFontFamily() {
        return serifFontFamily;
    }

    @Override
    public void setCursiveFontFamily(String value) {
        cursiveFontFamily = value;
    }

    @Override
    public String getCursiveFontFamily() {
        return cursiveFontFamily;
    }

    @Override
    public void setFantasyFontFamily(String value) {
        fantasyFontFamily = value;
    }

    @Override
    public String getFantasyFontFamily() {
        return fantasyFontFamily;
    }

    @Override
    public void setMinimumFontSize(int value) {
        minimumFontSize = value;
    }

    @Override
    public int getMinimumFontSize() {
        return minimumFontSize;
    }

    @Override
    public void setMinimumLogicalFontSize(int value) {
        minimumLogicalFontSize = value;
    }

    @Override
    public int getMinimumLogicalFontSize() {
        return minimumLogicalFontSize;
    }

    @Override
    public void setDefaultFontSize(int value) {
        defaultFontSize = value;
    }

    @Override
    public int getDefaultFontSize() {
        return defaultFontSize;
    }

    @Override
    public void setDefaultFixedFontSize(int value) {
        defaultFixedFontSize = value;
    }

    @Override
    public int getDefaultFixedFontSize() {
        return defaultFixedFontSize;
    }

    @Override
    public void setLoadsImagesAutomatically(boolean value) {
        loadsImagesAutomatically = value;
        page.sendSettings();
    }

    @Override
    public boolean getLoadsImagesAutomatically() {
        return loadsImagesAutomatically;
    }

    @Override
    public void setBlockNetworkImage(boolean value) {
        blockNetworkImage = value;
        page.sendSettings();
    }

    @Override
    public boolean getBlockNetworkImage() {
        return blockNetworkImage;
    }

    @Override
    public void setBlockNetworkLoads(boolean value) {
        blockNetworkLoads = value;
    }

    @Override
    public boolean getBlockNetworkLoads() {
        return blockNetworkLoads;
    }

    @Override
    public void setJavaScriptEnabled(boolean value) {
        javaScriptEnabled = value;
        page.sendSettings();
    }

    @Override
    public boolean getJavaScriptEnabled() {
        return javaScriptEnabled;
    }

    @Override
    public void setAllowUniversalAccessFromFileURLs(boolean value) {
        allowUniversalAccessFromFileURLs = value;
    }

    @Override
    public boolean getAllowUniversalAccessFromFileURLs() {
        return allowUniversalAccessFromFileURLs;
    }

    @Override
    public void setAllowFileAccessFromFileURLs(boolean value) {
        allowFileAccessFromFileURLs = value;
    }

    @Override
    public boolean getAllowFileAccessFromFileURLs() {
        return allowFileAccessFromFileURLs;
    }

    @Override
    public void setPluginState(PluginState value) {
        pluginState = value;
    }

    @Override
    public PluginState getPluginState() {
        return pluginState;
    }

    @Override
    public void setDatabasePath(String value) {
        databasePath = value;
    }

    @Override
    public String getDatabasePath() {
        return databasePath;
    }

    @Override
    public void setGeolocationDatabasePath(String value) {
        geolocationDatabasePath = value;
    }

    @Override
    public void setDatabaseEnabled(boolean value) {
        databaseEnabled = value;
    }

    @Override
    public boolean getDatabaseEnabled() {
        return databaseEnabled;
    }

    @Override
    public void setDomStorageEnabled(boolean value) {
        domStorageEnabled = value;
    }

    @Override
    public boolean getDomStorageEnabled() {
        return domStorageEnabled;
    }

    @Override
    public void setGeolocationEnabled(boolean value) {
        geolocationEnabled = value;
        page.sendSettings();
    }

    @Override
    public void setJavaScriptCanOpenWindowsAutomatically(boolean value) {
        javaScriptCanOpenWindowsAutomatically = value;
        page.sendSettings();
    }

    @Override
    public boolean getJavaScriptCanOpenWindowsAutomatically() {
        return javaScriptCanOpenWindowsAutomatically;
    }

    @Override
    public void setDefaultTextEncodingName(String value) {
        defaultTextEncodingName = value;
    }

    @Override
    public String getDefaultTextEncodingName() {
        return defaultTextEncodingName;
    }

    @Override
    public void setNeedInitialFocus(boolean value) {
        needInitialFocus = value;
    }

    @Override
    public void setRenderPriority(RenderPriority value) {
        renderPriority = value;
    }

    @Override
    public void setCacheMode(int value) {
        cacheMode = value;
        page.sendSettings();
    }

    @Override
    public int getCacheMode() {
        return cacheMode;
    }

    @Override
    public void setMixedContentMode(int value) {
        mixedContentMode = value;
    }

    @Override
    public int getMixedContentMode() {
        return mixedContentMode;
    }

    @Override
    public void setOffscreenPreRaster(boolean value) {
        offscreenPreRaster = value;
    }

    @Override
    public boolean getOffscreenPreRaster() {
        return offscreenPreRaster;
    }

    @Override
    public void setSafeBrowsingEnabled(boolean value) {
        safeBrowsingEnabled = value;
    }

    @Override
    public boolean getSafeBrowsingEnabled() {
        return safeBrowsingEnabled;
    }

    @Override
    public void setDisabledActionModeMenuItems(int value) {
        disabledActionModeMenuItems = value;
    }

    @Override
    public int getDisabledActionModeMenuItems() {
        return disabledActionModeMenuItems;
    }

    public void setNavDump(boolean value) {
        navDump = value;
    }

    public boolean getNavDump() {
        return navDump;
    }

    public void setUseWebViewBackgroundForOverscrollBackground(boolean value) {
        useWebViewBackgroundForOverscrollBackground = value;
    }

    public boolean getUseWebViewBackgroundForOverscrollBackground() {
        return useWebViewBackgroundForOverscrollBackground;
    }

    public void setUseDoubleTree(boolean value) {
        useDoubleTree = value;
    }

    public boolean getUseDoubleTree() {
        return useDoubleTree;
    }

    public void setUserAgent(int value) {
        oldUserAgent = value;
    }

    public int getUserAgent() {
        return oldUserAgent;
    }

    public void setPluginsEnabled(boolean value) {
        pluginsEnabled = value;
    }

    public boolean getPluginsEnabled() {
        return pluginsEnabled;
    }

    public void setPluginsPath(String value) {
        pluginsPath = value;
    }

    public String getPluginsPath() {
        return pluginsPath;
    }

    public void setAppCacheEnabled(boolean value) {
        appCacheEnabled = value;
    }

    public void setAppCachePath(String value) {
        appCachePath = value;
    }

    public void setAppCacheMaxSize(long value) {
        appCacheMaxSize = value;
    }
}
