package com.kalab.chess.stockfishengine;

import org.stockfishchess.engine.R;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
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

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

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
	private static final String STATE_PENDING_INSTALL_APK = "pendingInstallApk";

	private static final int COLOR_CARD_BG = 0xFF242429;
	private static final int COLOR_GREEN = 0xFF43AD6A;
	private static final int COLOR_PURPLE = 0xFF7E57C2;
	private static final int COLOR_PURPLE_TEXT = 0xFFB39DDB;
	private static final int COLOR_RED = 0xFFC62828;
	private static final int COLOR_RED_TEXT = 0xFFEF9A9A;

	private final ExecutorService executor = Executors.newFixedThreadPool(3);
	private final Deque<InAppNotification> notificationQueue = new ArrayDeque<>();
	private Dialog activeDialog;
	private boolean isDestroying = false;

	private ApkUpdater.DownloadHandle activeDownload;
	private File pendingInstallApk;
	private boolean isInstalling = false;

	private final InstallResultReceiver.InstallListener installListener =
			new InstallResultReceiver.InstallListener() {
				@Override
				public void onUserActionRequired(final Intent confirmIntent) {
					runOnUiThread(() -> {
						if (isActivityGone()) {
							return;
						}
						dismissActiveDialog();
						try {
							startActivity(confirmIntent);
						} catch (Exception e) {
							Log.e("MainActivity", "Failed to launch installer confirmation", e);
							showUpdateError("Unable to open Android's installer prompt.");
						}
					});
				}

				@Override
				public void onInstallSuccess() {
					runOnUiThread(() -> {
						if (isActivityGone()) {
							return;
						}
						pendingInstallApk = null;
						dismissActiveDialog();
						showInfoNotification("Update Complete", "Stockfish has been updated.");
					});
				}

				@Override
				public void onInstallFailure(final String message) {
					runOnUiThread(() -> {
						if (isActivityGone()) {
							return;
						}
						pendingInstallApk = null;
						dismissActiveDialog();
						showUpdateError(message);
					});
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

		InstallResultReceiver.setListener(installListener);
		if (savedInstanceState == null) {
			ApkUpdater.cleanupUpdateCache(this);
		} else {
			// The system may recreate the activity (or restart the process) while the user is in
			// the "Allow from this source" settings screen; keep the verified APK waiting to install.
			String pendingPath = savedInstanceState.getString(STATE_PENDING_INSTALL_APK);
			if (pendingPath != null) {
				File pendingApk = new File(pendingPath);
				if (pendingApk.isFile()) {
					pendingInstallApk = pendingApk;
				}
			}
		}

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
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		// The activity is kept alive on rotation (see configChanges in the manifest) so that an
		// update download and its dialogs survive; resize the open dialog to the new screen width.
		if (activeDialog != null) {
			configureModalWindow(activeDialog);
		}
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (pendingInstallApk != null) {
			outState.putString(STATE_PENDING_INSTALL_APK, pendingInstallApk.getAbsolutePath());
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == REQUEST_CODE_INSTALL_PERMISSION) {
			if (isActivityGone() || isInstalling) {
				return;
			}
			if (pendingInstallApk != null && pendingInstallApk.exists()) {
				if (ApkUpdater.canRequestPackageInstalls(this)) {
					commitApkInstall(pendingInstallApk);
				} else {
					showInstallPermissionDialog(pendingInstallApk);
				}
			}
		}
	}

	@Override
	protected void onDestroy() {
		isDestroying = true;
		if (activeDownload != null) {
			activeDownload.cancel();
			activeDownload = null;
		}
		InstallResultReceiver.clearListener(installListener);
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
		if (activeDownload != null || isInstalling || isActivityGone()) {
			return;
		}
		dismissActiveDialog();

		final Dialog progressDialog = new Dialog(this);
		progressDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
		progressDialog.setContentView(R.layout.dialog_update_progress);
		progressDialog.setCancelable(false);
		progressDialog.setCanceledOnTouchOutside(false);
		configureModalWindow(progressDialog);

		View card = progressDialog.findViewById(R.id.updateProgressCard);
		int accentColor = release.prerelease ? COLOR_PURPLE : COLOR_GREEN;
		int accentTextColor = release.prerelease ? COLOR_PURPLE_TEXT : COLOR_GREEN;
		card.setBackground(createCardBackground(accentColor));

		final TextView txtTitle = progressDialog.findViewById(R.id.txtUpdateTitle);
		txtTitle.setText("Updating to " + release.name);
		txtTitle.setTextColor(accentTextColor);
		final TextView txtStatus = progressDialog.findViewById(R.id.txtUpdateStatus);
		final ProgressBar progressBar = progressDialog.findViewById(R.id.progressUpdate);
		final TextView txtDetail = progressDialog.findViewById(R.id.txtUpdateDetail);
		final Button btnCancel = progressDialog.findViewById(R.id.btnUpdateCancel);
		progressBar.setProgressTintList(ColorStateList.valueOf(accentColor));

		if (apkAsset.size > 0) {
			progressBar.setIndeterminate(false);
			progressBar.setProgress(0);
			txtDetail.setText("0% • " + Formatter.formatFileSize(this, 0L)
					+ " / " + Formatter.formatFileSize(this, apkAsset.size));
		} else {
			progressBar.setIndeterminate(true);
			txtDetail.setText("Starting download...");
		}

		btnCancel.setOnClickListener(v -> {
			if (activeDownload != null) {
				btnCancel.setEnabled(false);
				txtStatus.setText("Cancelling...");
				activeDownload.cancel();
			}
		});

		activeDialog = progressDialog;
		progressDialog.show();

		activeDownload = ApkUpdater.downloadAndVerify(this, executor, apkAsset,
				new ApkUpdater.DownloadCallback() {
					@Override
					public void onProgress(final long bytesRead, final long totalBytes) {
						runOnUiThread(() -> {
							if (isActivityGone() || activeDialog != progressDialog) {
								return;
							}
							if (totalBytes > 0) {
								int percent = (int) Math.min(100L, (bytesRead * 100L) / totalBytes);
								progressBar.setIndeterminate(false);
								progressBar.setProgress(percent);
								txtDetail.setText(percent + "% • "
										+ Formatter.formatFileSize(MainActivity.this, bytesRead)
										+ " / "
										+ Formatter.formatFileSize(MainActivity.this, totalBytes));
							} else {
								progressBar.setIndeterminate(true);
								txtDetail.setText(Formatter.formatFileSize(MainActivity.this, bytesRead));
							}
						});
					}

					@Override
					public void onVerifying() {
						runOnUiThread(() -> {
							if (isActivityGone() || activeDialog != progressDialog) {
								return;
							}
							btnCancel.setEnabled(false);
							progressBar.setIndeterminate(true);
							txtStatus.setText("Verifying checksum and signature...");
							txtDetail.setText("");
						});
					}

					@Override
					public void onReadyToInstall(final File apkFile, final String versionName, final long versionCode) {
						runOnUiThread(() -> {
							activeDownload = null;
							if (isActivityGone()) {
								return;
							}
							pendingInstallApk = apkFile;
							if (ApkUpdater.canRequestPackageInstalls(MainActivity.this)) {
								txtStatus.setText("Starting installer...");
								txtDetail.setText(versionName);
								commitApkInstall(apkFile);
							} else {
								dismissActiveDialog();
								showInstallPermissionDialog(apkFile);
							}
						});
					}

					@Override
					public void onNotNewer(final String downloadedVersionName, final long downloadedVersionCode,
										   final String installedVersionName, final long installedVersionCode) {
						runOnUiThread(() -> {
							activeDownload = null;
							if (isActivityGone()) {
								return;
							}
							dismissActiveDialog();
							showInfoNotification(
									"Already Up to Date",
									"This release (" + downloadedVersionName + ") is not newer than your installed version (" + installedVersionName + ")."
							);
						});
					}

					@Override
					public void onCancelled() {
						runOnUiThread(() -> {
							activeDownload = null;
							if (isActivityGone()) {
								return;
							}
							dismissActiveDialog();
							showNextNotification();
						});
					}

					@Override
					public void onError(final String message) {
						runOnUiThread(() -> {
							activeDownload = null;
							if (isActivityGone()) {
								return;
							}
							dismissActiveDialog();
							showUpdateError(message);
						});
					}
				});
	}

	private void commitApkInstall(final File apkFile) {
		if (isActivityGone() || isInstalling) {
			return;
		}
		if (executor.isShutdown()) {
			Log.w("MainActivity", "Cannot start installer: executor is shut down");
			return;
		}

		final Context appContext = getApplicationContext();
		isInstalling = true;
		try {
			executor.execute(() -> {
				try {
					ApkUpdater.installApk(appContext, apkFile);
					runOnUiThread(() -> isInstalling = false);
				} catch (SecurityException e) {
					Log.w("MainActivity", "Missing permission to install package", e);
					final boolean canInstall = ApkUpdater.canRequestPackageInstalls(appContext);
					if (canInstall) {
						ApkUpdater.cleanupUpdateCache(appContext);
					}
					runOnUiThread(() -> {
						isInstalling = false;
						if (canInstall) {
							pendingInstallApk = null;
						}
						if (isActivityGone()) {
							return;
						}
						dismissActiveDialog();
						if (!canInstall) {
							showInstallPermissionDialog(apkFile);
						} else {
							showUpdateError("Permission denied while starting the installer.");
						}
					});
				} catch (Exception e) {
					Log.e("MainActivity", "Failed to commit package installer session", e);
					ApkUpdater.cleanupUpdateCache(appContext);
					runOnUiThread(() -> {
						isInstalling = false;
						pendingInstallApk = null;
						if (isActivityGone()) {
							return;
						}
						dismissActiveDialog();
						showUpdateError("Unable to start installation: " + e.getMessage());
					});
				}
			});
		} catch (RejectedExecutionException e) {
			isInstalling = false;
			Log.w("MainActivity", "Installer task rejected by executor", e);
			if (!isActivityGone()) {
				dismissActiveDialog();
				showUpdateError("Unable to start installation. Please try again.");
			}
		}
	}

	private void showInstallPermissionDialog(final File apkFile) {
		enqueueNotificationFirst(new InAppNotification(
				NotificationType.GREEN,
				"Allow App Installs",
				"Android requires permission for Stockfish to install downloaded updates. Enable \"Allow from this source\" and return here to finish updating.",
				"Open Settings",
				() -> ApkUpdater.requestInstallPermission(MainActivity.this, REQUEST_CODE_INSTALL_PERMISSION),
				"Cancel",
				() -> {
					pendingInstallApk = null;
					ApkUpdater.cleanupUpdateCache(MainActivity.this);
				},
				() -> {
					pendingInstallApk = null;
					ApkUpdater.cleanupUpdateCache(MainActivity.this);
				}
		));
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
			button.setTypeface(null, android.graphics.Typeface.BOLD);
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
					String installedVersionName = getInstalledVersionName();
					for (ReleaseItem item : releases) {
						containerReleases.addView(createReleaseView(item, installedVersionName));
					}
					checkNewReleaseNotifications(releases, installedVersionName);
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

	private View createReleaseView(final ReleaseItem item, String installedVersionName) {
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
			ApkUpdater.ReleaseStatus status =
					ApkUpdater.compareReleaseToInstalled(installedVersionName, item);
			if (status == ApkUpdater.ReleaseStatus.INSTALLED
					|| status == ApkUpdater.ReleaseStatus.OLDER) {
				String label = status == ApkUpdater.ReleaseStatus.INSTALLED
						? "Already Installed"
						: "Older Version";
				Button btnUpdate = createActionButton(
						label, R.drawable.button_secondary, 13, true, 8, 10, 0, 10, "");
				btnUpdate.setOnClickListener(null);
				btnUpdate.setClickable(false);
				btnUpdate.setEnabled(false);
				btnUpdate.setAlpha(0.55f);
				btnUpdate.setTextColor(0xFFAAAAAA);
				card.addView(btnUpdate);
			} else {
				Button btnUpdate = createActionButton(
						"Update App (" + displayAssetName(updateApk.name) + ")",
						item.prerelease ? R.drawable.button_purple : R.drawable.button_primary,
						13, true, 8, 10, 0, 10, updateApk.browserDownloadUrl);
				btnUpdate.setOnClickListener(v -> startApkUpdate(item, updateApk));
				card.addView(btnUpdate);
			}
		}

		// Quick Android download list
		if (!item.assets.isEmpty()) {
			card.addView(createTextView("Download Android Binaries:", 0xFFFFFFFF, 13, true, matchWrapParams(0, 6)));
			for (final AssetItem asset : item.assets) {
				card.addView(createActionButton(
						displayAssetName(asset.name), R.drawable.button_secondary, 13, false,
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
			}
			if (!buttonHandled[0] && notification.onCancel != null) {
				notification.onCancel.run();
			}
			if (!isDestroying && activeDialog == null) {
				showNextNotification();
			}
		});

		activeDialog = dialog;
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

	/**
	 * Notify about a newer release in the channel the user installed from: dev builds are
	 * offered the latest pre-release first, every other install the latest stable release.
	 */
	private void notifyIfInstalledIsOutdated(ReleaseItem latestStable, ReleaseItem latestPrerelease,
											 String installedVersionName) {
		if (ApkUpdater.isDevVersionName(installedVersionName)
				&& latestPrerelease != null
				&& !isInstalledOrOlder(latestPrerelease, installedVersionName)) {
			enqueuePrereleaseNotification(latestPrerelease);
		} else if (latestStable != null && !isInstalledOrOlder(latestStable, installedVersionName)) {
			enqueueStableReleaseNotification(latestStable);
		}
	}

	private boolean isInstalledOrOlder(ReleaseItem release, String installedVersionName) {
		return ApkUpdater.compareReleaseToInstalled(installedVersionName, release)
				!= ApkUpdater.ReleaseStatus.OTHER;
	}

	private void checkNewReleaseNotifications(List<ReleaseItem> releases, String installedVersionName) {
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

		// First-ever launch: seed baselines, and only notify if the installed version is already behind.
		if (storedStable == null && storedPrerelease == null) {
			seedReleaseBaselines(prefs, latestStable, latestPrerelease);
			notifyIfInstalledIsOutdated(latestStable, latestPrerelease, installedVersionName);
			return;
		}

		// Steady state: track stable and pre-release versions independently.
		SharedPreferences.Editor editor = prefs.edit();
		boolean hasUpdates = false;
		boolean notifiedStable = false;
		if (latestStable != null && !latestStable.name.equals(storedStable)) {
			if ((storedStable != null || latestStable == latestOverall)
					&& !isInstalledOrOlder(latestStable, installedVersionName)) {
				enqueueStableReleaseNotification(latestStable);
				notifiedStable = true;
			}
			editor.putString(KEY_LAST_STABLE_RELEASE, latestStable.name);
			hasUpdates = true;
		}

		if (latestPrerelease != null && !latestPrerelease.name.equals(storedPrerelease)) {
			boolean isTopRelease = latestPrerelease == latestOverall;
			if (!ignorePrereleases && (!notifiedStable || isTopRelease)
					&& (storedPrerelease != null || isTopRelease)
					&& !isInstalledOrOlder(latestPrerelease, installedVersionName)) {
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
