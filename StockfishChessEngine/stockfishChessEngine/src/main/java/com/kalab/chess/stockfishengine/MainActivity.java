package com.kalab.chess.stockfishengine;

import org.stockfishchess.engine.R;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Html;
import android.text.format.Formatter;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

	private static final String PREFS_NAME = "stockfish_prefs";
	private static final String KEY_WELCOME_SHOWN = "welcome_shown";
	private static final String KEY_LAST_STABLE_RELEASE = "last_stable_release_tag";
	private static final String KEY_LAST_PRERELEASE = "last_prerelease_tag";
	private static final String KEY_IGNORE_PRERELEASES = "ignore_prereleases";
	private static final String KEY_LAST_BLOG_ID = "last_blog_id";
	private static final String KEY_CACHED_GUI_APPS_JSON = "cached_gui_apps_json";

	private static final String GUI_APPS_URL = "https://stockfishchess.org/api/android-guis.json";
	private static final int REQUEST_CODE_INSTALL_PERMISSION = 1001;

	private static final int COLOR_CARD_BG = 0xFF242429;
	private static final int COLOR_GREEN = 0xFF43AD6A;
	private static final int COLOR_PURPLE = 0xFF7E57C2;
	private static final int COLOR_PURPLE_TEXT = 0xFFB39DDB;
	private static final int COLOR_RED = 0xFFC62828;
	private static final int COLOR_RED_TEXT = 0xFFEF9A9A;

	private final ExecutorService executor = Executors.newFixedThreadPool(3);
	private final Deque<InAppNotification> notificationQueue = new ArrayDeque<>();
	private Dialog activeDialog;
	private DialogKind activeDialogKind = DialogKind.NONE;
	private boolean isDestroying = false;
	private boolean isResumed = false;

	private enum DialogKind { NONE, PROGRESS, PERMISSION, CONFIRMATION, NOTIFICATION }
	private UpdateCoordinator updateCoordinator;
	private final UpdateCoordinator.Listener updateListener = new UpdateCoordinator.Listener() {
		@Override public void onUpdate() { syncUpdateUi(); }
		@Override public void onResult(boolean isError, String title, String message) {
			if (isActivityGone()) {
				return;
			}
			dismissUpdateDialog();
			if (isError) {
				showUpdateError(message);
			} else {
				showInfoNotification(title, message);
			}
		}
	};

	private LinearLayout containerGuiApps;
	private List<GuiAppItem> currentGuiApps = new ArrayList<>();

	private ProgressBar progressReleases;
	private TextView txtReleasesError;
	private Button btnRetryReleases;
	private Button btnRefreshReleases;
	private LinearLayout containerReleases;

	private ProgressBar progressBlog;
	private TextView txtBlogError;
	private Button btnRetryBlog;
	private Button btnRefreshBlog;
	private LinearLayout containerBlog;

	private interface FeedFetcher<T> {
		List<T> fetch() throws Exception;
	}

	private interface FeedCallback<T> {
		void onLoaded(List<T> items);
	}

	private enum NotificationType {
		GREEN,
		PURPLE,
		RED
	}

	private static class InAppNotification {
		final NotificationType type;
		final String title;
		final String message;
		final String primaryLabel;
		final Runnable onPrimary;
		final String secondaryLabel;
		final Runnable onSecondary;
		final Runnable onCancel;

		InAppNotification(NotificationType type, String title, String message,
						  String primaryLabel, Runnable onPrimary,
						  String secondaryLabel, Runnable onSecondary,
						  Runnable onCancel) {
			this.type = type;
			this.title = title;
			this.message = message;
			this.primaryLabel = primaryLabel;
			this.onPrimary = onPrimary;
			this.secondaryLabel = secondaryLabel;
			this.onSecondary = onSecondary;
			this.onCancel = onCancel;
		}
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_main);

		updateCoordinator = UpdateCoordinator.getInstance(this);

		// Installed version display
		TextView txtInstalledVersion = findViewById(R.id.txtInstalledVersion);
		String versionName = getInstalledVersionName();
		if (versionName != null && !versionName.isEmpty()) {
			txtInstalledVersion.setText("Version: " + versionName);
			txtInstalledVersion.setVisibility(View.VISIBLE);
		}

		// Chess GUI container
		containerGuiApps = findViewById(R.id.containerGuiApps);

		// Release elements
		progressReleases = findViewById(R.id.progressReleases);
		txtReleasesError = findViewById(R.id.txtReleasesError);
		btnRetryReleases = findViewById(R.id.btnRetryReleases);
		btnRefreshReleases = findViewById(R.id.btnRefreshReleases);
		containerReleases = findViewById(R.id.containerReleases);

		// Blog elements
		progressBlog = findViewById(R.id.progressBlog);
		txtBlogError = findViewById(R.id.txtBlogError);
		btnRetryBlog = findViewById(R.id.btnRetryBlog);
		btnRefreshBlog = findViewById(R.id.btnRefreshBlog);
		containerBlog = findViewById(R.id.containerBlog);

		// Chess GUI & Official Resource Buttons
		bindUrlButton(R.id.btnWikiMobile, "https://official-stockfish.github.io/docs/stockfish-wiki/Download-and-usage.html#mobile");
		bindUrlButton(R.id.btnDocs, "https://official-stockfish.github.io/docs/");
		bindUrlButton(R.id.btnDiscord, "https://discord.gg/GWDRS3kU6R");
		bindUrlButton(R.id.btnLicense, "https://github.com/official-stockfish/Stockfish/blob/master/Copying.txt");
		bindUrlButton(R.id.btnGitHub, "https://github.com/official-stockfish/Stockfish");
		bindUrlButton(R.id.btnBluesky, "https://bsky.app/profile/stockfishchess.org");
		bindUrlButton(R.id.btnTwitter, "https://x.com/stockfishchess");

		btnRetryReleases.setOnClickListener(v -> startFetchReleases());
		btnRefreshReleases.setOnClickListener(v -> startFetchReleases());
		btnRetryBlog.setOnClickListener(v -> startFetchBlog());
		btnRefreshBlog.setOnClickListener(v -> startFetchBlog());

		renderGuiApps(loadInitialGuiApps());

		maybeShowWelcomeNotification();

		// Start async loading tasks
		startFetchGuiApps();
		startFetchReleases();
		startFetchBlog();
	}

	@Override
	protected void onStart() {
		super.onStart();
		updateCoordinator.attach(updateListener);
	}

	@Override
	protected void onResume() {
		super.onResume();
		isResumed = true;
		updateCoordinator.onHostResumed(ApkUpdater.canRequestPackageInstalls(this));
		syncUpdateUi();
	}

	@Override
	protected void onPause() {
		isResumed = false;
		super.onPause();
	}

	@Override
	protected void onStop() {
		updateCoordinator.detach(updateListener);
		super.onStop();
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == REQUEST_CODE_INSTALL_PERMISSION && !isActivityGone()) {
			updateCoordinator.onPermissionReturned(ApkUpdater.canRequestPackageInstalls(this));
			syncUpdateUi();
		}
	}

	@Override
	protected void onDestroy() {
		isDestroying = true;
		if (isFinishing() && !isChangingConfigurations()) {
			updateCoordinator.cancelDownload();
		}
		updateCoordinator.detach(updateListener);
		notificationQueue.clear();
		dismissActiveDialog();
		super.onDestroy();
		executor.shutdown();
	}

	private void dismissActiveDialog() {
		if (activeDialog != null) {
			dismissDialog(activeDialog);
		}
	}

	private void dismissDialog(Dialog dialog) {
		if (activeDialog == dialog) {
			activeDialog = null;
			activeDialogKind = DialogKind.NONE;
		}
		dialog.setOnDismissListener(null);
		if (dialog.isShowing()) {
			dialog.dismiss();
		}
	}

	private boolean isActivityGone() {
		return isDestroying || isFinishing() || isDestroyed();
	}

	private String getInstalledVersionName() {
		try {
			PackageInfo packageInfo = ApkUpdater.getPackageInfoCompat(
					getPackageManager(), getPackageName(), 0);
			return packageInfo.versionName;
		} catch (PackageManager.NameNotFoundException e) {
			Log.w("MainActivity", "Failed to read installed version name", e);
			return null;
		}
	}

	private void bindUrlButton(int viewId, String url) {
		findViewById(viewId).setOnClickListener(v -> openUrl(url));
	}

	private void openUrl(String url) {
		if (!UrlPolicy.isAllowedHttpsUrl(url)) {
			Log.w("MainActivity", "Blocked external URL: scheme or host not allowed");
			return;
		}
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Log.w("MainActivity", "No app available to open external URL", e);
		}
	}

	private String resolveBlogLink(String link) {
		if (link == null) {
			return "";
		}
		if (link.startsWith("/")) {
			return "https://stockfishchess.org" + link;
		}
		return link;
	}

	private int dpToPx(int dp) {
		float density = getResources().getDisplayMetrics().density;
		return Math.round(dp * density);
	}

	private LayerDrawable createCardBackground(int accentColor) {
		float outerRadius = dpToPx(16);
		int sideStroke = dpToPx(2);
		int topBarHeight = dpToPx(6);
		float innerTopRadius = dpToPx(10);
		float innerBottomRadius = dpToPx(14);

		GradientDrawable outerBg = new GradientDrawable();
		outerBg.setShape(GradientDrawable.RECTANGLE);
		outerBg.setColor(accentColor);
		outerBg.setCornerRadius(outerRadius);

		GradientDrawable innerBg = new GradientDrawable();
		innerBg.setShape(GradientDrawable.RECTANGLE);
		innerBg.setColor(COLOR_CARD_BG);
		innerBg.setCornerRadii(new float[]{
				innerTopRadius, innerTopRadius,
				innerTopRadius, innerTopRadius,
				innerBottomRadius, innerBottomRadius,
				innerBottomRadius, innerBottomRadius
		});

		LayerDrawable cardBg = new LayerDrawable(new Drawable[]{outerBg, innerBg});
		cardBg.setLayerInset(1, sideStroke, topBarHeight, sideStroke, sideStroke);
		return cardBg;
	}

	private void configureModalWindow(Dialog dialog) {
		Window window = dialog.getWindow();
		if (window != null) {
			window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
			window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			WindowManager.LayoutParams params = window.getAttributes();
			params.dimAmount = 0.65f;
			params.gravity = Gravity.CENTER;
			int screenWidth = getResources().getDisplayMetrics().widthPixels;
			params.width = Math.min(Math.round(screenWidth * 0.9f), dpToPx(380));
			params.height = WindowManager.LayoutParams.WRAP_CONTENT;
			window.setAttributes(params);
		}
	}

	private void startApkUpdate(final ReleaseItem release, final AssetItem apkAsset) {
		if (isActivityGone()) {
			return;
		}
		updateCoordinator.startUpdate(release, apkAsset);
		syncUpdateUi();
	}

	private void dismissUpdateDialog() {
		if (activeDialogKind == DialogKind.PROGRESS
				|| activeDialogKind == DialogKind.PERMISSION
				|| activeDialogKind == DialogKind.CONFIRMATION) {
			dismissActiveDialog();
		}
	}

	private void syncUpdateUi() {
		if (isActivityGone()) {
			return;
		}
		UpdateCoordinator.Phase phase;
		String releaseName, versionName;
		boolean prerelease, awaitingPerm, sessionRestored, confirmLaunched;
		long bytesRead, totalBytes;
		int sessionId;
		Intent confirmIntent;
		synchronized (updateCoordinator) {
			phase = updateCoordinator.phase;
			releaseName = updateCoordinator.releaseName;
			prerelease = updateCoordinator.prerelease;
			bytesRead = updateCoordinator.bytesRead;
			totalBytes = updateCoordinator.totalBytes;
			versionName = updateCoordinator.versionName;
			awaitingPerm = updateCoordinator.awaitingPermResult;
			sessionId = updateCoordinator.activeSessionId;
			sessionRestored = updateCoordinator.sessionRestored;
			confirmIntent = updateCoordinator.confirmIntent;
			confirmLaunched = updateCoordinator.confirmLaunched;
		}

		if (phase == UpdateCoordinator.Phase.IDLE) {
			dismissUpdateDialog();
			if (activeDialog == null) {
				showNextNotification();
			}
		} else if (phase == UpdateCoordinator.Phase.AWAITING_PERMISSION) {
			if (awaitingPerm) {
				if (activeDialogKind == DialogKind.PERMISSION) {
					dismissActiveDialog();
				}
			} else if (activeDialogKind != DialogKind.PERMISSION) {
				showUpdateActionDialog(DialogKind.PERMISSION, prerelease, "Allow App Installs",
						"Android requires permission for Stockfish to install downloaded updates. Enable \"Allow from this source\" and return here to finish updating.",
						"Open Settings", () -> {
							if (updateCoordinator.markOpeningSettings()) {
								ApkUpdater.requestInstallPermission(MainActivity.this, REQUEST_CODE_INSTALL_PERMISSION);
							} else {
								updateCoordinator.attach(updateListener);
							}
						},
						() -> { updateCoordinator.cancelPendingPermission(); syncUpdateUi(); });
			}
		} else if (phase == UpdateCoordinator.Phase.AWAITING_CONFIRMATION && confirmIntent != null) {
			if (!confirmLaunched && isResumed) {
				Intent intent = updateCoordinator.claimConfirmLaunch(sessionId);
				if (intent != null) {
					dismissUpdateDialog();
					launchConfirmation(sessionId, intent);
				}
			} else if (confirmLaunched && activeDialogKind != DialogKind.CONFIRMATION) {
				showUpdateActionDialog(DialogKind.CONFIRMATION, prerelease, "Confirm Update",
						"Stockfish is ready to finish installing. Open the installer prompt to continue.",
						"Continue", () -> launchConfirmation(sessionId, confirmIntent),
						() -> { updateCoordinator.cancelSession(sessionId); syncUpdateUi(); });
			} else if (!confirmLaunched) {
				showProgressDialog(phase, releaseName, prerelease, bytesRead, totalBytes, versionName, sessionId, false);
			}
		} else {
			showProgressDialog(phase, releaseName, prerelease, bytesRead, totalBytes, versionName, sessionId, sessionRestored);
		}
	}

	private void launchConfirmation(int sessionId, Intent intent) {
		try {
			startActivity(intent);
		} catch (Exception e) {
			Log.e("MainActivity", "Failed to launch installer confirmation", e);
			updateCoordinator.onConfirmLaunchFailed(sessionId);
		}
	}

	private void showProgressDialog(UpdateCoordinator.Phase phase, String releaseName, boolean prerelease,
									long bytesRead, long totalBytes, String versionName,
									int sessionId, boolean sessionRestored) {
		Dialog d = activeDialogKind == DialogKind.PROGRESS && activeDialog != null ? activeDialog : null;
		if (d == null) {
			dismissActiveDialog();
			d = new Dialog(this);
			d.requestWindowFeature(Window.FEATURE_NO_TITLE);
			d.setContentView(R.layout.dialog_update_progress);
			d.setCancelable(false);
			d.setCanceledOnTouchOutside(false);
			configureModalWindow(d);
			activeDialog = d;
			activeDialogKind = DialogKind.PROGRESS;
			d.show();
		}
		View card = d.findViewById(R.id.updateProgressCard);
		TextView txtTitle = d.findViewById(R.id.txtUpdateTitle);
		TextView txtStatus = d.findViewById(R.id.txtUpdateStatus);
		ProgressBar bar = d.findViewById(R.id.progressUpdate);
		TextView txtDetail = d.findViewById(R.id.txtUpdateDetail);
		Button btnCancel = d.findViewById(R.id.btnUpdateCancel);

		int accent = prerelease ? COLOR_PURPLE : COLOR_GREEN;
		if (!Integer.valueOf(accent).equals(card.getTag())) {
			card.setTag(accent);
			card.setBackground(createCardBackground(accent));
			txtTitle.setTextColor(prerelease ? COLOR_PURPLE_TEXT : COLOR_GREEN);
			bar.setProgressTintList(ColorStateList.valueOf(accent));
		}
		txtTitle.setText(releaseName.isEmpty() ? "Updating Stockfish" : "Updating to " + releaseName);
		if (phase == UpdateCoordinator.Phase.DOWNLOADING) {
			txtStatus.setText("Downloading update...");
			if (totalBytes > 0) {
				int pct = (int) Math.min(100L, (bytesRead * 100L) / totalBytes);
				bar.setIndeterminate(false);
				bar.setProgress(pct);
				txtDetail.setText(pct + "% • " + Formatter.formatFileSize(this, bytesRead)
						+ " / " + Formatter.formatFileSize(this, totalBytes));
			} else {
				bar.setIndeterminate(true);
				txtDetail.setText(bytesRead > 0 ? Formatter.formatFileSize(this, bytesRead) : "Starting download...");
			}
			btnCancel.setEnabled(true);
			btnCancel.setOnClickListener(v -> { updateCoordinator.cancelDownload(); syncUpdateUi(); });
		} else {
			bar.setIndeterminate(true);
			txtStatus.setText(phase == UpdateCoordinator.Phase.VERIFYING
					? "Verifying checksum and signature..."
					: (phase == UpdateCoordinator.Phase.AWAITING_CONFIRMATION
						? "Waiting for installer confirmation..."
						: (sessionRestored ? "An update installation is still pending." : "Starting installer...")));
			txtDetail.setText(phase == UpdateCoordinator.Phase.VERIFYING ? "" : versionName);
			btnCancel.setEnabled(phase == UpdateCoordinator.Phase.INSTALLING && sessionRestored);
			btnCancel.setOnClickListener(btnCancel.isEnabled()
					? v -> { updateCoordinator.cancelSession(sessionId); syncUpdateUi(); }
					: null);
		}
	}

	private void showUpdateActionDialog(DialogKind kind, boolean prerelease, String title, String message,
										String primaryLabel, Runnable onPrimary, Runnable onCancel) {
		dismissActiveDialog();
		final Dialog dialog = new Dialog(this);
		dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
		dialog.setContentView(R.layout.dialog_notification);
		dialog.setCancelable(true);
		dialog.setCanceledOnTouchOutside(true);
		configureModalWindow(dialog);
		dialog.findViewById(R.id.notificationCard).setBackground(createCardBackground(prerelease ? COLOR_PURPLE : COLOR_GREEN));
		TextView txtTitle = dialog.findViewById(R.id.txtNotificationTitle);
		txtTitle.setText(title);
		txtTitle.setTextColor(prerelease ? COLOR_PURPLE_TEXT : COLOR_GREEN);
		((TextView) dialog.findViewById(R.id.txtNotificationMessage)).setText(message);
		final boolean[] handled = {false};
		Button btnPrimary = dialog.findViewById(R.id.btnNotificationPrimary);
		btnPrimary.setText(primaryLabel);
		btnPrimary.setBackgroundResource(prerelease ? R.drawable.button_purple : R.drawable.button_primary);
		btnPrimary.setOnClickListener(v -> { handled[0] = true; dismissDialog(dialog); onPrimary.run(); });
		Button btnSecondary = dialog.findViewById(R.id.btnNotificationSecondary);
		btnSecondary.setVisibility(View.VISIBLE);
		btnSecondary.setText("Cancel");
		btnSecondary.setOnClickListener(v -> { handled[0] = true; dismissDialog(dialog); onCancel.run(); });
		dialog.setOnDismissListener(d -> {
			if (activeDialog == dialog) {
				activeDialog = null;
				activeDialogKind = DialogKind.NONE;
			}
			if (!handled[0]) {
				onCancel.run();
			}
		});
		activeDialog = dialog;
		activeDialogKind = kind;
		dialog.show();
	}

	private void showInfoNotification(String title, String message) {
		enqueueNotificationFirst(new InAppNotification(
				NotificationType.GREEN,
				title,
				message,
				"OK",
				null,
				null,
				null,
				null
		));
	}

	private void showUpdateError(String message) {
		enqueueNotificationFirst(new InAppNotification(
				NotificationType.RED,
				"Update Failed",
				message,
				"OK",
				null,
				null,
				null,
				null
		));
	}

	private List<GuiAppItem> loadInitialGuiApps() {
		SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
		String cachedJson = prefs.getString(KEY_CACHED_GUI_APPS_JSON, null);
		if (cachedJson != null) {
			List<GuiAppItem> cachedApps = StockfishFeedParser.parseGuiAppsJson(cachedJson);
			if (!cachedApps.isEmpty()) {
				return cachedApps;
			}
		}
		return new ArrayList<>();
	}

	private void startFetchGuiApps() {
		executor.execute(() -> {
			try {
				String json = StockfishFeedParser.fetchUrl(GUI_APPS_URL);
				List<GuiAppItem> apps = StockfishFeedParser.parseGuiAppsJson(json);
				if (apps.isEmpty()) {
					Log.w("MainActivity", "Remote GUI apps list was empty or invalid; keeping current list");
					return;
				}
				runOnUiThread(() -> {
					if (isActivityGone()) {
						return;
					}
					SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
					String cachedJson = prefs.getString(KEY_CACHED_GUI_APPS_JSON, null);
					if (!json.equals(cachedJson)) {
						prefs.edit().putString(KEY_CACHED_GUI_APPS_JSON, json).apply();
					}
					if (!sameGuiApps(currentGuiApps, apps)) {
						renderGuiApps(apps);
					}
				});
			} catch (Exception e) {
				Log.w("MainActivity", "Error loading recommended GUI apps; keeping current list", e);
			}
		});
	}

	private boolean sameGuiApps(List<GuiAppItem> a, List<GuiAppItem> b) {
		if (a.size() != b.size()) {
			return false;
		}
		for (int i = 0; i < a.size(); i++) {
			if (!a.get(i).label.equals(b.get(i).label) || !a.get(i).url.equals(b.get(i).url)) {
				return false;
			}
		}
		return true;
	}

	private LinearLayout.LayoutParams matchWrapParams(int topDp, int bottomDp) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		params.setMargins(0, dpToPx(topDp), 0, dpToPx(bottomDp));
		return params;
	}

	private LinearLayout createItemCard() {
		LinearLayout card = new LinearLayout(this);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setLayoutParams(matchWrapParams(0, 12));
		card.setBackgroundResource(R.drawable.item_card_bg);
		int pad = dpToPx(12);
		card.setPadding(pad, pad, pad, pad);
		return card;
	}

	private TextView createTextView(String text, int color, int sizeSp, boolean bold,
									LinearLayout.LayoutParams params) {
		TextView view = new TextView(this);
		view.setText(text);
		view.setTextColor(color);
		view.setTextSize(sizeSp);
		if (bold) {
			view.setTypeface(null, android.graphics.Typeface.BOLD);
		}
		view.setLayoutParams(params);
		return view;
	}

	private Button createActionButton(String text, int bgRes, int textSizeSp, boolean bold,
									  int padHDp, int padVDp, int topDp, int bottomDp, String url) {
		Button button = new Button(this);
		button.setText(text);
		button.setAllCaps(false);
		button.setTextColor(0xFFFFFFFF);
		if (bold) {
			viewBold(button);
		}
		button.setTextSize(textSizeSp);
		int left = padHDp < 0 ? button.getPaddingLeft() : dpToPx(padHDp);
		int right = padHDp < 0 ? button.getPaddingRight() : dpToPx(padHDp);
		button.setPadding(left, dpToPx(padVDp), right, dpToPx(padVDp));
		button.setBackgroundResource(bgRes);
		button.setBackgroundTintList(null);
		button.setStateListAnimator(null);
		button.setLayoutParams(matchWrapParams(topDp, bottomDp));
		button.setOnClickListener(v -> openUrl(url));
		return button;
	}

	private void viewBold(Button button) {
		button.setTypeface(null, android.graphics.Typeface.BOLD);
	}

	private void renderGuiApps(List<GuiAppItem> apps) {
		currentGuiApps = new ArrayList<>(apps);
		containerGuiApps.removeAllViews();
		if (apps.isEmpty()) {
			containerGuiApps.setVisibility(View.GONE);
			return;
		}
		containerGuiApps.setVisibility(View.VISIBLE);
		for (final GuiAppItem app : apps) {
			containerGuiApps.addView(createActionButton(
					app.label, R.drawable.button_primary, 15, true, -1, 12, 0, 10, app.url));
		}
	}

	private <T> void loadFeedSection(ProgressBar progress, TextView txtError, Button btnRetry,
									 Button btnRefresh, LinearLayout container, String label,
									 FeedFetcher<T> fetcher, FeedCallback<T> onLoaded) {
		progress.setVisibility(View.VISIBLE);
		txtError.setVisibility(View.GONE);
		btnRetry.setVisibility(View.GONE);
		btnRefresh.setEnabled(false);
		container.removeAllViews();

		executor.execute(() -> {
			List<T> items = null;
			Exception error = null;
			try {
				items = fetcher.fetch();
			} catch (Exception e) {
				error = e;
				Log.e("MainActivity", "Error loading " + label, e);
			}
			List<T> result = items;
			Exception failure = error;
			runOnUiThread(() -> {
				if (isActivityGone()) {
					return;
				}
				progress.setVisibility(View.GONE);
				btnRefresh.setEnabled(true);
				if (failure != null || result == null || result.isEmpty()) {
					String detail = failure != null ? failure.getMessage() : null;
					txtError.setText(detail == null || detail.isEmpty()
							? "Unable to load " + label + "."
							: "Error loading " + label + ": " + detail);
					txtError.setVisibility(View.VISIBLE);
					btnRetry.setVisibility(View.VISIBLE);
				} else {
					onLoaded.onLoaded(result);
				}
			});
		});
	}

	private void startFetchReleases() {
		loadFeedSection(progressReleases, txtReleasesError, btnRetryReleases, btnRefreshReleases,
				containerReleases, "releases",
				() -> StockfishFeedParser.parseReleasesJson(
						StockfishFeedParser.fetchUrl("https://api.github.com/repos/official-stockfish/Stockfish/releases?per_page=2")),
				releases -> {
					for (ReleaseItem item : releases) {
						containerReleases.addView(createReleaseView(item));
					}
					checkNewReleaseNotifications(releases);
				});
	}

	private void startFetchBlog() {
		loadFeedSection(progressBlog, txtBlogError, btnRetryBlog, btnRefreshBlog,
				containerBlog, "blog posts",
				() -> StockfishFeedParser.parseBlogRss(
						StockfishFeedParser.fetchUrl("https://stockfishchess.org/blog/index.xml")),
				blogItems -> {
					containerBlog.addView(createBlogView(blogItems.get(0)));
					checkNewBlogNotification(blogItems);
				});
	}

	private static String displayAssetName(String name) {
		String prefix = "stockfish-android-";
		if (name != null && name.startsWith(prefix) && name.length() > prefix.length()) {
			return name.substring(prefix.length());
		}
		return name;
	}

	private View createReleaseView(final ReleaseItem item) {
		LinearLayout card = createItemCard();

		// Header block
		LinearLayout headerLayout = new LinearLayout(this);
		headerLayout.setOrientation(LinearLayout.HORIZONTAL);
		headerLayout.setLayoutParams(matchWrapParams(0, 0));
		headerLayout.addView(createTextView(
				item.name, COLOR_GREEN, 16, true,
				new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
		));

		if (item.prerelease) {
			TextView txtBadge = createTextView(
					"Pre-release", COLOR_PURPLE_TEXT, 12, true,
					new LinearLayout.LayoutParams(
							LinearLayout.LayoutParams.WRAP_CONTENT,
							LinearLayout.LayoutParams.WRAP_CONTENT
					)
			);
			txtBadge.setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2));
			GradientDrawable badgeBg = new GradientDrawable();
			badgeBg.setShape(GradientDrawable.RECTANGLE);
			badgeBg.setColor(0x337E57C2);
			badgeBg.setCornerRadius(dpToPx(4));
			txtBadge.setBackground(badgeBg);
			headerLayout.addView(txtBadge);
		}
		card.addView(headerLayout);

		// Published Date
		String dateToShow = item.publishedAt;
		if (dateToShow != null && dateToShow.length() >= 10) {
			dateToShow = dateToShow.substring(0, 10);
		}
		card.addView(createTextView("Published: " + dateToShow, 0xFF999999, 12, false, matchWrapParams(4, 8)));

		// Body info
		if (!item.body.isEmpty()) {
			String bodySnippet = item.body.trim();
			if (bodySnippet.length() > 200) {
				bodySnippet = bodySnippet.substring(0, 200) + "...";
			}
			card.addView(createTextView(bodySnippet, 0xFFCCCCCC, 14, false, matchWrapParams(0, 12)));
		}

		// In-app update button when a verifiable APK asset is present
		final AssetItem updateApk = ApkUpdater.findBestApkAsset(item);
		if (updateApk != null) {
			Button btnUpdate = createActionButton(
					"Update App (" + displayAssetName(updateApk.name) + ")",
					item.prerelease ? R.drawable.button_purple : R.drawable.button_primary,
					13, true, 8, 10, 0, 10, updateApk.browserDownloadUrl);
			btnUpdate.setOnClickListener(v -> startApkUpdate(item, updateApk));
			card.addView(btnUpdate);
		}

		// Quick Android download list
		if (!item.assets.isEmpty()) {
			card.addView(createTextView("Download Android Binaries:", 0xFFFFFFFF, 13, true, matchWrapParams(0, 6)));
			for (final AssetItem asset : item.assets) {
				card.addView(createActionButton(
						displayAssetName(asset.name), R.drawable.button_primary, 13, false,
						8, 8, 0, 6, asset.browserDownloadUrl));
			}
		}

		// View Release button
		card.addView(createActionButton(
				"View Release on GitHub", R.drawable.button_secondary, 13, false,
				8, 8, 6, 0, item.htmlUrl));

		return card;
	}

	private View createBlogView(final BlogItem item) {
		LinearLayout card = createItemCard();

		// Title
		card.addView(createTextView(item.title, 0xFFFFFFFF, 16, true, matchWrapParams(0, 0)));

		// Date
		card.addView(createTextView(item.pubDate, 0xFF999999, 12, false, matchWrapParams(4, 8)));

		// Snippet
		if (!item.description.isEmpty()) {
			CharSequence htmlParsed;
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				htmlParsed = Html.fromHtml(item.description, Html.FROM_HTML_MODE_LEGACY);
			} else {
				htmlParsed = Html.fromHtml(item.description);
			}

			String cleanText = htmlParsed.toString().trim();
			if (cleanText.length() > 180) {
				cleanText = cleanText.substring(0, 180) + "...";
			}
			card.addView(createTextView(cleanText, 0xFFCCCCCC, 14, false, matchWrapParams(0, 12)));
		}

		// Button to post
		card.addView(createActionButton(
				"Read Blog Post", R.drawable.button_secondary, 13, false,
				8, 8, 0, 0, resolveBlogLink(item.link)));

		return card;
	}

	private void enqueueNotification(InAppNotification notification) {
		notificationQueue.addLast(notification);
		showNextNotification();
	}

	private void enqueueNotificationFirst(InAppNotification notification) {
		notificationQueue.addFirst(notification);
		showNextNotification();
	}

	private void enqueueUrlNotification(NotificationType type, String title, String message,
										String primaryLabel, String url,
										String secondaryLabel, Runnable onSecondary) {
		enqueueNotification(new InAppNotification(
				type, title, message,
				primaryLabel, () -> openUrl(url),
				secondaryLabel, onSecondary,
				null
		));
	}

	private void bindNotificationButton(Button button, final Dialog dialog,
										final boolean[] buttonHandled, final Runnable action) {
		button.setOnClickListener(v -> {
			buttonHandled[0] = true;
			dismissDialog(dialog);
			if (action != null) {
				action.run();
			}
			if (!isDestroying && activeDialog == null) {
				showNextNotification();
			}
		});
	}

	private void showNextNotification() {
		if (isActivityGone() || activeDialog != null || notificationQueue.isEmpty()) {
			return;
		}

		final InAppNotification notification = notificationQueue.pollFirst();
		if (notification == null) {
			return;
		}

		final Dialog dialog = new Dialog(this);
		dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
		dialog.setContentView(R.layout.dialog_notification);
		dialog.setCancelable(true);
		dialog.setCanceledOnTouchOutside(true);

		configureModalWindow(dialog);

		int accentColor;
		int titleColor;
		int primaryButtonBg;
		switch (notification.type) {
			case RED:
				accentColor = COLOR_RED;
				titleColor = COLOR_RED_TEXT;
				primaryButtonBg = R.drawable.button_red;
				break;
			case PURPLE:
				accentColor = COLOR_PURPLE;
				titleColor = COLOR_PURPLE_TEXT;
				primaryButtonBg = R.drawable.button_purple;
				break;
			default:
				accentColor = COLOR_GREEN;
				titleColor = COLOR_GREEN;
				primaryButtonBg = R.drawable.button_primary;
				break;
		}
		View card = dialog.findViewById(R.id.notificationCard);
		card.setBackground(createCardBackground(accentColor));

		TextView txtTitle = dialog.findViewById(R.id.txtNotificationTitle);
		txtTitle.setText(notification.title);
		txtTitle.setTextColor(titleColor);

		TextView txtMessage = dialog.findViewById(R.id.txtNotificationMessage);
		txtMessage.setText(notification.message);

		final boolean[] buttonHandled = {false};

		Button btnPrimary = dialog.findViewById(R.id.btnNotificationPrimary);
		btnPrimary.setText(notification.primaryLabel);
		btnPrimary.setBackgroundResource(primaryButtonBg);
		bindNotificationButton(btnPrimary, dialog, buttonHandled, notification.onPrimary);

		Button btnSecondary = dialog.findViewById(R.id.btnNotificationSecondary);
		if (notification.secondaryLabel != null) {
			btnSecondary.setVisibility(View.VISIBLE);
			btnSecondary.setText(notification.secondaryLabel);
			bindNotificationButton(btnSecondary, dialog, buttonHandled, notification.onSecondary);
		} else {
			btnSecondary.setVisibility(View.GONE);
		}

		dialog.setOnDismissListener(d -> {
			if (activeDialog == dialog) {
				activeDialog = null;
				activeDialogKind = DialogKind.NONE;
			}
			if (!buttonHandled[0] && notification.onCancel != null) {
				notification.onCancel.run();
			}
			if (!isDestroying && activeDialog == null) {
				showNextNotification();
			}
		});

		activeDialog = dialog;
		activeDialogKind = DialogKind.NOTIFICATION;
		dialog.show();
	}

	private void maybeShowWelcomeNotification() {
		final SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
		if (prefs.getBoolean(KEY_WELCOME_SHOWN, false)) {
			return;
		}

		final Runnable markWelcomeShown = () -> prefs.edit().putBoolean(KEY_WELCOME_SHOWN, true).apply();

		enqueueNotification(new InAppNotification(
				NotificationType.GREEN,
				"Stockfish installed!",
				"Download a compatible app to use it.",
				"Got it",
				markWelcomeShown,
				null,
				null,
				markWelcomeShown
		));
	}

	private void enqueueReleaseNotification(NotificationType type, String title, String message,
											final ReleaseItem release,
											String secondaryLabel, Runnable onSecondary) {
		final AssetItem updateApk = ApkUpdater.findBestApkAsset(release);
		String primaryLabel = updateApk != null ? "Update" : "Download";
		Runnable onPrimary = () -> {
			if (updateApk != null) {
				startApkUpdate(release, updateApk);
			} else {
				openUrl(release.htmlUrl);
			}
		};
		enqueueNotification(new InAppNotification(
				type,
				title,
				message,
				primaryLabel,
				onPrimary,
				secondaryLabel,
				onSecondary,
				null
		));
	}

	private void enqueueStableReleaseNotification(final ReleaseItem release) {
		enqueueReleaseNotification(
				NotificationType.GREEN,
				"New Stockfish Release",
				"New version available: " + release.name,
				release,
				"Dismiss",
				null
		);
	}

	private void enqueuePrereleaseNotification(final ReleaseItem release) {
		enqueueReleaseNotification(
				NotificationType.PURPLE,
				"New Pre-release",
				"A new Stockfish pre-release is available: " + release.name,
				release,
				"Ignore",
				this::enqueueIgnorePrereleasesPrompt
		);
	}

	private void enqueueIgnorePrereleasesPrompt() {
		final SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
		enqueueNotificationFirst(new InAppNotification(
				NotificationType.PURPLE,
				"Ignore Pre-releases?",
				"Would you like to always ignore notifications for Stockfish pre-releases?",
				"Always Ignore",
				() -> prefs.edit().putBoolean(KEY_IGNORE_PRERELEASES, true).apply(),
				"Just This One",
				null,
				null
		));
	}

	private void seedReleaseBaselines(SharedPreferences prefs, ReleaseItem latestStable, ReleaseItem latestPrerelease) {
		SharedPreferences.Editor editor = prefs.edit();
		if (latestStable != null) {
			editor.putString(KEY_LAST_STABLE_RELEASE, latestStable.name);
		}
		if (latestPrerelease != null) {
			editor.putString(KEY_LAST_PRERELEASE, latestPrerelease.name);
		}
		if (latestStable != null || latestPrerelease != null) {
			editor.apply();
		}
	}

	private void checkNewReleaseNotifications(List<ReleaseItem> releases) {
		if (releases == null || releases.isEmpty()) {
			return;
		}

		ReleaseItem latestOverall = releases.get(0);
		ReleaseItem latestStable = null;
		ReleaseItem latestPrerelease = null;
		for (ReleaseItem item : releases) {
			if (item.name == null || item.name.isEmpty()) {
				continue;
			}
			if (item.prerelease) {
				if (latestPrerelease == null) {
					latestPrerelease = item;
				}
			} else {
				if (latestStable == null) {
					latestStable = item;
				}
			}
		}

		SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
		String storedStable = prefs.getString(KEY_LAST_STABLE_RELEASE, null);
		String storedPrerelease = prefs.getString(KEY_LAST_PRERELEASE, null);
		boolean ignorePrereleases = prefs.getBoolean(KEY_IGNORE_PRERELEASES, false);

		// First-ever launch: seed baselines silently so the user only sees the welcome notification.
		if (storedStable == null && storedPrerelease == null) {
			seedReleaseBaselines(prefs, latestStable, latestPrerelease);
			return;
		}

		// Steady state: track stable and pre-release versions independently.
		SharedPreferences.Editor editor = prefs.edit();
		boolean hasUpdates = false;
		boolean notifiedStable = false;
		if (latestStable != null && !latestStable.name.equals(storedStable)) {
			if (storedStable != null || latestStable == latestOverall) {
				enqueueStableReleaseNotification(latestStable);
				notifiedStable = true;
			}
			editor.putString(KEY_LAST_STABLE_RELEASE, latestStable.name);
			hasUpdates = true;
		}

		if (latestPrerelease != null && !latestPrerelease.name.equals(storedPrerelease)) {
			boolean isTopRelease = latestPrerelease == latestOverall;
			if (!ignorePrereleases && (!notifiedStable || isTopRelease)
					&& (storedPrerelease != null || isTopRelease)) {
				enqueuePrereleaseNotification(latestPrerelease);
			}
			editor.putString(KEY_LAST_PRERELEASE, latestPrerelease.name);
			hasUpdates = true;
		}

		if (hasUpdates) {
			editor.apply();
		}
	}

	private void checkNewBlogNotification(List<BlogItem> blogItems) {
		if (blogItems == null || blogItems.isEmpty()) {
			return;
		}
		BlogItem latest = blogItems.get(0);
		String latestId = (latest.link != null && !latest.link.isEmpty()) ? latest.link : latest.title;
		if (latestId == null || latestId.isEmpty()) {
			return;
		}

		SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
		String storedId = prefs.getString(KEY_LAST_BLOG_ID, null);
		if (storedId != null && !storedId.equals(latestId)) {
			enqueueUrlNotification(NotificationType.GREEN, "New Blog Post", latest.title,
					"Read", resolveBlogLink(latest.link), "Dismiss", null);
		}
		prefs.edit().putString(KEY_LAST_BLOG_ID, latestId).apply();
	}
}
