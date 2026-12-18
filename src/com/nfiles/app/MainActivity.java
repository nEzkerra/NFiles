package com.nfiles.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.nfiles.app.FileModels.FileItem;
import com.nfiles.app.FileModels.StorageReport;
import com.nfiles.app.FileModels.VolumeInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 100% Native Android Activity for NFiles.
 * Coordinates the main file explorer, storage breakdown, navigation/selection/clipboard state,
 * and delegates overlay UIs to focused controller classes while staying locked at up to 120 Hz.
 */
public class MainActivity extends Activity {

    private static final int REQ_LEGACY_STORAGE = 1001;
    private static final int MAX_SCROLL_ANCHORS = 64;
    private static final int MAX_PEEK_SNAPSHOTS = 6;
    static final String EXTRA_OPEN_FOLDER_PATH = "com.nfiles.app.OPEN_FOLDER";

    private static final class ScrollAnchor {
        final int index;
        final int topPx;
        final String viewMode;

        ScrollAnchor(int index, int topPx, String viewMode) {
            this.index = index;
            this.topPx = topPx;
            this.viewMode = viewMode;
        }
    }

    private static final class PeekSnapshot {
        final Bitmap bitmap;
        final String styleSig;

        PeekSnapshot(Bitmap bitmap, String styleSig) {
            this.bitmap = bitmap;
            this.styleSig = styleSig;
        }
    }

    private static final class DynamicCornerOutlineProvider extends ViewOutlineProvider {
        private float radiusPx = 0f;

        boolean setRadiusPx(float newRadius) {
            float clamped = Math.max(0f, newRadius);
            if (Math.abs(clamped - radiusPx) < 0.5f) return false;
            radiusPx = clamped;
            return true;
        }

        void reset() {
            radiusPx = 0f;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setRoundRect(0, 0, w, h, radiusPx);
        }
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private AppStrings strings;
    private FileRepository repo;
    private ThumbnailLoader thumbLoader;
    private ThemePalette theme;
    private ThemePalette.Prefs prefs;

    // Modular UI Controllers
    private PdfViewerController pdfCtrl;
    private GalleryOverlayController galleryCtrl;
    private TextEditorController textEditorCtrl;
    private QuickPeekController quickPeekCtrl;
    private TransferOverlayController transferCtrl;
    private SettingsController settingsCtrl;
    private QuickPanelsController quickPanels;
    private FabAndModalsController fabModalsCtrl;
    private UpdateController updateCtrl;

    // Insets (px)
    private int safeTopPx;
    private int safeBottomPx;
    private int safeLeftPx;
    private int safeRightPx;
    private int imeBottomPx;

    // App State
    private boolean hasPerm = false;
    private boolean systemDark = false;
    private String themeMode = "system";
    private String accentKey = "red";
    private String titleFont = "serif";
    private String bgMode = "matte";
    private String viewMode = "list";
    private String sortBy = "name";
    private String sortDir = "asc";
    private boolean showHidden = false;
    private String langMode = "system";
    private Set<String> favoritePaths = new HashSet<>();

    private List<VolumeInfo> volumes = new ArrayList<>();
    private VolumeInfo activeVolume;
    private String currentPath = "";
    private String activeCategory = null;
    private List<FileItem> currentItems = new ArrayList<>();
    private List<FileItem> lastSortedItems = new ArrayList<>();
    private boolean listingLoading = false;
    private String listingLoadingLabel = "";
    private String highlightPath = null;
    private String pendingRevealPath = null;
    private String pendingShortcutFolderPath = null;
    private Runnable clearHighlightRunnable;

    // Bounded LRU Scroll Position Memory keyed by directory path
    private final LinkedHashMap<String, ScrollAnchor> scrollAnchors =
            new LinkedHashMap<String, ScrollAnchor>(32, 0.75f, true) {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ScrollAnchor> eldest) {
                    return size() > MAX_SCROLL_ANCHORS;
                }
            };
    private boolean pendingRestoreScroll = false;

    // Bounded LRU Parent-Folder Snapshots for real 120 Hz Predictive Back reveal
    private final LinkedHashMap<String, PeekSnapshot> folderPeekSnapshots =
            new LinkedHashMap<String, PeekSnapshot>(8, 0.75f, true) {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PeekSnapshot> eldest) {
                    return size() > MAX_PEEK_SNAPSHOTS;
                }
            };
    private String lastAppliedPeekStyleSig = "";

    // Predictive Back state (API 33+ / 34+ isolated from API < 33 ART verification)
    private Object backInvokedCallback;
    private boolean backCallbackRegistered = false;
    private View backAnimTarget;
    private View backRevealUnderlay;
    private final DynamicCornerOutlineProvider backOutlineProvider = new DynamicCornerOutlineProvider();
    private boolean backSwipeFromLeft = true;
    private float backStartTouchY = 0f;
    private int predictiveCommitToken = 0;
    private boolean predictiveExitAnimRunning = false;
    private boolean predictiveAwaitingReveal = false;
    private boolean predictiveHasPeek = false;
    private List<FileItem> predictivePendingItems;
    private boolean predictivePendingResetScroll = false;
    private Runnable predictiveFailsafeRunnable;

    private boolean selectMode = false;
    private final Set<String> selectedPaths = new HashSet<>();

    // Real destination Copy/Move Clipboard Mode
    private String clipboardMode = null; // null, "copy", or "move"
    private final List<String> clipboardPaths = new ArrayList<>();

    private boolean storageOpen = false;
    private boolean modalOpen = false;
    private boolean suppressSearchEvent = false;
    private Runnable pendingSearchRunnable;
    private Runnable pendingToastHide;

    // Storage breakdown state
    private boolean storageLoading = false;
    private StorageReport storageReport = new StorageReport(0, 0L, null);
    private int activePieIndex = 0;

    // Root & Main Explorer Views
    private FrameLayout rootContainer;
    private FrameLayout mainStage;
    private LinearLayout topBar;
    private ImageView backBtn;
    private ImageView favBtn;
    private LinearLayout searchPill;
    private ImageView searchIconIv;
    private EditText searchInput;
    private ImageView clearSearchBtn;
    private ImageView qsBtn;
    private ImageView qsUpdateBadge;
    private FrameLayout explorerViewport;
    private ImageView backPeekIv;
    private View backPeekScrim;
    private FrameLayout explorerListContainer;
    private ListView explorerList;
    private ExplorerAdapter explorerAdapter;

    // Selection Action Bar
    private LinearLayout selectionBar;
    private TextView selectionCountTv;
    private TextView selectionToggleAllBtn;
    private TextView selectionCancelBtn;
    private LinearLayout selectionActionsRow;

    // Storage Breakdown Sub-Screen
    private FrameLayout storageScreen;
    private ListView storageList;
    private StorageAdapter storageAdapter;

    // Bottom Sheet Modal Container
    private FrameLayout modalOverlay;
    private LinearLayout modalCard;

    // Permission Onboarding Screen
    private FrameLayout permissionScreen;
    private LinearLayout permCard;
    private FrameLayout permIconCircle;
    private ImageView permIconIv;
    private View permAccentDot;
    private TextView permTitleTv;
    private TextView permDescTv;
    private TextView permBadgeTv;
    private TextView permActionBtn;

    // Toast
    private TextView toastTv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        strings = new AppStrings();
        prefs = new ThemePalette.Prefs(this);
        theme = new ThemePalette();

        safeTopPx = dp(32);
        safeBottomPx = dp(16);

        setupEdgeToEdgeAndHighRefreshRate();
        loadPrefs();
        repo = new FileRepository(this, strings);
        thumbLoader = new ThumbnailLoader();
        systemDark = isSystemDarkNow();
        resolveTheme();

        initControllers();
        buildUi();
        applyThemeToAllViews();
        syncBackCallbackState();
        captureShortcutIntent(getIntent());
        updateCtrl.checkOnStartupSilent();
    }

    private void initControllers() {
        pdfCtrl = new PdfViewerController(this, theme, strings, new PdfViewerController.Host() {
            @Override public void syncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public boolean openFileNative(String filePath) {
                return repo.openFileNative(MainActivity.this, filePath);
            }
        });

        galleryCtrl = new GalleryOverlayController(this, theme, strings, repo, thumbLoader, new GalleryOverlayController.Host() {
            @Override public boolean isFavorite(String path) { return favoritePaths.contains(path); }
            @Override public boolean toggleFavorite(String path) { return toggleFavoritePath(path); }
            @Override public boolean isShowHidden() { return showHidden; }
            @Override public void openProperties(String path) {
                quickPeekCtrl.openQuickPeek(modalCard, path, !getSearchQuery().isEmpty() || activeCategory != null, true);
            }
            @Override public void shareFiles(List<String> paths) {
                if (paths == null || paths.isEmpty()) return;
                String res = repo.shareFilesNative(MainActivity.this, paths);
                if (!"OK".equals(res)) showToast(res);
            }
            @Override public void deleteSingleFile(String path, Runnable onDeletedSuccess) {
                repo.deleteItemsAsync(Collections.singletonList(path), null, new FileRepository.OperationListener() {
                    @Override public void onProgress(FileModels.ProgressInfo info) {}
                    @Override public void onDone(String message, boolean shouldRefresh) {
                        showToast(message);
                        if (shouldRefresh) {
                            selectedPaths.remove(path);
                            favoritePaths.remove(path);
                            prefs.setFavoritePaths(favoritePaths);
                            syncFavButtonIcon();
                            loadVolumesAndRefresh(true);
                            if (storageOpen) triggerStorageScan();
                            if (onDeletedSuccess != null) onDeletedSuccess.run();
                        }
                    }
                });
            }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public void syncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
        });

        textEditorCtrl = new TextEditorController(this, theme, strings, repo, new TextEditorController.Host() {
            @Override public void syncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public boolean openFileNative(String filePath) {
                return repo.openFileNative(MainActivity.this, filePath);
            }
            @Override public void onFileSaved(String filePath) {
                loadVolumesAndRefresh(true);
                if (storageOpen) triggerStorageScan();
            }
            @Override public void hideKeyboard() { MainActivity.this.hideKeyboard(); }
        });

        quickPeekCtrl = new QuickPeekController(this, theme, strings, repo, pdfCtrl, new QuickPeekController.Host() {
            @Override public void showModalContent() { MainActivity.this.showModalContent(); }
            @Override public void closeModal() { MainActivity.this.closeModal(); }
            @Override public boolean isModalOpen() { return modalOpen; }
            @Override public boolean isFavorite(String path) { return favoritePaths.contains(path); }
            @Override public boolean toggleFavorite(String path) { return toggleFavoritePath(path); }
            @Override public void goToItemLocation(String parentPath, String targetPath) {
                MainActivity.this.goToItemLocation(parentPath, targetPath);
            }
            @Override public void openRenameModal(String path) { fabModalsCtrl.openRenameModal(modalCard, path); }
            @Override public void confirmDeleteSingle(String path) { MainActivity.this.confirmDeleteSingle(path); }
            @Override public void extractZip(String zipPath, String destParentPath) {
                AtomicBoolean cancelFlag = transferCtrl.beginCancellableOp();
                repo.extractZipAsync(zipPath, formatDestLabel(destParentPath), cancelFlag, transferCtrl.getOperationListener());
            }
            @Override public void openFolder(String folderPath) { openFolderPath(folderPath); }
            @Override public boolean openFileNative(String filePath) { return repo.openFileNative(MainActivity.this, filePath); }
            @Override public void openGalleryForImage(String path, Bitmap initialBitmap) {
                MainActivity.this.openGalleryForImage(path, initialBitmap);
            }
            @Override public void openTextEditor(String path) { textEditorCtrl.open(path); }
            @Override public void openPdfFullscreen(String path, String name, int initialPageIndex, int knownPageCount,
                                                    PdfViewerController.FullscreenPageSyncListener syncListener) {
                pdfCtrl.open(path, name, initialPageIndex, knownPageCount, syncListener);
            }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public void copyToClipboard(String label, String text, String toastMsg) {
                MainActivity.this.copyToClipboard(label, text, toastMsg);
            }
            @Override public void hideKeyboard() { MainActivity.this.hideKeyboard(); }
            @Override public String getActiveVolumeRoot() { return activeVolume != null ? activeVolume.rootPath : null; }
            @Override public boolean isLandscapeModal() { return MainActivity.this.isLandscapeModal(); }
            @Override public int getModalAvailableHeightPx() { return MainActivity.this.getModalAvailableHeightPx(); }
        });

        transferCtrl = new TransferOverlayController(this, theme, strings, mainHandler, new TransferOverlayController.Host() {
            @Override public void syncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public void onOperationFinished(boolean shouldRefresh) {
                if (shouldRefresh) {
                    loadVolumesAndRefresh(true);
                    if (storageOpen) triggerStorageScan();
                }
            }
        });

        settingsCtrl = new SettingsController(this, theme, strings, new SettingsController.Host() {
            @Override public String getThemeMode() { return themeMode; }
            @Override public String getAccentKey() { return accentKey; }
            @Override public String getBgMode() { return bgMode; }
            @Override public String getLangMode() { return langMode; }
            @Override public void onSetThemeMode(String mode) { setThemeMode(mode); }
            @Override public void onSetTitleFont(String font) { setTitleFont(font); }
            @Override public void onSetAccentKey(String key) { setAccentKey(key); }
            @Override public void onSetBgMode(String bg) { setBgMode(bg); }
            @Override public void onSetLanguageMode(String id) { setLanguageMode(id); }
            @Override public void onSettingsOpened() {
                quickPanels.closeQS();
                clearSelection();
                fabModalsCtrl.setFabVisible(false);
                syncBackCallbackState();
            }
            @Override public void onSettingsClosed() {
                if (!storageOpen && selectedPaths.isEmpty()) fabModalsCtrl.setFabVisible(true);
                syncBackCallbackState();
            }
            @Override public void onHideKeyboard() { MainActivity.this.hideKeyboard(); }
            @Override public void onSyncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
            @Override public boolean isUpdateAvailable() { return updateCtrl != null && updateCtrl.hasAvailableUpdate(); }
            @Override public boolean isUpdateChecking() { return updateCtrl != null && updateCtrl.isChecking(); }
            @Override public boolean isUpdateUpToDate() { return updateCtrl != null && updateCtrl.isLastCheckUpToDate(); }
            @Override public String getAvailableUpdateTag() { return updateCtrl != null ? updateCtrl.getAvailableTag() : ""; }
            @Override public void onCheckUpdates() { if (updateCtrl != null) updateCtrl.checkManually(modalCard); }
        });

        quickPanels = new QuickPanelsController(this, theme, strings, repo, new QuickPanelsController.Host() {
            @Override public String getViewMode() { return viewMode; }
            @Override public boolean isShowHidden() { return showHidden; }
            @Override public String getSortBy() { return sortBy; }
            @Override public String getSortDir() { return sortDir; }
            @Override public Set<String> getFavoritePaths() { return favoritePaths; }
            @Override public List<VolumeInfo> getVolumes() { return volumes; }
            @Override public void onToggleViewMode() { toggleViewMode(); }
            @Override public void onToggleHidden() { toggleHiddenQuick(); }
            @Override public void onSetSortBy(String field) { setSortBy(field); }
            @Override public void onToggleSortDir() { toggleSortDir(); }
            @Override public void onOpenSettings() { settingsCtrl.openSettings(); }
            @Override public void onOpenFavoriteFolder(VolumeInfo matchedVol, String folderPath) {
                if (matchedVol != null) activeVolume = matchedVol;
                openFolderPath(folderPath);
            }
            @Override public void onOpenQuickPeek(String path, boolean allowGoToLocation) {
                quickPeekCtrl.openQuickPeek(modalCard, path, allowGoToLocation);
            }
            @Override public void onRemoveFavorite(String path) {
                favoritePaths.remove(path);
                prefs.setFavoritePaths(favoritePaths);
                syncFavButtonIcon();
                renderExplorer(false);
                quickPanels.refreshFavoritesPanel();
                showToast(strings.get("fav_removed"));
            }
            @Override public void onHideKeyboard() { MainActivity.this.hideKeyboard(); }
            @Override public void onSyncBackgroundBlur() { MainActivity.this.syncBackgroundBlur(); }
            @Override public boolean isUpdateAvailable() { return updateCtrl != null && updateCtrl.hasAvailableUpdate(); }
        });

        updateCtrl = new UpdateController(this, theme, strings, prefs, mainHandler, new UpdateController.Host() {
            @Override public void onUpdateStateChanged(boolean newlyDiscovered) {
                syncUpdateIndicators(newlyDiscovered);
            }
            @Override public void showModalContent() { MainActivity.this.showModalContent(); }
            @Override public void closeModal() { MainActivity.this.closeModal(); }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public AtomicBoolean beginImmediateProgressOp() { return transferCtrl.beginCancellableOp(true); }
            @Override public FileRepository.OperationListener getOperationListener() {
                return transferCtrl.getOperationListener();
            }
        });

        fabModalsCtrl = new FabAndModalsController(this, theme, strings, repo, new FabAndModalsController.Host() {
            @Override public LinearLayout getModalCard() { return modalCard; }
            @Override public boolean isClipboardActive() { return MainActivity.this.isClipboardActive(); }
            @Override public boolean isSelectMode() { return selectMode; }
            @Override public void executeClipboardPaste() { MainActivity.this.executeClipboardPaste(); }
            @Override public String resolveCreateTargetDir() { return MainActivity.this.resolveCreateTargetDir(); }
            @Override public String shortFolderDisplayName(String dirPath) {
                return MainActivity.this.shortFolderDisplayName(dirPath);
            }
            @Override public void showModalContent() { MainActivity.this.showModalContent(); }
            @Override public void closeModal() { MainActivity.this.closeModal(); }
            @Override public boolean isModalOpen() { return modalOpen; }
            @Override public void showKeyboard(View target) { MainActivity.this.showKeyboard(target); }
            @Override public void showToast(String msg) { MainActivity.this.showToast(msg); }
            @Override public void refreshListing(boolean resetScroll) { MainActivity.this.refreshListing(resetScroll); }
            @Override public boolean isStorageOpen() { return storageOpen; }
            @Override public void triggerStorageScan() { MainActivity.this.triggerStorageScan(); }
            @Override public void onDeleteConfirmed(List<String> paths) {
                clearSelection();
                AtomicBoolean cancelFlag = transferCtrl.beginCancellableOp();
                FileRepository.OperationListener base = transferCtrl.getOperationListener();
                repo.deleteItemsAsync(paths, cancelFlag, new FileRepository.OperationListener() {
                    @Override public void onProgress(FileModels.ProgressInfo info) {
                        base.onProgress(info);
                    }
                    @Override public void onDone(String message, boolean shouldRefresh) {
                        base.onDone(message, shouldRefresh);
                        if (shouldRefresh && paths != null) {
                            boolean favChanged = false;
                            for (String p : paths) {
                                if (p != null && !new File(p).exists() && favoritePaths.remove(p)) {
                                    favChanged = true;
                                }
                            }
                            if (favChanged) {
                                prefs.setFavoritePaths(favoritePaths);
                                syncFavButtonIcon();
                            }
                            if (galleryCtrl != null && galleryCtrl.isOpen()) {
                                galleryCtrl.onFilesDeleted(paths);
                            }
                        }
                    }
                });
            }
            @Override public void onItemRenamed(String oldPath, String newPath) {
                if (oldPath != null && newPath != null && favoritePaths.remove(oldPath)) {
                    favoritePaths.add(newPath);
                    prefs.setFavoritePaths(favoritePaths);
                    syncFavButtonIcon();
                }
                if (galleryCtrl != null && galleryCtrl.isOpen()) {
                    galleryCtrl.onFileRenamed(oldPath, newPath);
                }
            }
            @Override public void onFabBubblesChanged() { syncBackCallbackState(); }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        captureShortcutIntent(intent);
        if (hasPerm && pendingShortcutFolderPath != null) {
            applyPendingShortcutFolderIfReady();
        }
    }

    private void captureShortcutIntent(Intent intent) {
        if (intent == null) return;
        String target = intent.getStringExtra(EXTRA_OPEN_FOLDER_PATH);
        if (target != null && !target.trim().isEmpty()) {
            pendingShortcutFolderPath = target.trim();
        }
    }

    private void applyPendingShortcutFolderIfReady() {
        if (pendingShortcutFolderPath == null || volumes.isEmpty()) return;
        String target = pendingShortcutFolderPath;
        pendingShortcutFolderPath = null;
        File dir = new File(target);
        if (!dir.exists() || !dir.isDirectory()) return;

        VolumeInfo matched = UiKit.findVolumeForPath(volumes, target);
        if (matched != null) activeVolume = matched;

        fabModalsCtrl.closeFabBubbles(false);
        if (textEditorCtrl.isOpen()) textEditorCtrl.onBackPressed();
        if (pdfCtrl.isOpen()) pdfCtrl.close();
        if (galleryCtrl.isOpen()) galleryCtrl.forceClose();
        if (modalOpen) closeModal();
        if (quickPanels.isQsOpen()) quickPanels.closeQS();
        if (quickPanels.isFavOpen()) quickPanels.closeFavorites();
        if (settingsCtrl.isSettingsOpen()) settingsCtrl.closeSettings();
        if (storageOpen) closeStorageScreen();
        resetSearchBox();
        activeCategory = null;
        clearSelection();
        currentPath = target;
        pendingRestoreScroll = false;
        refreshListing(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (quickPeekCtrl != null) quickPeekCtrl.pauseAudioIfPlaying();
    }

    @Override
    protected void onDestroy() {
        unregisterBackCallback();
        super.onDestroy();
        if (quickPeekCtrl != null) quickPeekCtrl.onDestroy();
        if (pdfCtrl != null) pdfCtrl.shutdown();
        if (transferCtrl != null) transferCtrl.onDestroy();
        if (updateCtrl != null) updateCtrl.shutdown();
        if (repo != null) repo.shutdown();
        if (thumbLoader != null) thumbLoader.shutdown();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionState(hasStoragePermission());
        if (updateCtrl != null) updateCtrl.onResume();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean changed = false;
        boolean darkNow = (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (darkNow != systemDark) {
            systemDark = darkNow;
            if ("system".equals(themeMode)) changed = true;
        }
        boolean localeChanged = false;
        if ("system".equals(langMode)) {
            String prev = strings.getEffectiveLang();
            strings.resolve("system");
            if (!prev.equals(strings.getEffectiveLang())) {
                if (!strings.isLatinScript()) {
                    titleFont = "serif";
                    prefs.setTitleFont("serif");
                }
                localeChanged = true;
                changed = true;
            }
        }
        if (changed) {
            resolveTheme();
            applyThemeToAllViews();
            if (localeChanged) loadVolumesAndRefresh(true);
        }
        folderPeekSnapshots.clear();
        applyLayoutInsets();
        if (modalOpen && quickPeekCtrl != null) {
            quickPeekCtrl.updateLayoutForOrientation();
            if (rootContainer != null) {
                rootContainer.post(() -> {
                    applyModalCardLayout();
                    if (modalOpen && quickPeekCtrl != null) {
                        quickPeekCtrl.updateLayoutForOrientation();
                    }
                });
            }
        }
    }

    // ============================================================
    // WINDOW: EDGE-TO-EDGE & 120 HZ DISPLAY MODE REQUEST
    // ============================================================
    @SuppressWarnings("deprecation")
    private void setupEdgeToEdgeAndHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        try {
            Display display = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? getDisplay()
                    : getWindowManager().getDefaultDisplay();
            if (display != null) {
                Display.Mode current = display.getMode();
                Display.Mode[] modes = display.getSupportedModes();
                Display.Mode best = current;
                for (Display.Mode m : modes) {
                    if (m.getPhysicalWidth() == current.getPhysicalWidth()
                            && m.getPhysicalHeight() == current.getPhysicalHeight()
                            && m.getRefreshRate() > best.getRefreshRate()) {
                        best = m;
                    }
                }
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.preferredDisplayModeId = best.getModeId();
                lp.preferredRefreshRate = best.getRefreshRate();
                getWindow().setAttributes(lp);
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void updateSystemBarAppearance(boolean lightBackground) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController wic = getWindow().getInsetsController();
            if (wic != null) {
                int flag = lightBackground
                        ? (WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
                        : 0;
                wic.setSystemBarsAppearance(flag,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            int vis = getWindow().getDecorView().getSystemUiVisibility();
            if (lightBackground) {
                vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            getWindow().getDecorView().setSystemUiVisibility(vis);
        }
    }

    private boolean isSystemDarkNow() {
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    private boolean isEffectiveDark() {
        if ("dark".equals(themeMode)) return true;
        if ("light".equals(themeMode)) return false;
        return systemDark;
    }

    private void loadPrefs() {
        themeMode = prefs.getThemeMode();
        accentKey = prefs.getAccentKey();
        titleFont = prefs.getTitleFont();
        bgMode = prefs.getBgMode();
        viewMode = prefs.getViewMode();
        sortBy = prefs.getSortBy();
        sortDir = prefs.getSortDir();
        showHidden = prefs.isShowHidden();
        langMode = prefs.getLanguageMode();
        favoritePaths = prefs.getFavoritePaths();
        strings.resolve(langMode);
        if (!strings.isLatinScript()) {
            titleFont = "serif";
            prefs.setTitleFont("serif");
        }
    }

    private void resolveTheme() {
        boolean dark = isEffectiveDark();
        if (!dark && "amoled".equals(bgMode)) {
            bgMode = "matte";
            prefs.setBgMode("matte");
        }
        String effectiveFont = strings.isLatinScript() ? titleFont : "serif";
        theme.resolve(dark, accentKey, bgMode, effectiveFont);
    }

    // ============================================================
    // BUILD NATIVE UI HIERARCHY (EXACT Z-ORDER PRESERVED)
    // ============================================================
    private void buildUi() {
        rootContainer = new FrameLayout(this);
        rootContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Main Stage (Blurrable behind Quick Settings / Favorites / Modals)
        mainStage = new FrameLayout(this);
        rootContainer.addView(mainStage, UiKit.matchParent());

        LinearLayout explorerColumn = new LinearLayout(this);
        explorerColumn.setOrientation(LinearLayout.VERTICAL);
        mainStage.addView(explorerColumn, UiKit.matchParent());

        // Top Bar (Back/Cancel + Favorites + Search Pill + Quick Settings)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setClipChildren(false);
        topBar.setClipToPadding(false);
        explorerColumn.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        backBtn = new ImageView(this);
        backBtn.setScaleType(ImageView.ScaleType.CENTER);
        backBtn.setVisibility(View.GONE);
        backBtn.setOnClickListener(v -> {
            if (isClipboardActive()) cancelClipboard();
            else goUp();
        });
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        backLp.rightMargin = dp(6);
        topBar.addView(backBtn, backLp);

        favBtn = new ImageView(this);
        favBtn.setScaleType(ImageView.ScaleType.CENTER);
        favBtn.setOnClickListener(v -> quickPanels.openFavorites(favBtn));
        LinearLayout.LayoutParams favLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        favLp.rightMargin = dp(6);
        topBar.addView(favBtn, favLp);

        searchPill = new LinearLayout(this);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(dp(13), 0, dp(9), 0);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        pillLp.rightMargin = dp(6);
        topBar.addView(searchPill, pillLp);

        searchIconIv = new ImageView(this);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        siLp.rightMargin = dp(9);
        searchPill.addView(searchIconIv, siLp);

        searchInput = new EditText(this);
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        searchInput.setPadding(0, 0, 0, 0);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (!suppressSearchEvent && (s == null || s.toString().trim().isEmpty()) && after > 0) {
                    saveCurrentScrollPosition();
                    captureFolderPeekSnapshot(currentPath);
                }
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressSearchEvent) return;
                String q = s != null ? s.toString().trim() : "";
                clearSearchBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                syncBackCallbackState();
                if (q.isEmpty() && activeCategory == null) {
                    pendingRestoreScroll = scrollAnchors.containsKey(currentPath);
                }
                if (pendingSearchRunnable != null) mainHandler.removeCallbacks(pendingSearchRunnable);
                pendingSearchRunnable = () -> refreshListing(false);
                mainHandler.postDelayed(pendingSearchRunnable, 200);
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                if (pendingSearchRunnable != null) mainHandler.removeCallbacks(pendingSearchRunnable);
                refreshListing(false);
                return true;
            }
            return false;
        });
        searchPill.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        clearSearchBtn = new ImageView(this);
        clearSearchBtn.setScaleType(ImageView.ScaleType.CENTER);
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(v -> clearSearch());
        searchPill.addView(clearSearchBtn, new LinearLayout.LayoutParams(dp(30), dp(30)));

        FrameLayout qsBtnWrap = new FrameLayout(this);
        qsBtnWrap.setClipChildren(false);
        qsBtnWrap.setClipToPadding(false);

        qsBtn = new ImageView(this);
        qsBtn.setScaleType(ImageView.ScaleType.CENTER);
        qsBtn.setOnClickListener(v -> quickPanels.openQS());
        qsBtnWrap.addView(qsBtn, new FrameLayout.LayoutParams(dp(44), dp(44)));

        qsUpdateBadge = UiKit.createUpdateBadge(this);
        FrameLayout.LayoutParams qsBadgeLp = new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.TOP | Gravity.END);
        qsBadgeLp.topMargin = -dp(2);
        qsBadgeLp.rightMargin = -dp(2);
        qsBtnWrap.addView(qsUpdateBadge, qsBadgeLp);

        topBar.addView(qsBtnWrap, new LinearLayout.LayoutParams(dp(44), dp(44)));

        // Main Recycled 120 Hz Explorer ListView wrapped with Predictive Back parent-folder peek layer
        explorerViewport = new FrameLayout(this);
        explorerViewport.setClipChildren(true);

        backPeekIv = new ImageView(this);
        backPeekIv.setScaleType(ImageView.ScaleType.FIT_XY);
        backPeekIv.setVisibility(View.GONE);
        explorerViewport.addView(backPeekIv, UiKit.matchParent());

        backPeekScrim = new View(this);
        backPeekScrim.setBackgroundColor(Color.BLACK);
        backPeekScrim.setAlpha(0f);
        backPeekScrim.setVisibility(View.GONE);
        explorerViewport.addView(backPeekScrim, UiKit.matchParent());

        explorerListContainer = new FrameLayout(this);

        explorerList = new ListView(this);
        explorerList.setDivider(null);
        explorerList.setDividerHeight(0);
        explorerList.setSelector(android.R.color.transparent);
        explorerList.setVerticalScrollBarEnabled(false);
        explorerList.setClipToPadding(false);
        explorerList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        explorerList.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == SCROLL_STATE_TOUCH_SCROLL) {
                    if (explorerAdapter != null) explorerAdapter.clearBubbleAnimFlag();
                    if (searchInput.hasFocus()) {
                        searchInput.clearFocus();
                        hideKeyboard();
                    }
                }
            }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
        });

        explorerAdapter = new ExplorerAdapter(this, theme, thumbLoader, strings, new ExplorerAdapter.Callbacks() {
            @Override public void onSwitchVolume(String volumeId) { switchVolume(volumeId); }
            @Override public void onOpenStorageBreakdown() { openStorageScreen(); }
            @Override public void onSelectCategory(String categoryId) { filterCategory(categoryId); }
            @Override public void onBreadcrumbClick(String folderPath) { openFolderPath(folderPath); }
            @Override public void onItemClick(FileItem item) { onExplorerItemClick(item); }
            @Override public void onItemLongPress(FileItem item) { onExplorerItemLongPress(item); }
            @Override public void onQuickPeekClick(FileItem item) {
                quickPeekCtrl.openQuickPeek(modalCard, item.path, !getSearchQuery().isEmpty() || activeCategory != null);
            }
            @Override public void onToggleSelectClick(FileItem item) { toggleSelectPath(item.path); }
        });
        explorerList.setAdapter(explorerAdapter);
        explorerListContainer.addView(explorerList, UiKit.matchParent());
        explorerViewport.addView(explorerListContainer, UiKit.matchParent());
        explorerColumn.addView(explorerViewport, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildSelectionBar();
        fabModalsCtrl.buildFab(mainStage);

        // 2. Storage Breakdown Sub-Screen
        buildStorageScreen();

        // 3. Extended Settings Sub-Screen
        settingsCtrl.buildSettingsScreen(rootContainer);

        // 4. Quick Settings, Favorites & Language Picker Focus Blur Overlays
        quickPanels.buildOverlays(rootContainer);
        settingsCtrl.buildLanguagePopup(rootContainer);

        // 5. Fullscreen Image Gallery (sits below modalOverlay so Properties/Rename/Delete open over it)
        galleryCtrl.buildOverlay(rootContainer);

        // 6. Bottom-Sheet / Side-Sheet Modal Overlay
        buildModalOverlay();

        // 7. Dot-Matrix Progress, Conflict Resolution, PDF Reader & Text Editor Overlays
        transferCtrl.buildOverlays(rootContainer);
        pdfCtrl.buildOverlay(rootContainer);
        textEditorCtrl.buildOverlay(rootContainer);

        // 7. First-Launch Permission Screen
        buildPermissionScreen();

        // 8. Floating Toast Pill
        toastTv = new TextView(this);
        toastTv.setVisibility(View.GONE);
        toastTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        toastTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        toastTv.setSingleLine(true);
        toastTv.setEllipsize(TextUtils.TruncateAt.END);
        toastTv.setPadding(dp(18), dp(10), dp(18), dp(10));
        toastTv.setElevation(dp(12));
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rootContainer.addView(toastTv, toastLp);

        setContentView(rootContainer);

        rootContainer.setOnApplyWindowInsetsListener((v, insets) -> {
            applyInsets(insets);
            return insets;
        });
        applyLayoutInsets();
    }

    private void buildSelectionBar() {
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.VERTICAL);
        selectionBar.setPadding(dp(14), dp(12), dp(14), dp(10));
        selectionBar.setElevation(dp(12));
        selectionBar.setVisibility(View.GONE);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(4), dp(8));

        selectionCountTv = new TextView(this);
        selectionCountTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        selectionCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        hdr.addView(selectionCountTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        selectionToggleAllBtn = new TextView(this);
        selectionToggleAllBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        selectionToggleAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        selectionToggleAllBtn.setSingleLine(true);
        selectionToggleAllBtn.setPadding(dp(11), dp(5), dp(11), dp(5));
        selectionToggleAllBtn.setOnClickListener(v -> toggleSelectAll());
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        allLp.rightMargin = dp(6);
        hdr.addView(selectionToggleAllBtn, allLp);

        selectionCancelBtn = new TextView(this);
        selectionCancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        selectionCancelBtn.setPadding(dp(8), dp(2), dp(8), dp(2));
        selectionCancelBtn.setOnClickListener(v -> clearSelection());
        hdr.addView(selectionCancelBtn);
        selectionBar.addView(hdr);

        selectionActionsRow = new LinearLayout(this);
        selectionActionsRow.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.addView(selectionActionsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        mainStage.addView(selectionBar, lp);
    }

    private void rebuildSelectionActions() {
        selectionActionsRow.removeAllViews();
        addSelAction(NFilesIcons.COPY, strings.get("copy"), theme.invText, () -> startClipboard("copy"));
        addSelAction(NFilesIcons.MOVE, strings.get("move"), theme.invText, () -> startClipboard("move"));
        addSelAction(NFilesIcons.ARCHIVE, strings.get("zip"), theme.invText, this::compressSelected);
        addSelAction(NFilesIcons.SHARE, strings.get("share"), theme.invText, this::shareSelectedNative);
        addSelAction(NFilesIcons.TRASH, strings.get("delete"), 0xFFFF453A, this::confirmDeleteSelected);
    }

    private void addSelAction(int iconId, String label, int color, Runnable action) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(2), dp(7), dp(2), dp(7));
        btn.setBackground(ThemePalette.rippleMask(null, theme.ripple, dp(12)));
        btn.setOnClickListener(v -> action.run());

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(NFilesIcons.of(this, iconId, color, 17f));
        btn.addView(iv, new LinearLayout.LayoutParams(dp(18), dp(18)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(color);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(4);
        btn.addView(tv, tlp);

        selectionActionsRow.addView(btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void buildStorageScreen() {
        storageScreen = new FrameLayout(this);
        storageScreen.setVisibility(View.GONE);
        storageScreen.setClickable(true);

        storageList = new ListView(this);
        storageList.setDivider(null);
        storageList.setDividerHeight(0);
        storageList.setSelector(android.R.color.transparent);
        storageList.setVerticalScrollBarEnabled(false);
        storageList.setClipToPadding(false);
        storageList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);

        storageAdapter = new StorageAdapter(this, theme, strings, new StorageAdapter.Callbacks() {
            @Override public void onBackClick() { closeStorageScreen(); }
            @Override public void onSliceSelected(int sliceIndex) {
                activePieIndex = sliceIndex;
                storageAdapter.update(activeVolume, storageLoading, storageReport, activePieIndex, true);
            }
            @Override public void onFileClick(FileItem item) {
                quickPeekCtrl.openQuickPeek(modalCard, item.path, true);
            }
        });
        storageList.setAdapter(storageAdapter);
        storageScreen.addView(storageList, UiKit.matchParent());
        rootContainer.addView(storageScreen, UiKit.matchParent());
    }

    private void buildModalOverlay() {
        modalOverlay = new FrameLayout(this);
        modalOverlay.setVisibility(View.GONE);
        modalOverlay.setClickable(true);
        modalOverlay.setOnClickListener(v -> closeModal());

        modalCard = new LinearLayout(this);
        modalCard.setOrientation(LinearLayout.VERTICAL);
        modalCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        modalCard.setElevation(dp(16));
        modalCard.setClickable(true);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        modalOverlay.addView(modalCard, lp);

        rootContainer.addView(modalOverlay, UiKit.matchParent());
    }

    private void buildPermissionScreen() {
        permissionScreen = new FrameLayout(this);
        permissionScreen.setVisibility(View.GONE);
        permissionScreen.setClickable(true);
        permissionScreen.setPadding(dp(22), dp(28), dp(22), dp(28));

        permCard = new LinearLayout(this);
        permCard.setOrientation(LinearLayout.VERTICAL);
        permCard.setGravity(Gravity.CENTER_HORIZONTAL);
        permCard.setPadding(dp(24), dp(28), dp(24), dp(26));

        permIconCircle = new FrameLayout(this);
        permIconIv = new ImageView(this);
        permIconCircle.addView(permIconIv, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        permAccentDot = new View(this);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP | Gravity.END);
        dotLp.topMargin = dp(13);
        dotLp.rightMargin = dp(13);
        permIconCircle.addView(permAccentDot, dotLp);
        permCard.addView(permIconCircle, new LinearLayout.LayoutParams(dp(64), dp(64)));

        permTitleTv = new TextView(this);
        permTitleTv.setTypeface(Typeface.SERIF);
        permTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        permTitleTv.setText("NFiles");
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ptLp.topMargin = dp(16);
        permCard.addView(permTitleTv, ptLp);

        permDescTv = new TextView(this);
        permDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        permDescTv.setGravity(Gravity.CENTER);
        permDescTv.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams pdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pdLp.topMargin = dp(12);
        permCard.addView(permDescTv, pdLp);

        permBadgeTv = new TextView(this);
        permBadgeTv.setTypeface(Typeface.MONOSPACE);
        permBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        permBadgeTv.setGravity(Gravity.CENTER);
        permBadgeTv.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = dp(16);
        permCard.addView(permBadgeTv, pbLp);

        permActionBtn = new TextView(this);
        permActionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        permActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        permActionBtn.setGravity(Gravity.CENTER);
        permActionBtn.setPadding(dp(20), dp(14), dp(20), dp(14));
        permActionBtn.setOnClickListener(v -> requestStoragePermission());
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paLp.topMargin = dp(18);
        permCard.addView(permActionBtn, paLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        permissionScreen.addView(permCard, cardLp);
        rootContainer.addView(permissionScreen, UiKit.matchParent());
    }

    // ============================================================
    // INSETS APPLICATION
    // ============================================================
    @SuppressWarnings("deprecation")
    private void applyInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.graphics.Insets sys = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
            safeTopPx = Math.max(dp(24), sys.top);
            safeBottomPx = Math.max(dp(12), sys.bottom);
            safeLeftPx = Math.max(0, sys.left);
            safeRightPx = Math.max(0, sys.right);
            imeBottomPx = Math.max(0, ime.bottom);
        } else {
            safeTopPx = Math.max(dp(24), insets.getSystemWindowInsetTop());
            safeBottomPx = Math.max(dp(12), insets.getSystemWindowInsetBottom());
            safeLeftPx = Math.max(0, insets.getSystemWindowInsetLeft());
            safeRightPx = Math.max(0, insets.getSystemWindowInsetRight());
            imeBottomPx = 0;
        }
        applyLayoutInsets();
    }

    private boolean isLandscapeModal() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = (rootContainer != null && rootContainer.getWidth() > 0) ? rootContainer.getWidth() : dm.widthPixels;
        int h = (rootContainer != null && rootContainer.getHeight() > 0) ? rootContainer.getHeight() : dm.heightPixels;
        return w > h;
    }

    private int getModalAvailableHeightPx() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int h = (rootContainer != null && rootContainer.getHeight() > 0) ? rootContainer.getHeight() : dm.heightPixels;
        int topM = safeTopPx + dp(8);
        int botM = Math.max(safeBottomPx, imeBottomPx) + dp(12);
        return Math.max(dp(220), h - topM - botM);
    }

    private void applyModalCardLayout() {
        if (modalCard == null || !(modalCard.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = (rootContainer != null && rootContainer.getWidth() > 0) ? rootContainer.getWidth() : dm.widthPixels;
        int screenH = (rootContainer != null && rootContainer.getHeight() > 0) ? rootContainer.getHeight() : dm.heightPixels;
        boolean landscape = screenW > screenH;

        FrameLayout.LayoutParams mLp = (FrameLayout.LayoutParams) modalCard.getLayoutParams();
        int topM = safeTopPx + dp(8);
        int botM = Math.max(safeBottomPx, imeBottomPx) + dp(12);

        if (landscape) {
            int shortSide = Math.min(screenW, screenH);
            int portraitRefW = Math.min(shortSide - dp(24), dp(420));
            int usableW = Math.max(dp(280), screenW - safeLeftPx - safeRightPx - dp(24));
            int maxLandW = Math.max(dp(290), Math.round(usableW * 0.54f));
            mLp.width = Math.max(dp(290), Math.min(portraitRefW, maxLandW));
            mLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            mLp.gravity = Gravity.END | Gravity.BOTTOM;
            mLp.leftMargin = safeLeftPx + dp(12);
            mLp.rightMargin = safeRightPx + dp(12);
            mLp.topMargin = topM;
            mLp.bottomMargin = botM;
            modalCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        } else {
            int maxPortW = dp(460);
            int usableW = screenW - dp(24);
            mLp.width = usableW <= maxPortW ? ViewGroup.LayoutParams.MATCH_PARENT : maxPortW;
            mLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            mLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            mLp.leftMargin = dp(12);
            mLp.rightMargin = dp(12);
            mLp.topMargin = topM;
            mLp.bottomMargin = botM;
            modalCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        }
        modalCard.setLayoutParams(mLp);
    }

    private void applyLayoutInsets() {
        topBar.setPadding(dp(16), safeTopPx + dp(8), dp(16), dp(10));
        explorerList.setPadding(0, dp(2), 0, safeBottomPx + dp(96));
        storageList.setPadding(0, safeTopPx, 0, safeBottomPx + dp(28));

        FrameLayout.LayoutParams selLp = (FrameLayout.LayoutParams) selectionBar.getLayoutParams();
        selLp.bottomMargin = safeBottomPx + dp(14);
        selectionBar.setLayoutParams(selLp);

        applyModalCardLayout();
        if (modalOpen && quickPeekCtrl != null) {
            quickPeekCtrl.updateLayoutForOrientation();
        }

        FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) toastTv.getLayoutParams();
        tLp.topMargin = safeTopPx + dp(14);
        toastTv.setLayoutParams(tLp);

        fabModalsCtrl.applyInsets(safeBottomPx);
        quickPanels.applyInsets(safeTopPx, safeBottomPx);
        settingsCtrl.applyInsets(safeTopPx, safeBottomPx);
        transferCtrl.applyInsets(safeBottomPx);
        galleryCtrl.applyInsets(safeTopPx, safeBottomPx);
        pdfCtrl.applyInsets(safeTopPx, safeBottomPx);
        textEditorCtrl.applyInsets(safeTopPx, safeBottomPx, imeBottomPx);
    }

    // ============================================================
    // APPLY NFILES THEME & ACTIVE LANGUAGE TO ALL NATIVE VIEWS
    // ============================================================
    private void applyThemeToAllViews() {
        updateSystemBarAppearance(!theme.dark);
        Drawable rootBg = theme.createRootBackground(this);
        rootContainer.setBackground(rootBg);
        explorerListContainer.setBackground(theme.createRootBackground(this));
        storageScreen.setBackground(theme.createRootBackground(this));
        permissionScreen.setBackground(theme.createRootBackground(this));
        String styleSig = currentPeekStyleSig();
        if (!styleSig.equals(lastAppliedPeekStyleSig)) {
            lastAppliedPeekStyleSig = styleSig;
            folderPeekSnapshots.clear();
        }

        favBtn.setContentDescription(strings.get("favorites_header"));
        syncFavButtonIcon();
        favBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));

        searchPill.setBackground(ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border));
        searchIconIv.setImageDrawable(NFilesIcons.of(this, NFilesIcons.SEARCH, theme.muted, 16f));
        searchInput.setHint(strings.get("search_hint"));
        searchInput.setTextColor(theme.text);
        searchInput.setHintTextColor(theme.muted);
        clearSearchBtn.setImageDrawable(NFilesIcons.of(this, NFilesIcons.CLOSE, theme.muted, 14f));
        clearSearchBtn.setBackground(ThemePalette.rippleOval(null, theme.ripple));

        qsBtn.setContentDescription(strings.get("qs_header"));
        qsBtn.setImageDrawable(NFilesIcons.of(this, NFilesIcons.SLIDERS, theme.text, 18f));
        qsBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));

        syncClipboardVisuals(false);
        fabModalsCtrl.applyTheme();
        quickPanels.applyTheme();

        selectionBar.setBackground(ThemePalette.rounded(theme.invBg, dp(26), 0, 0));
        selectionCountTv.setTextColor(theme.invText);
        syncSelectionAllButton();
        selectionCancelBtn.setText(strings.get("cancel"));
        selectionCancelBtn.setTextColor(theme.invText);
        selectionCancelBtn.setAlpha(0.82f);
        rebuildSelectionActions();

        transferCtrl.applyTheme();
        galleryCtrl.applyTheme();
        pdfCtrl.applyTheme();
        textEditorCtrl.applyTheme();
        settingsCtrl.applyTheme();
        syncUpdateIndicators(false);

        modalOverlay.setBackgroundColor(theme.scrim);
        modalCard.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));

        permCard.setBackground(ThemePalette.rounded(theme.surface, dp(30), dp(1), theme.border));
        permIconCircle.setBackground(ThemePalette.oval(theme.invBg, 0, 0));
        permIconIv.setImageDrawable(NFilesIcons.of(this, NFilesIcons.FOLDER, theme.invText, 26f));
        permAccentDot.setBackground(ThemePalette.oval(theme.accent, 0, 0));
        permTitleTv.setTextColor(theme.text);
        permDescTv.setText(strings.get("perm_desc"));
        permDescTv.setTextColor(theme.muted);
        permBadgeTv.setText(strings.get("perm_badge"));
        permBadgeTv.setTextColor(theme.muted);
        permBadgeTv.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        permActionBtn.setText(strings.get("perm_cta"));
        permActionBtn.setTextColor(theme.accentOn);
        permActionBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));

        toastTv.setBackground(ThemePalette.rounded(theme.invBg, dp(99), 0, 0));
        toastTv.setTextColor(theme.invText);

        renderExplorer(false);
        if (storageOpen) {
            storageAdapter.update(activeVolume, storageLoading, storageReport, activePieIndex, false);
        }
    }

    private void syncUpdateIndicators(boolean animatePop) {
        boolean available = updateCtrl != null && updateCtrl.hasAvailableUpdate();
        UiKit.bindUpdateBadge(this, qsUpdateBadge, theme, theme.bg, available, animatePop);
        if (quickPanels != null) quickPanels.syncUpdateBadge(animatePop);
        if (settingsCtrl != null) settingsCtrl.syncUpdateCard();
    }

    // ============================================================
    // GPU RENDER EFFECT BLUR (Android 12+ / API 31+)
    // ============================================================
    private void syncBackgroundBlur() {
        boolean shouldBlur = quickPanels.isQsOpen() || quickPanels.isFavOpen() || modalOpen
                || settingsCtrl.isLangPopupOpen() || transferCtrl.isProgressOpen()
                || transferCtrl.isConflictOpen() || galleryCtrl.isOpen()
                || pdfCtrl.isOpen() || textEditorCtrl.isOpen();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RenderEffect fx = shouldBlur
                    ? RenderEffect.createBlurEffect(dp(14), dp(14), Shader.TileMode.CLAMP)
                    : null;
            mainStage.setRenderEffect(fx);
            storageScreen.setRenderEffect(storageOpen ? fx : null);
            settingsCtrl.setRenderEffect(fx);
        }
        syncBackCallbackState();
    }

    // ============================================================
    // PERMISSIONS (Minimal Storage Only)
    // ============================================================
    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                startActivity(intent);
            }
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            }, REQ_LEGACY_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LEGACY_STORAGE) {
            updatePermissionState(hasStoragePermission());
        }
    }

    private void updatePermissionState(boolean granted) {
        hasPerm = granted;
        permissionScreen.setVisibility(hasPerm ? View.GONE : View.VISIBLE);
        if (hasPerm) {
            loadVolumesAndRefresh(true);
        }
        syncBackCallbackState();
    }

    // ============================================================
    // SCROLL POSITION MEMORY (120 HZ BOUNDED LRU)
    // ============================================================
    private void saveCurrentScrollPosition() {
        if (explorerList == null || !getSearchQuery().isEmpty() || activeCategory != null
                || currentPath == null || currentPath.isEmpty()) {
            return;
        }
        int pos = explorerList.getFirstVisiblePosition();
        View first = explorerList.getChildAt(0);
        int top = (first != null) ? (first.getTop() - explorerList.getPaddingTop()) : 0;
        scrollAnchors.put(currentPath, new ScrollAnchor(pos, top, viewMode));
    }

    private static boolean isAncestorPath(String candidateAncestor, String path) {
        if (candidateAncestor == null || path == null || candidateAncestor.equals(path)) return false;
        String prefix = candidateAncestor.endsWith("/") ? candidateAncestor : candidateAncestor + "/";
        return path.startsWith(prefix);
    }

    private String currentPeekStyleSig() {
        int w = explorerListContainer != null ? explorerListContainer.getWidth() : 0;
        int h = explorerListContainer != null ? explorerListContainer.getHeight() : 0;
        return theme.dark + "|" + bgMode + "|" + accentKey + "|" + viewMode + "|" + langMode + "|" + w + "x" + h;
    }

    private void captureFolderPeekSnapshot(String path) {
        if (explorerListContainer == null || path == null || path.isEmpty()) return;
        if (!getSearchQuery().isEmpty() || activeCategory != null) return;
        if (predictiveExitAnimRunning) return;
        int w = explorerListContainer.getWidth();
        int h = explorerListContainer.getHeight();
        if (w <= 0 || h <= 0) return;
        try {
            float scale = 0.75f;
            int bw = Math.max(1, Math.round(w * scale));
            int bh = Math.max(1, Math.round(h * scale));
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(bmp);
            canvas.scale(scale, scale);
            explorerListContainer.draw(canvas);
            folderPeekSnapshots.put(path, new PeekSnapshot(bmp, currentPeekStyleSig()));
        } catch (OutOfMemoryError | RuntimeException ignored) {
        }
    }

    private Bitmap getValidFolderPeekSnapshot(String path) {
        if (path == null || path.isEmpty()) return null;
        PeekSnapshot snap = folderPeekSnapshots.get(path);
        if (snap == null || snap.bitmap == null || snap.bitmap.isRecycled()) return null;
        if (!currentPeekStyleSig().equals(snap.styleSig)) return null;
        return snap.bitmap;
    }

    private String resolvePredictiveParentPath() {
        if (!getSearchQuery().isEmpty() || activeCategory != null) {
            return currentPath;
        }
        if (activeVolume != null && currentPath != null && !currentPath.equals(activeVolume.rootPath)) {
            int slash = currentPath.lastIndexOf('/');
            String parent = slash > 0 ? currentPath.substring(0, slash) : activeVolume.rootPath;
            return parent.startsWith(activeVolume.rootPath) ? parent : activeVolume.rootPath;
        }
        return null;
    }

    // ============================================================
    // EXPLORER DATA LOADING, SORTING & NAVIGATION
    // ============================================================
    private void loadVolumesAndRefresh(boolean keepPath) {
        if (!hasPerm) return;
        repo.loadVolumesAsync(list -> {
            volumes = list != null ? list : new ArrayList<>();
            if (volumes.isEmpty()) return;
            if (activeVolume == null) {
                activeVolume = volumes.get(0);
            } else {
                VolumeInfo matched = null;
                for (VolumeInfo v : volumes) {
                    if (v.id.equals(activeVolume.id)) {
                        matched = v;
                        break;
                    }
                }
                activeVolume = matched != null ? matched : volumes.get(0);
            }
            if (pendingShortcutFolderPath != null) {
                applyPendingShortcutFolderIfReady();
                return;
            }
            if (!keepPath || currentPath == null || currentPath.isEmpty()) {
                currentPath = activeVolume.rootPath;
            }
            refreshListing(false);
        });
    }

    private void refreshListing(boolean resetScroll) {
        if (!hasPerm || activeVolume == null) return;
        String q = getSearchQuery();
        clearSearchBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
        int seq = repo.nextQuerySeq();

        if (!q.isEmpty()) {
            pendingRestoreScroll = false;
            listingLoading = true;
            listingLoadingLabel = strings.get("loading_search");
            renderExplorer(false);
            repo.searchFilesAsync(activeVolume.rootPath, q, showHidden, seq, items -> {
                listingLoading = false;
                currentItems = items;
                renderExplorer(false);
                if (resetScroll) explorerList.setSelection(0);
            });
            return;
        }

        if (activeCategory != null) {
            pendingRestoreScroll = false;
            listingLoading = true;
            listingLoadingLabel = strings.get("loading_category");
            renderExplorer(false);
            repo.listCategoryAsync(activeVolume.rootPath, activeCategory, showHidden, seq, items -> {
                listingLoading = false;
                currentItems = items;
                renderExplorer(false);
                if (resetScroll) explorerList.setSelection(0);
            });
            return;
        }

        listingLoading = false;
        repo.listDirectoryAsync(currentPath, showHidden, seq, items -> {
            if (predictiveExitAnimRunning) {
                predictivePendingItems = items;
                predictivePendingResetScroll = resetScroll;
                return;
            }
            applyDirectoryListingResult(items, resetScroll, predictiveCommitToken, predictiveAwaitingReveal);
        });
    }

    private void applyDirectoryListingResult(List<FileItem> items, boolean resetScroll,
                                             int commitToken, boolean revealPredictiveOnPost) {
        listingLoading = false;
        currentItems = items;
        renderExplorer(false);
        Runnable finishReveal = revealPredictiveOnPost
                ? () -> revealExplorerAfterPredictiveCommit(commitToken)
                : null;
        if (pendingRevealPath != null) {
            int pos = explorerAdapter.findRowPositionForPath(pendingRevealPath);
            pendingRevealPath = null;
            pendingRestoreScroll = false;
            if (pos >= 0) {
                explorerList.post(() -> {
                    explorerList.setSelectionFromTop(pos, dp(104));
                    if (finishReveal != null) finishReveal.run();
                });
            } else {
                if (resetScroll) explorerList.setSelection(0);
                if (finishReveal != null) explorerList.post(finishReveal);
            }
        } else if (pendingRestoreScroll) {
            pendingRestoreScroll = false;
            ScrollAnchor anchor = scrollAnchors.get(currentPath);
            int count = explorerAdapter.getCount();
            if (anchor != null && viewMode.equals(anchor.viewMode) && count > 0) {
                int clampedIndex = Math.max(0, Math.min(anchor.index, count - 1));
                int topPx = anchor.topPx;
                explorerList.post(() -> {
                    explorerList.setSelectionFromTop(clampedIndex, topPx);
                    if (finishReveal != null) finishReveal.run();
                });
            } else {
                explorerList.setSelection(0);
                if (finishReveal != null) explorerList.post(finishReveal);
            }
        } else {
            if (resetScroll) explorerList.setSelection(0);
            if (finishReveal != null) explorerList.post(finishReveal);
        }
    }

    private String getSearchQuery() {
        CharSequence cs = searchInput.getText();
        return cs != null ? cs.toString().trim() : "";
    }

    private void resetSearchBox() {
        if (pendingSearchRunnable != null) mainHandler.removeCallbacks(pendingSearchRunnable);
        suppressSearchEvent = true;
        searchInput.setText("");
        searchInput.clearFocus();
        suppressSearchEvent = false;
        clearSearchBtn.setVisibility(View.GONE);
        hideKeyboard();
    }

    private void clearSearch() {
        resetSearchBox();
        pendingRestoreScroll = (activeCategory == null && scrollAnchors.containsKey(currentPath));
        refreshListing(!pendingRestoreScroll);
    }

    private void switchVolume(String id) {
        for (VolumeInfo v : volumes) {
            if (v.id.equals(id)) {
                cancelActivePredictiveTransitionImmediate();
                saveCurrentScrollPosition();
                resetSearchBox();
                activeVolume = v;
                currentPath = v.rootPath;
                activeCategory = null;
                selectMode = false;
                selectedPaths.clear();
                clearHighlight();
                pendingRestoreScroll = scrollAnchors.containsKey(currentPath);
                refreshListing(!pendingRestoreScroll);
                return;
            }
        }
    }

    private void openFolderPath(String path) {
        cancelActivePredictiveTransitionImmediate();
        saveCurrentScrollPosition();
        boolean returningToAncestor = (isAncestorPath(path, currentPath) || path.equals(currentPath))
                && scrollAnchors.containsKey(path);
        if (!returningToAncestor) {
            captureFolderPeekSnapshot(currentPath);
        }
        resetSearchBox();
        activeCategory = null;
        currentPath = path;
        selectMode = false;
        selectedPaths.clear();
        clearHighlight();
        pendingRestoreScroll = returningToAncestor;
        refreshListing(!returningToAncestor);
    }

    private void goToItemLocation(String parentPath, String targetPath) {
        if (parentPath == null || parentPath.isEmpty()) return;
        cancelActivePredictiveTransitionImmediate();
        closeModal();
        if (galleryCtrl != null && galleryCtrl.isOpen()) {
            galleryCtrl.forceClose();
        }
        if (storageOpen) {
            storageOpen = false;
            storageScreen.animate().cancel();
            storageScreen.setVisibility(View.GONE);
            storageScreen.setAlpha(1f);
            storageScreen.setTranslationY(0f);
            syncBackgroundBlur();
        }
        VolumeInfo matched = UiKit.findVolumeForPath(volumes, parentPath);
        if (matched != null) activeVolume = matched;

        resetSearchBox();
        activeCategory = null;
        selectMode = false;
        selectedPaths.clear();
        currentPath = parentPath;
        pendingRestoreScroll = false;
        pendingRevealPath = targetPath;
        highlightPath = targetPath;
        if (clearHighlightRunnable != null) mainHandler.removeCallbacks(clearHighlightRunnable);
        clearHighlightRunnable = () -> {
            highlightPath = null;
            renderExplorer(false);
        };
        mainHandler.postDelayed(clearHighlightRunnable, 2200);
        refreshListing(false);
    }

    private void clearHighlight() {
        if (clearHighlightRunnable != null) mainHandler.removeCallbacks(clearHighlightRunnable);
        highlightPath = null;
        pendingRevealPath = null;
    }

    private void filterCategory(String catId) {
        cancelActivePredictiveTransitionImmediate();
        saveCurrentScrollPosition();
        captureFolderPeekSnapshot(currentPath);
        resetSearchBox();
        activeCategory = catId.equals(activeCategory) ? null : catId;
        selectMode = false;
        selectedPaths.clear();
        clearHighlight();
        pendingRestoreScroll = (activeCategory == null && scrollAnchors.containsKey(currentPath));
        refreshListing(!pendingRestoreScroll);
    }

    private void goUp() {
        if (!getSearchQuery().isEmpty()) {
            clearSearch();
            return;
        }
        if (activeCategory != null) {
            activeCategory = null;
            pendingRestoreScroll = scrollAnchors.containsKey(currentPath);
            refreshListing(!pendingRestoreScroll);
            return;
        }
        if (activeVolume == null || currentPath.equals(activeVolume.rootPath)) return;
        scrollAnchors.remove(currentPath);
        folderPeekSnapshots.remove(currentPath);
        int slash = currentPath.lastIndexOf('/');
        String parent = slash > 0 ? currentPath.substring(0, slash) : activeVolume.rootPath;
        currentPath = parent.startsWith(activeVolume.rootPath) ? parent : activeVolume.rootPath;
        selectMode = false;
        selectedPaths.clear();
        clearHighlight();
        pendingRestoreScroll = true;
        refreshListing(false);
    }

    private void renderExplorer(boolean triggerBubbleAnim) {
        if (activeVolume == null) return;
        String q = getSearchQuery();
        boolean isRoot = q.isEmpty() && activeCategory == null && currentPath.equals(activeVolume.rootPath);
        boolean showLocation = !q.isEmpty() || activeCategory != null;

        syncClipboardVisuals(false);

        boolean hasSel = !selectedPaths.isEmpty();
        updateSelectionBarVisibility(hasSel);
        fabModalsCtrl.setFabVisible(!hasSel && !settingsCtrl.isSettingsOpen() && !storageOpen);
        if (hasSel) {
            selectionCountTv.setText(strings.fmt("selected_count", selectedPaths.size()));
        }

        List<FileItem> sorted = new ArrayList<>(currentItems);
        final int dirMul = "asc".equals(sortDir) ? 1 : -1;
        Comparator<FileItem> cmp = (a, b) -> {
            if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
            if ("date".equals(sortBy)) return Long.compare(a.modified, b.modified) * dirMul;
            if ("size".equals(sortBy)) return Long.compare(a.sizeBytes, b.sizeBytes) * dirMul;
            if ("type".equals(sortBy)) {
                String ta = !a.ext.isEmpty() ? a.ext : a.type;
                String tb = !b.ext.isEmpty() ? b.ext : b.type;
                int c = ta.compareToIgnoreCase(tb) * dirMul;
                if (c != 0) return c;
            }
            return a.name.compareToIgnoreCase(b.name) * dirMul;
        };
        Collections.sort(sorted, cmp);
        lastSortedItems = new ArrayList<>(sorted);
        syncSelectionAllButton();

        String currName;
        if (currentPath.equals(activeVolume.rootPath)) {
            currName = strings.get("files_title");
        } else {
            int slash = currentPath.lastIndexOf('/');
            currName = slash >= 0 && slash + 1 < currentPath.length()
                    ? currentPath.substring(slash + 1)
                    : strings.get("files_title");
        }
        String pageTitle = !q.isEmpty()
                ? strings.get("search_title")
                : (activeCategory != null ? strings.categoryLabel(activeCategory) : currName);

        explorerAdapter.updateState(
                volumes,
                activeVolume,
                currentPath,
                pageTitle,
                isRoot,
                showLocation,
                listingLoading,
                listingLoadingLabel,
                q,
                "grid".equals(viewMode),
                selectMode,
                triggerBubbleAnim,
                highlightPath,
                sorted,
                selectedPaths,
                favoritePaths
        );
        syncBackCallbackState();
    }

    private void openGalleryForImage(String path, Bitmap initialBitmap) {
        if (galleryCtrl != null && galleryCtrl.isOpen()) {
            closeModal();
            return;
        }
        closeModal();
        List<FileItem> siblings = new ArrayList<>();
        boolean containsTarget = false;
        for (FileItem item : lastSortedItems) {
            if (!item.isDir && FileRepository.isPreviewableImageExtension(item.ext)) {
                siblings.add(item);
                if (item.path.equals(path)) containsTarget = true;
            }
        }
        galleryCtrl.open(path, containsTarget ? siblings : null, initialBitmap);
    }

    // ============================================================
    // REAL DESTINATION COPY / MOVE CLIPBOARD MODE
    // ============================================================
    private boolean isClipboardActive() {
        return clipboardMode != null && !clipboardPaths.isEmpty();
    }

    private void startClipboard(String mode) {
        if (selectedPaths.isEmpty()) return;
        clipboardMode = mode;
        clipboardPaths.clear();
        clipboardPaths.addAll(selectedPaths);
        selectMode = false;
        selectedPaths.clear();
        if (!getSearchQuery().isEmpty() || activeCategory != null) {
            resetSearchBox();
            activeCategory = null;
            refreshListing(true);
        } else {
            renderExplorer(false);
        }
        syncClipboardVisuals(true);
        int n = clipboardPaths.size();
        showToast(strings.fmt("move".equals(mode) ? "clipboard_move_toast" : "clipboard_copy_toast", n));
    }

    private void cancelClipboard() {
        if (!isClipboardActive()) return;
        clipboardMode = null;
        clipboardPaths.clear();
        syncClipboardVisuals(true);
        showToast(strings.get("action_cancelled"));
    }

    private void executeClipboardPaste() {
        if (!isClipboardActive() || activeVolume == null) return;
        if (!getSearchQuery().isEmpty() || activeCategory != null) {
            showToast(strings.get("paste_open_folder_warn"));
            return;
        }
        boolean isMove = "move".equals(clipboardMode);
        List<String> itemsToProcess = new ArrayList<>(clipboardPaths);
        String dest = currentPath != null && !currentPath.isEmpty() ? currentPath : activeVolume.rootPath;

        clipboardMode = null;
        clipboardPaths.clear();
        syncClipboardVisuals(true);
        AtomicBoolean cancelFlag = transferCtrl.beginCancellableOp();
        repo.copyOrMoveAsync(isMove, itemsToProcess, dest, formatDestLabel(dest),
                cancelFlag, transferCtrl.getConflictCallback(), transferCtrl.getOperationListener());
    }

    private void syncClipboardVisuals(boolean animate) {
        boolean active = isClipboardActive();
        String q = getSearchQuery();
        boolean isRoot = activeVolume == null
                || (q.isEmpty() && activeCategory == null && currentPath.equals(activeVolume.rootPath));

        if (active) {
            backBtn.setVisibility(View.VISIBLE);
            backBtn.setContentDescription(strings.get("cancel"));
            backBtn.setImageDrawable(NFilesIcons.of(this, NFilesIcons.CLOSE, theme.accentText, 16f));
            backBtn.setBackground(ThemePalette.rippleOval(
                    ThemePalette.oval(theme.surface, dp(1.5f), theme.accent), theme.ripple));
        } else {
            backBtn.setVisibility(isRoot ? View.GONE : View.VISIBLE);
            backBtn.setContentDescription(strings.get("files_title"));
            backBtn.setImageDrawable(NFilesIcons.of(this, NFilesIcons.BACK, theme.text, 18f));
            backBtn.setBackground(ThemePalette.rippleOval(
                    ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));
        }

        fabModalsCtrl.syncFabVisuals(active, clipboardPaths.size(), animate);

        if (animate && backBtn.getVisibility() == View.VISIBLE) {
            backBtn.setScaleX(0.75f);
            backBtn.setScaleY(0.75f);
            backBtn.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(UiKit.QS_SPRING).start();
        }
        syncBackCallbackState();
    }

    private void updateSelectionBarVisibility(boolean visible) {
        if (visible) fabModalsCtrl.closeFabBubbles(false);
        if (visible && selectionBar.getVisibility() != View.VISIBLE) {
            selectionBar.animate().cancel();
            selectionBar.animate().withEndAction(null);
            selectionBar.setTranslationY(dp(40));
            selectionBar.setAlpha(0f);
            selectionBar.setVisibility(View.VISIBLE);
            selectionBar.animate()
                    .translationY(0f).alpha(1f)
                    .setDuration(220)
                    .setInterpolator(UiKit.EASE_OUT)
                    .start();
        } else if (!visible && selectionBar.getVisibility() == View.VISIBLE) {
            selectionBar.animate()
                    .translationY(dp(36)).alpha(0f)
                    .setDuration(160)
                    .withEndAction(() -> selectionBar.setVisibility(View.GONE))
                    .start();
        }
    }

    // ============================================================
    // LONG-PRESS MULTI-SELECTION & ITEM INTERACTIONS
    // ============================================================
    private void onExplorerItemClick(FileItem item) {
        if (selectMode) {
            toggleSelectPath(item.path);
            return;
        }
        hideKeyboard();
        if (item.isDir) {
            openFolderPath(item.path);
        } else {
            quickPeekCtrl.openQuickPeek(modalCard, item.path, !getSearchQuery().isEmpty() || activeCategory != null);
        }
    }

    private void onExplorerItemLongPress(FileItem item) {
        boolean entering = !selectMode;
        selectMode = true;
        selectedPaths.add(item.path);
        renderExplorer(entering);
    }

    private void toggleSelectPath(String path) {
        if (selectedPaths.contains(path)) selectedPaths.remove(path);
        else selectedPaths.add(path);
        if (selectedPaths.isEmpty()) selectMode = false;
        renderExplorer(false);
    }

    private boolean isAllItemsSelected() {
        if (lastSortedItems.isEmpty() || selectedPaths.size() < lastSortedItems.size()) return false;
        for (FileItem item : lastSortedItems) {
            if (!selectedPaths.contains(item.path)) return false;
        }
        return true;
    }

    private void toggleSelectAll() {
        if (lastSortedItems.isEmpty()) return;
        if (isAllItemsSelected()) {
            clearSelection();
            return;
        }
        selectMode = true;
        for (FileItem item : lastSortedItems) {
            selectedPaths.add(item.path);
        }
        renderExplorer(false);
    }

    private void syncSelectionAllButton() {
        if (selectionToggleAllBtn == null) return;
        if (lastSortedItems.isEmpty()) {
            selectionToggleAllBtn.setVisibility(View.GONE);
            return;
        }
        selectionToggleAllBtn.setVisibility(View.VISIBLE);
        boolean allSelected = isAllItemsSelected();
        selectionToggleAllBtn.setText(strings.get(allSelected ? "select_none" : "select_all"));
        if (allSelected) {
            selectionToggleAllBtn.setTextColor(theme.accentOn);
            selectionToggleAllBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        } else {
            selectionToggleAllBtn.setTextColor(theme.invText);
            int subtleFill = theme.dark ? 0x16000000 : 0x22FFFFFF;
            selectionToggleAllBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(subtleFill, dp(99), 0, 0), theme.ripple, dp(99)));
        }
    }

    private void clearSelection() {
        selectMode = false;
        selectedPaths.clear();
        renderExplorer(false);
    }

    private void syncFavButtonIcon() {
        boolean hasFavs = !favoritePaths.isEmpty();
        favBtn.setImageDrawable(NFilesIcons.of(this,
                hasFavs ? NFilesIcons.STAR_FILLED : NFilesIcons.STAR_OUTLINE,
                hasFavs ? theme.accentText : theme.text, 18f));
    }

    private boolean toggleFavoritePath(String path) {
        boolean added;
        if (favoritePaths.contains(path)) {
            favoritePaths.remove(path);
            added = false;
        } else {
            favoritePaths.add(path);
            added = true;
        }
        prefs.setFavoritePaths(favoritePaths);
        syncFavButtonIcon();
        renderExplorer(false);
        if (quickPanels.isFavOpen()) quickPanels.refreshFavoritesPanel();
        if (galleryCtrl != null && galleryCtrl.isOpen()) galleryCtrl.refreshFavoriteState();
        showToast(strings.get(added ? "fav_added" : "fav_removed"));
        return added;
    }

    // ============================================================
    // STORAGE BREAKDOWN & PREFERENCE MUTATIONS
    // ============================================================
    private void openStorageScreen() {
        if (activeVolume == null) return;
        quickPanels.closeQS();
        clearSelection();
        storageOpen = true;
        activePieIndex = 0;
        fabModalsCtrl.setFabVisible(false);
        storageScreen.animate().cancel();
        storageScreen.animate().withEndAction(null);
        storageScreen.setScaleX(1f);
        storageScreen.setScaleY(1f);
        storageScreen.setTranslationX(0f);
        storageScreen.setAlpha(0f);
        storageScreen.setTranslationY(dp(22));
        storageScreen.setVisibility(View.VISIBLE);
        storageScreen.animate()
                .alpha(1f).translationY(0f)
                .setDuration(230)
                .setInterpolator(UiKit.EASE_OUT)
                .start();
        triggerStorageScan();
        syncBackCallbackState();
    }

    private void closeStorageScreen() {
        if (!storageOpen) return;
        storageOpen = false;
        syncBackCallbackState();
        storageScreen.animate()
                .alpha(0f).translationY(dp(18))
                .setDuration(170)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    storageScreen.setVisibility(View.GONE);
                    storageScreen.setTranslationX(0f);
                    storageScreen.setTranslationY(0f);
                    storageScreen.setScaleX(1f);
                    storageScreen.setScaleY(1f);
                    storageScreen.setAlpha(1f);
                    if (!settingsCtrl.isSettingsOpen() && selectedPaths.isEmpty()) fabModalsCtrl.setFabVisible(true);
                })
                .start();
    }

    private void closeStorageScreenFromPredictiveBack(boolean fromLeftEdge, Runnable onDone) {
        if (!storageOpen) {
            if (onDone != null) onDone.run();
            return;
        }
        storageOpen = false;
        syncBackCallbackState();
        float dir = fromLeftEdge ? 1f : -1f;
        float exitX = dir * Math.max(dp(120), storageScreen.getWidth() * 0.36f);
        storageScreen.animate().cancel();
        storageScreen.animate()
                .translationX(exitX)
                .scaleX(0.86f)
                .scaleY(0.86f)
                .alpha(0f)
                .setDuration(155L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    storageScreen.setVisibility(View.GONE);
                    storageScreen.setTranslationX(0f);
                    storageScreen.setTranslationY(0f);
                    storageScreen.setScaleX(1f);
                    storageScreen.setScaleY(1f);
                    storageScreen.setAlpha(1f);
                    if (onDone != null) onDone.run();
                    if (!settingsCtrl.isSettingsOpen() && selectedPaths.isEmpty()) fabModalsCtrl.setFabVisible(true);
                })
                .start();
    }

    private void triggerStorageScan() {
        if (activeVolume == null) return;
        storageLoading = true;
        storageAdapter.update(activeVolume, true, storageReport, activePieIndex, false);
        repo.scanLargestFilesAsync(activeVolume.rootPath, showHidden, report -> {
            storageLoading = false;
            storageReport = report;
            if (storageOpen) {
                storageAdapter.update(activeVolume, false, storageReport, activePieIndex, true);
            }
        });
    }

    private void setLanguageMode(String id) {
        boolean wasDotMatrix = "dotmatrix".equals(titleFont);
        langMode = id;
        prefs.setLanguageMode(id);
        strings.resolve(id);
        boolean autoSwitchedToSerif = false;
        if (!strings.isLatinScript()) {
            if (wasDotMatrix) autoSwitchedToSerif = true;
            titleFont = "serif";
            prefs.setTitleFont("serif");
        }
        resolveTheme();
        applyThemeToAllViews();
        loadVolumesAndRefresh(true);
        settingsCtrl.closeLanguagePopup();
        if (autoSwitchedToSerif) {
            showToast(strings.get("font_sub_locked"));
        }
    }

    private void setThemeMode(String m) {
        themeMode = m;
        prefs.setThemeMode(m);
        resolveTheme();
        applyThemeToAllViews();
    }

    private void setAccentKey(String k) {
        accentKey = k;
        prefs.setAccentKey(k);
        resolveTheme();
        applyThemeToAllViews();
    }

    private void setTitleFont(String f) {
        if ("dotmatrix".equals(f) && !strings.isLatinScript()) {
            showToast(strings.get("dotmatrix_latin_only_warn"));
            return;
        }
        titleFont = f;
        prefs.setTitleFont(f);
        resolveTheme();
        applyThemeToAllViews();
    }

    private void setBgMode(String b) {
        if ("amoled".equals(b) && !theme.dark) return;
        bgMode = b;
        prefs.setBgMode(b);
        resolveTheme();
        applyThemeToAllViews();
    }

    private void toggleViewMode() {
        viewMode = "list".equals(viewMode) ? "grid" : "list";
        prefs.setViewMode(viewMode);
        applyThemeToAllViews();
    }

    private void toggleHiddenQuick() {
        showHidden = !showHidden;
        prefs.setShowHidden(showHidden);
        showToast(strings.get(showHidden ? "hidden_toast_on" : "hidden_toast_off"));
        applyThemeToAllViews();
        refreshListing(false);
    }

    private void setSortBy(String field) {
        if (field.equals(sortBy)) {
            toggleSortDir();
        } else {
            sortBy = field;
            prefs.setSortBy(field);
            applyThemeToAllViews();
        }
    }

    private void toggleSortDir() {
        sortDir = "asc".equals(sortDir) ? "desc" : "asc";
        prefs.setSortDir(sortDir);
        applyThemeToAllViews();
    }

    // ============================================================
    // MODAL SHEET PRESENTATION & BATCH FILE ACTIONS
    // ============================================================
    private void showModalContent() {
        hideKeyboard();
        applyModalCardLayout();
        modalOpen = true;
        syncBackgroundBlur();
        if (isLandscapeModal()) {
            UiKit.animateSideSheetIn(modalOverlay, modalCard, 56);
        } else {
            UiKit.animateSheetIn(modalOverlay, modalCard, 60);
        }
    }

    private void closeModal() {
        if (!modalOpen) return;
        quickPeekCtrl.onModalClosed();
        modalOpen = false;
        hideKeyboard();
        syncBackgroundBlur();
        if (isLandscapeModal()) {
            UiKit.animateSideSheetOut(modalOverlay, modalCard, 48);
        } else {
            UiKit.animateSheetOut(modalOverlay, modalCard, 40);
        }
    }

    private String resolveCreateTargetDir() {
        if (currentPath != null && !currentPath.isEmpty()) return currentPath;
        if (activeVolume != null && activeVolume.rootPath != null) return activeVolume.rootPath;
        return "";
    }

    private String shortFolderDisplayName(String dirPath) {
        if (dirPath == null || dirPath.isEmpty()) return "/";
        if (activeVolume != null && dirPath.equals(activeVolume.rootPath)) return activeVolume.tag;
        int sl = dirPath.lastIndexOf('/');
        return sl >= 0 && sl < dirPath.length() - 1 ? "/" + dirPath.substring(sl + 1) : dirPath;
    }

    private void compressSelected() {
        if (selectedPaths.isEmpty()) return;
        List<String> list = new ArrayList<>(selectedPaths);
        String zipName;
        if (list.size() == 1) {
            String p = list.get(0);
            String base = p.substring(p.lastIndexOf('/') + 1).replaceFirst("\\.[^.]+$", "");
            zipName = base + ".zip";
        } else {
            zipName = "Archive_" + list.size() + "_items.zip";
        }
        clearSelection();
        AtomicBoolean cancelFlag = transferCtrl.beginCancellableOp();
        repo.compressToZipAsync(list, currentPath, zipName, formatDestLabel(currentPath),
                cancelFlag, transferCtrl.getOperationListener());
    }

    private void shareSelectedNative() {
        List<String> list = new ArrayList<>(selectedPaths);
        clearSelection();
        String res = repo.shareFilesNative(this, list);
        if (!"OK".equals(res)) showToast(res);
    }

    private void confirmDeleteSelected() {
        List<String> list = new ArrayList<>(selectedPaths);
        fabModalsCtrl.showDeleteConfirmModal(
                modalCard,
                strings.fmt("delete_multi_title", list.size()),
                strings.get("delete_multi_desc"),
                list
        );
    }

    private void confirmDeleteSingle(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        fabModalsCtrl.showDeleteConfirmModal(
                modalCard,
                strings.fmt("delete_single_title", name),
                strings.get("delete_single_desc"),
                Collections.singletonList(path)
        );
    }

    private String formatDestLabel(String dirPath) {
        if (dirPath == null || dirPath.isEmpty()) return "";
        if (activeVolume != null && activeVolume.rootPath != null && dirPath.startsWith(activeVolume.rootPath)) {
            String sub = dirPath.substring(activeVolume.rootPath.length());
            return "→ " + (sub.isEmpty() ? "/" : sub);
        }
        return "→ " + dirPath;
    }

    private void copyToClipboard(String label, String text, String toastMsg) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && text != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
                if (toastMsg != null && !toastMsg.isEmpty()) showToast(toastMsg);
            }
        } catch (Throwable ignored) {
        }
    }

    // ============================================================
    // BACK NAVIGATION & PREDICTIVE BACK (API 33+ / 34+)
    // ============================================================
    private boolean shouldInterceptBack() {
        if (textEditorCtrl != null && textEditorCtrl.isOpen()) return true;
        if (pdfCtrl != null && pdfCtrl.isOpen()) return true;
        if (galleryCtrl != null && galleryCtrl.isOpen()) return true;
        if (transferCtrl != null && (transferCtrl.isConflictOpen() || transferCtrl.isProgressOpen())) return true;
        if (settingsCtrl != null && settingsCtrl.isLangPopupOpen()) return true;
        if (modalOpen) return true;
        if (quickPanels != null && (quickPanels.isQsOpen() || quickPanels.isFavOpen())) return true;
        if (settingsCtrl != null && settingsCtrl.isSettingsOpen()) return true;
        if (storageOpen) return true;
        if (fabModalsCtrl != null && fabModalsCtrl.isFabBubblesOpen()) return true;
        if (selectMode || !selectedPaths.isEmpty()) return true;
        if (searchInput != null && !getSearchQuery().isEmpty()) return true;
        if (activeCategory != null) return true;
        if (activeVolume != null && !currentPath.equals(activeVolume.rootPath)) return true;
        return isClipboardActive();
    }

    private boolean handleInternalBack() {
        if (textEditorCtrl.isOpen()) { textEditorCtrl.onBackPressed(); return true; }
        if (pdfCtrl.isOpen()) { pdfCtrl.close(); return true; }
        if (transferCtrl.isConflictOpen()) { transferCtrl.cancelPendingConflict(); return true; }
        if (transferCtrl.isProgressOpen()) { return true; }
        if (modalOpen) { closeModal(); return true; }
        if (galleryCtrl.isOpen()) { galleryCtrl.close(); return true; }
        if (settingsCtrl.isLangPopupOpen()) { settingsCtrl.closeLanguagePopup(); return true; }
        if (quickPanels.isQsOpen()) { quickPanels.closeQS(); return true; }
        if (quickPanels.isFavOpen()) { quickPanels.closeFavorites(); return true; }
        if (settingsCtrl.isSettingsOpen()) { settingsCtrl.closeSettings(); return true; }
        if (storageOpen) { closeStorageScreen(); return true; }
        if (fabModalsCtrl.isFabBubblesOpen()) { fabModalsCtrl.closeFabBubbles(true); return true; }
        if (selectMode || !selectedPaths.isEmpty()) { clearSelection(); return true; }
        if (!getSearchQuery().isEmpty()) { clearSearch(); return true; }
        if (activeCategory != null) {
            activeCategory = null;
            pendingRestoreScroll = scrollAnchors.containsKey(currentPath);
            refreshListing(!pendingRestoreScroll);
            return true;
        }
        if (activeVolume != null && !currentPath.equals(activeVolume.rootPath)) { goUp(); return true; }
        if (isClipboardActive()) { cancelClipboard(); return true; }
        return false;
    }

    private void syncBackCallbackState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        boolean needIntercept = shouldInterceptBack();
        if (needIntercept && !backCallbackRegistered) {
            if (backInvokedCallback == null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    backInvokedCallback = PredictiveBackApi34.create(this);
                } else {
                    backInvokedCallback = PredictiveBackApi33.create(this);
                }
            }
            PredictiveBackApi33.register(this, backInvokedCallback);
            backCallbackRegistered = true;
        } else if (!needIntercept && backCallbackRegistered) {
            resetPredictiveBackTarget(false);
            PredictiveBackApi33.unregister(this, backInvokedCallback);
            backCallbackRegistered = false;
        }
    }

    private void unregisterBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        cancelActivePredictiveTransitionImmediate();
        resetPredictiveBackTarget(false);
        if (backCallbackRegistered && backInvokedCallback != null) {
            PredictiveBackApi33.unregister(this, backInvokedCallback);
            backCallbackRegistered = false;
        }
    }

    private View resolvePredictiveBackTarget() {
        if (textEditorCtrl.isOpen() || pdfCtrl.isOpen()
                || transferCtrl.isConflictOpen() || transferCtrl.isProgressOpen()) {
            return null;
        }
        if (modalOpen) return modalCard;
        if (galleryCtrl.isOpen() || settingsCtrl.isLangPopupOpen()) {
            return null;
        }
        if (quickPanels.isQsOpen() || quickPanels.isFavOpen()) {
            return null;
        }
        if (settingsCtrl.isSettingsOpen()) return settingsCtrl.getSettingsScreen();
        if (storageOpen) return storageScreen;
        if (fabModalsCtrl.isFabBubblesOpen() || selectMode || !selectedPaths.isEmpty()) {
            return null;
        }
        if (!getSearchQuery().isEmpty() || activeCategory != null
                || (activeVolume != null && !currentPath.equals(activeVolume.rootPath))) {
            return explorerListContainer;
        }
        return null;
    }

    private void preparePredictiveCardView(View card, boolean fromLeftEdge) {
        if (card == null) return;
        card.animate().cancel();
        card.animate().withEndAction(null);
        int w = card.getWidth();
        int h = card.getHeight();
        if (w > 0 && h > 0) {
            card.setPivotX(fromLeftEdge ? (w * 0.85f) : (w * 0.15f));
            card.setPivotY(h * 0.5f);
        }
        backOutlineProvider.reset();
        card.setOutlineProvider(backOutlineProvider);
        card.setClipToOutline(true);
        card.setElevation(dp(10));
        card.setForeground(ThemePalette.rounded(Color.TRANSPARENT, dp(24), dp(1), theme.border));
        card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    private void cleanupPredictiveCardView(View card) {
        if (card == null) return;
        card.animate().cancel();
        card.animate().withEndAction(null);
        card.setTranslationX(0f);
        card.setTranslationY(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setAlpha(1f);
        card.setElevation(0f);
        card.setForeground(null);
        card.setClipToOutline(false);
        card.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        card.setLayerType(View.LAYER_TYPE_NONE, null);
        if (card.getWidth() > 0 && card.getHeight() > 0) {
            card.setPivotX(card.getWidth() * 0.5f);
            card.setPivotY(card.getHeight() * 0.5f);
        }
    }

    private void hideBackPeekUnderlay() {
        if (backPeekIv != null) {
            backPeekIv.animate().cancel();
            backPeekIv.animate().withEndAction(null);
            backPeekIv.setVisibility(View.GONE);
            backPeekIv.setImageDrawable(null);
            backPeekIv.setTranslationX(0f);
            backPeekIv.setScaleX(1f);
            backPeekIv.setScaleY(1f);
            backPeekIv.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (backPeekScrim != null) {
            backPeekScrim.animate().cancel();
            backPeekScrim.setAlpha(0f);
            backPeekScrim.setVisibility(View.GONE);
        }
    }

    private void resetMainStageUnderlay(boolean animate) {
        if (mainStage == null) return;
        mainStage.animate().cancel();
        mainStage.animate().withEndAction(null);
        if (animate) {
            mainStage.animate()
                    .translationX(0f).scaleX(1f).scaleY(1f)
                    .setDuration(155L)
                    .setInterpolator(UiKit.EASE_OUT)
                    .withEndAction(() -> mainStage.setLayerType(View.LAYER_TYPE_NONE, null))
                    .start();
        } else {
            mainStage.setTranslationX(0f);
            mainStage.setScaleX(1f);
            mainStage.setScaleY(1f);
            mainStage.setLayerType(View.LAYER_TYPE_NONE, null);
        }
    }

    private void cancelActivePredictiveTransitionImmediate() {
        if (predictiveFailsafeRunnable != null) {
            mainHandler.removeCallbacks(predictiveFailsafeRunnable);
            predictiveFailsafeRunnable = null;
        }
        List<FileItem> deferred = predictivePendingItems;
        boolean deferredReset = predictivePendingResetScroll;
        predictivePendingItems = null;
        predictivePendingResetScroll = false;
        if (predictiveExitAnimRunning || predictiveAwaitingReveal
                || (backPeekIv != null && backPeekIv.getVisibility() == View.VISIBLE)) {
            predictiveCommitToken++;
            predictiveExitAnimRunning = false;
            predictiveAwaitingReveal = false;
            predictiveHasPeek = false;
            cleanupPredictiveCardView(explorerListContainer);
            hideBackPeekUnderlay();
        }
        if (deferred != null) {
            applyDirectoryListingResult(deferred, deferredReset, predictiveCommitToken, false);
        }
    }

    private void onPredictiveBackStarted(float touchY, boolean fromLeftEdge) {
        cancelActivePredictiveTransitionImmediate();
        resetPredictiveBackTarget(false);
        backSwipeFromLeft = fromLeftEdge;
        backStartTouchY = touchY;
        backAnimTarget = resolvePredictiveBackTarget();
        backRevealUnderlay = null;
        if (backAnimTarget == null) return;

        float dir = fromLeftEdge ? 1f : -1f;
        if (backAnimTarget == explorerListContainer) {
            Bitmap parentSnap = getValidFolderPeekSnapshot(resolvePredictiveParentPath());
            if (parentSnap != null) {
                backPeekIv.animate().cancel();
                backPeekIv.setImageBitmap(parentSnap);
                backPeekIv.setVisibility(View.VISIBLE);
                backPeekIv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                int pw = explorerViewport.getWidth();
                int ph = explorerViewport.getHeight();
                if (pw > 0 && ph > 0) {
                    backPeekIv.setPivotX(pw * 0.5f);
                    backPeekIv.setPivotY(ph * 0.5f);
                }
                backPeekIv.setScaleX(0.965f);
                backPeekIv.setScaleY(0.965f);
                backPeekIv.setTranslationX(-dir * dp(26));
                backPeekScrim.animate().cancel();
                backPeekScrim.setAlpha(theme.dark ? 0.36f : 0.22f);
                backPeekScrim.setVisibility(View.VISIBLE);
                backRevealUnderlay = backPeekIv;
            }
            preparePredictiveCardView(explorerListContainer, fromLeftEdge);
        } else if (backAnimTarget == storageScreen || backAnimTarget == settingsCtrl.getSettingsScreen()) {
            mainStage.animate().cancel();
            mainStage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            int mw = mainStage.getWidth();
            int mh = mainStage.getHeight();
            if (mw > 0 && mh > 0) {
                mainStage.setPivotX(mw * 0.5f);
                mainStage.setPivotY(mh * 0.5f);
            }
            mainStage.setScaleX(0.965f);
            mainStage.setScaleY(0.965f);
            mainStage.setTranslationX(-dir * dp(22));
            backRevealUnderlay = mainStage;
            preparePredictiveCardView(backAnimTarget, fromLeftEdge);
        } else if (backAnimTarget == modalCard) {
            modalCard.animate().cancel();
            modalOverlay.animate().cancel();
            modalCard.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            if (modalCard.getWidth() > 0 && modalCard.getHeight() > 0) {
                if (isLandscapeModal()) {
                    modalCard.setPivotX(modalCard.getWidth());
                    modalCard.setPivotY(modalCard.getHeight() * 0.5f);
                } else {
                    modalCard.setPivotX(modalCard.getWidth() * 0.5f);
                    modalCard.setPivotY(modalCard.getHeight());
                }
            }
        }
    }

    private void onPredictiveBackProgressed(float progress, float touchY, boolean fromLeftEdge) {
        if (backAnimTarget == null) return;
        float p = Math.max(0f, Math.min(1f, progress));
        float eased = 1f - (1f - p) * (1f - p);
        backSwipeFromLeft = fromLeftEdge;

        if (backAnimTarget == modalCard) {
            if (isLandscapeModal()) {
                modalCard.setTranslationX(eased * dp(44));
            } else {
                modalCard.setTranslationY(eased * dp(44));
            }
            float s = 1f - (eased * 0.04f);
            modalCard.setScaleX(s);
            modalCard.setScaleY(s);
            modalOverlay.setAlpha(1f - (eased * 0.30f));
            return;
        }

        float dir = fromLeftEdge ? 1f : -1f;
        int w = backAnimTarget.getWidth();
        float scale = 1f - (eased * 0.10f);
        float tx = dir * eased * Math.max(dp(44), w * 0.14f);
        float maxDy = dp(22);
        float ty = Math.max(-maxDy, Math.min(maxDy, (touchY - backStartTouchY) * 0.08f));

        backAnimTarget.setScaleX(scale);
        backAnimTarget.setScaleY(scale);
        backAnimTarget.setTranslationX(tx);
        backAnimTarget.setTranslationY(ty);

        float radius = dp(24) * Math.min(1f, eased * 2.4f);
        if (backOutlineProvider.setRadiusPx(radius)) {
            backAnimTarget.invalidateOutline();
        }

        if (backRevealUnderlay != null) {
            float underScale = 0.965f + (eased * 0.035f);
            float underShift = (backRevealUnderlay == backPeekIv ? dp(26) : dp(22));
            backRevealUnderlay.setScaleX(underScale);
            backRevealUnderlay.setScaleY(underScale);
            backRevealUnderlay.setTranslationX(-dir * (1f - eased) * underShift);
            if (backRevealUnderlay == backPeekIv) {
                float maxScrim = theme.dark ? 0.36f : 0.22f;
                backPeekScrim.setAlpha(maxScrim * (1f - eased));
            }
        }
    }

    private void onPredictiveBackCancelled() {
        resetPredictiveBackTarget(true);
    }

    private void onPredictiveBackInvoked() {
        View target = backAnimTarget;
        View underlay = backRevealUnderlay;
        boolean fromLeft = backSwipeFromLeft;
        backAnimTarget = null;
        backRevealUnderlay = null;

        if (target == explorerListContainer) {
            final int token = ++predictiveCommitToken;
            final boolean hasPeek = (underlay == backPeekIv && backPeekIv.getVisibility() == View.VISIBLE);
            predictiveExitAnimRunning = true;
            predictiveAwaitingReveal = true;
            predictiveHasPeek = hasPeek;
            predictivePendingItems = null;
            predictivePendingResetScroll = false;

            float dir = fromLeft ? 1f : -1f;
            float exitX = dir * Math.max(dp(120), explorerListContainer.getWidth() * 0.36f);

            if (hasPeek) {
                backPeekIv.animate()
                        .translationX(0f).scaleX(1f).scaleY(1f)
                        .setDuration(145L)
                        .setInterpolator(UiKit.EASE_OUT)
                        .start();
                backPeekScrim.animate()
                        .alpha(0f)
                        .setDuration(145L)
                        .setInterpolator(UiKit.EASE_OUT)
                        .start();
            }

            explorerListContainer.animate().cancel();
            explorerListContainer.animate()
                    .translationX(exitX)
                    .scaleX(0.86f)
                    .scaleY(0.86f)
                    .alpha(0f)
                    .setDuration(150L)
                    .setInterpolator(UiKit.EASE_OUT)
                    .withEndAction(() -> {
                        if (token != predictiveCommitToken) return;
                        predictiveExitAnimRunning = false;
                        if (predictivePendingItems != null) {
                            List<FileItem> deferred = predictivePendingItems;
                            boolean deferredReset = predictivePendingResetScroll;
                            predictivePendingItems = null;
                            predictivePendingResetScroll = false;
                            applyDirectoryListingResult(deferred, deferredReset, token, true);
                        }
                    })
                    .start();

            if (predictiveFailsafeRunnable != null) mainHandler.removeCallbacks(predictiveFailsafeRunnable);
            predictiveFailsafeRunnable = () -> {
                if (token != predictiveCommitToken) return;
                predictiveExitAnimRunning = false;
                if (predictivePendingItems != null) {
                    List<FileItem> deferred = predictivePendingItems;
                    boolean deferredReset = predictivePendingResetScroll;
                    predictivePendingItems = null;
                    predictivePendingResetScroll = false;
                    applyDirectoryListingResult(deferred, deferredReset, token, true);
                } else {
                    revealExplorerAfterPredictiveCommit(token);
                }
            };
            mainHandler.postDelayed(predictiveFailsafeRunnable, 420L);

            handleInternalBack();
            syncBackCallbackState();
            return;
        }

        if (target == storageScreen && storageOpen) {
            resetMainStageUnderlay(true);
            closeStorageScreenFromPredictiveBack(fromLeft, () -> cleanupPredictiveCardView(storageScreen));
            syncBackCallbackState();
            return;
        }

        if (target != null && target == settingsCtrl.getSettingsScreen() && settingsCtrl.isSettingsOpen()) {
            resetMainStageUnderlay(true);
            settingsCtrl.closeSettingsFromPredictiveBack(fromLeft, () -> cleanupPredictiveCardView(target));
            syncBackCallbackState();
            return;
        }

        if (target == modalCard && modalOpen) {
            modalCard.setLayerType(View.LAYER_TYPE_NONE, null);
            closeModal();
            syncBackCallbackState();
            return;
        }

        handleInternalBack();
        syncBackCallbackState();
    }

    private void revealExplorerAfterPredictiveCommit(int token) {
        if (token != predictiveCommitToken) return;
        if (predictiveFailsafeRunnable != null) {
            mainHandler.removeCallbacks(predictiveFailsafeRunnable);
            predictiveFailsafeRunnable = null;
        }
        boolean hadPeek = predictiveHasPeek;
        predictiveHasPeek = false;
        predictiveAwaitingReveal = false;
        cleanupPredictiveCardView(explorerListContainer);
        if (hadPeek) {
            hideBackPeekUnderlay();
        } else {
            explorerListContainer.setAlpha(0f);
            explorerListContainer.animate()
                    .alpha(1f)
                    .setDuration(110L)
                    .setInterpolator(UiKit.EASE_OUT)
                    .start();
        }
    }

    private void resetPredictiveBackTarget(boolean animate) {
        View target = backAnimTarget;
        View underlay = backRevealUnderlay;
        backAnimTarget = null;
        backRevealUnderlay = null;
        if (target == null) return;

        if (target == modalCard) {
            target.animate().cancel();
            modalOverlay.animate().cancel();
            if (animate) {
                modalOverlay.animate().alpha(1f).setDuration(160L).setInterpolator(UiKit.EASE_OUT).start();
                target.animate()
                        .translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setDuration(170L)
                        .setInterpolator(UiKit.EASE_OUT)
                        .withEndAction(() -> target.setLayerType(View.LAYER_TYPE_NONE, null))
                        .start();
            } else {
                modalOverlay.setAlpha(1f);
                target.setTranslationX(0f);
                target.setTranslationY(0f);
                target.setScaleX(1f);
                target.setScaleY(1f);
                target.setLayerType(View.LAYER_TYPE_NONE, null);
            }
            return;
        }

        target.animate().cancel();
        if (animate) {
            if (underlay == backPeekIv) {
                float dir = backSwipeFromLeft ? 1f : -1f;
                backPeekIv.animate()
                        .translationX(-dir * dp(26)).scaleX(0.965f).scaleY(0.965f)
                        .setDuration(170L)
                        .setInterpolator(UiKit.EASE_OUT)
                        .start();
                backPeekScrim.animate()
                        .alpha(theme.dark ? 0.36f : 0.22f)
                        .setDuration(170L)
                        .start();
            } else if (underlay == mainStage) {
                resetMainStageUnderlay(true);
            }
            target.animate()
                    .translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(UiKit.EASE_OUT)
                    .withEndAction(() -> {
                        cleanupPredictiveCardView(target);
                        if (underlay == backPeekIv) hideBackPeekUnderlay();
                    })
                    .start();
        } else {
            cleanupPredictiveCardView(target);
            if (underlay == backPeekIv) {
                hideBackPeekUnderlay();
            } else if (underlay == mainStage) {
                resetMainStageUnderlay(false);
            }
        }
    }

    private static final class PredictiveBackApi33 {
        static Object create(MainActivity activity) {
            return (OnBackInvokedCallback) activity::onPredictiveBackInvoked;
        }

        static void register(Activity activity, Object callback) {
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, (OnBackInvokedCallback) callback);
        }

        static void unregister(Activity activity, Object callback) {
            activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (OnBackInvokedCallback) callback);
        }
    }

    private static final class PredictiveBackApi34 {
        static Object create(MainActivity activity) {
            return new OnBackAnimationCallback() {
                @Override
                public void onBackStarted(BackEvent backEvent) {
                    boolean fromLeft = backEvent.getSwipeEdge() == BackEvent.EDGE_LEFT;
                    activity.onPredictiveBackStarted(backEvent.getTouchY(), fromLeft);
                }

                @Override
                public void onBackProgressed(BackEvent backEvent) {
                    boolean fromLeft = backEvent.getSwipeEdge() == BackEvent.EDGE_LEFT;
                    activity.onPredictiveBackProgressed(
                            backEvent.getProgress(), backEvent.getTouchY(), fromLeft);
                }

                @Override
                public void onBackCancelled() {
                    activity.onPredictiveBackCancelled();
                }

                @Override
                public void onBackInvoked() {
                    activity.onPredictiveBackInvoked();
                }
            };
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!handleInternalBack()) {
            super.onBackPressed();
        }
    }

    // ============================================================
    // UI HELPERS
    // ============================================================
    private void showToast(String msg) {
        toastTv.setText(msg);
        toastTv.animate().cancel();
        toastTv.animate().withEndAction(null);
        toastTv.setAlpha(0f);
        toastTv.setTranslationY(-dp(8));
        toastTv.setVisibility(View.VISIBLE);
        toastTv.animate().alpha(1f).translationY(0f).setDuration(180).start();
        if (pendingToastHide != null) mainHandler.removeCallbacks(pendingToastHide);
        pendingToastHide = () -> toastTv.animate()
                .alpha(0f).translationY(-dp(6)).setDuration(180)
                .withEndAction(() -> toastTv.setVisibility(View.GONE))
                .start();
        mainHandler.postDelayed(pendingToastHide, 2300);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) focus = searchInput;
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    private void showKeyboard(View target) {
        if (target == null) return;
        target.requestFocus();
        target.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT);
        }, 60);
    }

    private int dp(float v) {
        return ThemePalette.dp(this, v);
    }
}
