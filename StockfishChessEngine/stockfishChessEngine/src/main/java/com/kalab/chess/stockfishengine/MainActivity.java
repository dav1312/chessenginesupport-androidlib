package com.kalab.chess.stockfishengine;

import org.stockfishchess.engine.R;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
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
	private static final String KEY_LEGACY_LAST_RELEASE = "last_release_tag";
	private static final String KEY_LEGACY_MIGRATED = "legacy_migrated";
	private static final String KEY_LAST_STABLE_RELEASE = "last_stable_release_tag";
	private static final String KEY_LAST_PRERELEASE = "last_prerelease_tag";
	private static final String KEY_IGNORE_PRERELEASES = "ignore_prereleases";
	private static final String KEY_LAST_BLOG_ID = "last_blog_id";
	private static final String KEY_CACHED_GUI_APPS_JSON = "cached_gui_apps_json";

	private static final String GUI_APPS_URL = "https://stockfishchess.org/api/android-guis.json";

	private static final int COLOR_CARD_BG = 0xFF242429;
	private static final int COLOR_GREEN = 0xFF43AD6A;
	private static final int COLOR_PURPLE = 0xFF7E57C2;
	private static final int COLOR_PURPLE_TEXT = 0xFFB39DDB;

	private final ExecutorService executor = Executors.newFixedThreadPool(2);
	private final Deque<InAppNotification> notificationQueue = new ArrayDeque<>();
	private Dialog activeDialog;
	private boolean isDestroying = false;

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
		PURPLE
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
	protected void onDestroy() {
		isDestroying = true;
		notificationQueue.clear();
		if (activeDialog != null) {
			activeDialog.setOnDismissListener(null);
			if (activeDialog.isShowing()) {
				activeDialog.dismiss();
			}
			activeDialog = null;
		}
		super.onDestroy();
		executor.shutdown();
	}

	private boolean isActivityGone() {
		return isDestroying || isFinishing() || isDestroyed();
	}

	private String getInstalledVersionName() {
		try {
			PackageInfo packageInfo;
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
				packageInfo = getPackageManager().getPackageInfo(
						getPackageName(),
						PackageManager.PackageInfoFlags.of(0)
				);
			} else {
				packageInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
			}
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

	private void renderGuiApps(List<GuiAppItem> apps) {
		currentGuiApps = new ArrayList<>(apps);
		containerGuiApps.removeAllViews();
		if (apps.isEmpty()) {
			containerGuiApps.setVisibility(View.GONE);
			return;
		}
		containerGuiApps.setVisibility(View.VISIBLE);
		for (final GuiAppItem app : apps) {
			Button btnApp = new Button(this);
			btnApp.setText(app.label);
			btnApp.setAllCaps(false);
			btnApp.setTextColor(0xFFFFFFFF);
			btnApp.setTypeface(null, android.graphics.Typeface.BOLD);
			btnApp.setTextSize(15);
			btnApp.setPadding(
					btnApp.getPaddingLeft(),
					dpToPx(12),
					btnApp.getPaddingRight(),
					dpToPx(12)
			);
			btnApp.setBackgroundResource(R.drawable.button_primary);
			btnApp.setBackgroundTintList(null);
			btnApp.setStateListAnimator(null);

			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT
			);
			params.setMargins(0, 0, 0, dpToPx(10));
			btnApp.setLayoutParams(params);

			btnApp.setOnClickListener(v -> openUrl(app.url));
			containerGuiApps.addView(btnApp);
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
		LinearLayout card = new LinearLayout(this);
		card.setOrientation(LinearLayout.VERTICAL);
		LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		cardParams.setMargins(0, 0, 0, dpToPx(12));
		card.setLayoutParams(cardParams);
		card.setBackgroundResource(R.drawable.item_card_bg);
		card.setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12));

		// Header block
		LinearLayout headerLayout = new LinearLayout(this);
		headerLayout.setOrientation(LinearLayout.HORIZONTAL);
		LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		headerLayout.setLayoutParams(headerParams);

		TextView txtTitle = new TextView(this);
		txtTitle.setText(item.name);
		txtTitle.setTextColor(0xFF43AD6A);
		txtTitle.setTextSize(16);
		txtTitle.setTypeface(null, android.graphics.Typeface.BOLD);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
				0,
				LinearLayout.LayoutParams.WRAP_CONTENT,
				1.0f
		);
		txtTitle.setLayoutParams(titleParams);
		headerLayout.addView(txtTitle);

		if (item.prerelease) {
			TextView txtBadge = new TextView(this);
			txtBadge.setText("Pre-release");
			txtBadge.setTextColor(COLOR_PURPLE_TEXT);
			txtBadge.setTextSize(12);
			txtBadge.setTypeface(null, android.graphics.Typeface.BOLD);
			txtBadge.setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2));
			GradientDrawable badgeBg = new GradientDrawable();
			badgeBg.setShape(GradientDrawable.RECTANGLE);
			badgeBg.setColor(0x337E57C2);
			badgeBg.setCornerRadius(dpToPx(4));
			txtBadge.setBackground(badgeBg);
			LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.WRAP_CONTENT,
					LinearLayout.LayoutParams.WRAP_CONTENT
			);
			txtBadge.setLayoutParams(badgeParams);
			headerLayout.addView(txtBadge);
		}
		card.addView(headerLayout);

		// Published Date
		TextView txtDate = new TextView(this);
		String dateToShow = item.publishedAt;
		if (dateToShow != null && dateToShow.length() >= 10) {
			dateToShow = dateToShow.substring(0, 10);
		}
		txtDate.setText("Published: " + dateToShow);
		txtDate.setTextColor(0xFF999999);
		txtDate.setTextSize(12);
		LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		dateParams.setMargins(0, dpToPx(4), 0, dpToPx(8));
		txtDate.setLayoutParams(dateParams);
		card.addView(txtDate);

		// Body info
		if (!item.body.isEmpty()) {
			TextView txtBody = new TextView(this);
			String bodySnippet = item.body.trim();
			if (bodySnippet.length() > 200) {
				bodySnippet = bodySnippet.substring(0, 200) + "...";
			}
			txtBody.setText(bodySnippet);
			txtBody.setTextColor(0xFFCCCCCC);
			txtBody.setTextSize(14);
			LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT
			);
			bodyParams.setMargins(0, 0, 0, dpToPx(12));
			txtBody.setLayoutParams(bodyParams);
			card.addView(txtBody);
		}

		// Quick Android download list
		if (!item.assets.isEmpty()) {
			TextView txtAssetsTitle = new TextView(this);
			txtAssetsTitle.setText("Download Android Binaries:");
			txtAssetsTitle.setTextColor(0xFFFFFFFF);
			txtAssetsTitle.setTextSize(13);
			txtAssetsTitle.setTypeface(null, android.graphics.Typeface.BOLD);
			LinearLayout.LayoutParams assetsTitleParams = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT
			);
			assetsTitleParams.setMargins(0, 0, 0, dpToPx(6));
			txtAssetsTitle.setLayoutParams(assetsTitleParams);
			card.addView(txtAssetsTitle);

			for (final AssetItem asset : item.assets) {
				Button btnAsset = new Button(this);
				btnAsset.setText(displayAssetName(asset.name));
				btnAsset.setTextSize(13);
				btnAsset.setTextColor(0xFFFFFFFF);
				btnAsset.setAllCaps(false);
				btnAsset.setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8));
				btnAsset.setBackgroundResource(R.drawable.button_primary);
				btnAsset.setStateListAnimator(null);

				LinearLayout.LayoutParams btnAssetParams = new LinearLayout.LayoutParams(
						LinearLayout.LayoutParams.MATCH_PARENT,
						LinearLayout.LayoutParams.WRAP_CONTENT
				);
				btnAssetParams.setMargins(0, 0, 0, dpToPx(6));
				btnAsset.setLayoutParams(btnAssetParams);

				btnAsset.setOnClickListener(v -> openUrl(asset.browserDownloadUrl));
				card.addView(btnAsset);
			}
		}

		// View Release button
		Button btnView = new Button(this);
		btnView.setText("View Release on GitHub");
		btnView.setTextSize(13);
		btnView.setTextColor(0xFFFFFFFF);
		btnView.setAllCaps(false);
		btnView.setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8));
		btnView.setBackgroundResource(R.drawable.button_secondary);
		btnView.setStateListAnimator(null);

		LinearLayout.LayoutParams btnViewParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		btnViewParams.setMargins(0, dpToPx(6), 0, 0);
		btnView.setLayoutParams(btnViewParams);

		btnView.setOnClickListener(v -> openUrl(item.htmlUrl));
		card.addView(btnView);

		return card;
	}

	private View createBlogView(final BlogItem item) {
		LinearLayout card = new LinearLayout(this);
		card.setOrientation(LinearLayout.VERTICAL);
		LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		cardParams.setMargins(0, 0, 0, dpToPx(12));
		card.setLayoutParams(cardParams);
		card.setBackgroundResource(R.drawable.item_card_bg);
		card.setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12));

		// Title
		TextView txtTitle = new TextView(this);
		txtTitle.setText(item.title);
		txtTitle.setTextColor(0xFFFFFFFF);
		txtTitle.setTextSize(16);
		txtTitle.setTypeface(null, android.graphics.Typeface.BOLD);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		txtTitle.setLayoutParams(titleParams);
		card.addView(txtTitle);

		// Date
		TextView txtDate = new TextView(this);
		txtDate.setText(item.pubDate);
		txtDate.setTextColor(0xFF999999);
		txtDate.setTextSize(12);
		LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		dateParams.setMargins(0, dpToPx(4), 0, dpToPx(8));
		txtDate.setLayoutParams(dateParams);
		card.addView(txtDate);

		// Snippet
		if (!item.description.isEmpty()) {
			TextView txtDesc = new TextView(this);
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
			txtDesc.setText(cleanText);
			txtDesc.setTextColor(0xFFCCCCCC);
			txtDesc.setTextSize(14);

			LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT
			);
			descParams.setMargins(0, 0, 0, dpToPx(12));
			txtDesc.setLayoutParams(descParams);
			card.addView(txtDesc);
		}

		// Button to post
		Button btnRead = new Button(this);
		btnRead.setText("Read Blog Post");
		btnRead.setTextSize(13);
		btnRead.setTextColor(0xFFFFFFFF);
		btnRead.setAllCaps(false);
		btnRead.setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8));
		btnRead.setBackgroundResource(R.drawable.button_secondary);
		btnRead.setStateListAnimator(null);

		LinearLayout.LayoutParams btnReadParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
		);
		btnRead.setLayoutParams(btnReadParams);

		btnRead.setOnClickListener(v -> openUrl(resolveBlogLink(item.link)));
		card.addView(btnRead);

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

		boolean isPurple = notification.type == NotificationType.PURPLE;
		int accentColor = isPurple ? COLOR_PURPLE : COLOR_GREEN;
		int titleColor = isPurple ? COLOR_PURPLE_TEXT : COLOR_GREEN;
		int primaryButtonBg = isPurple ? R.drawable.button_purple : R.drawable.button_primary;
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

		View card = dialog.findViewById(R.id.notificationCard);
		card.setBackground(cardBg);

		TextView txtTitle = dialog.findViewById(R.id.txtNotificationTitle);
		txtTitle.setText(notification.title);
		txtTitle.setTextColor(titleColor);

		TextView txtMessage = dialog.findViewById(R.id.txtNotificationMessage);
		txtMessage.setText(notification.message);

		final boolean[] buttonHandled = {false};

		Button btnPrimary = dialog.findViewById(R.id.btnNotificationPrimary);
		btnPrimary.setText(notification.primaryLabel);
		btnPrimary.setBackgroundResource(primaryButtonBg);
		btnPrimary.setOnClickListener(v -> {
			buttonHandled[0] = true;
			if (notification.onPrimary != null) {
				notification.onPrimary.run();
			}
			dialog.dismiss();
		});

		Button btnSecondary = dialog.findViewById(R.id.btnNotificationSecondary);
		if (notification.secondaryLabel != null) {
			btnSecondary.setVisibility(View.VISIBLE);
			btnSecondary.setText(notification.secondaryLabel);
			btnSecondary.setOnClickListener(v -> {
				buttonHandled[0] = true;
				if (notification.onSecondary != null) {
					notification.onSecondary.run();
				}
				dialog.dismiss();
			});
		} else {
			btnSecondary.setVisibility(View.GONE);
		}

		dialog.setOnDismissListener(d -> {
			activeDialog = null;
			if (!buttonHandled[0] && notification.onCancel != null) {
				notification.onCancel.run();
			}
			if (!isDestroying) {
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
		// Existing users upgrading from the previous notification system should not see the first-install prompt.
		if (prefs.contains(KEY_LEGACY_LAST_RELEASE)) {
			prefs.edit().putBoolean(KEY_WELCOME_SHOWN, true).apply();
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

	private void enqueueStableReleaseNotification(ReleaseItem release) {
		enqueueUrlNotification(NotificationType.GREEN, "New Stockfish Release",
				"New version available: " + release.name,
				"Download", release.htmlUrl, "Dismiss", null);
	}

	private void enqueuePrereleaseNotification(ReleaseItem release) {
		enqueueUrlNotification(NotificationType.PURPLE, "New Pre-release",
				"A new Stockfish pre-release is available: " + release.name,
				"Download", release.htmlUrl, "Ignore", this::enqueueIgnorePrereleasesPrompt);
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
		editor.putBoolean(KEY_LEGACY_MIGRATED, true).apply();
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
		String legacyTag = prefs.getString(KEY_LEGACY_LAST_RELEASE, null);
		boolean legacyMigrated = prefs.getBoolean(KEY_LEGACY_MIGRATED, false);
		boolean ignorePrereleases = prefs.getBoolean(KEY_IGNORE_PRERELEASES, false);

		// First-ever launch: seed baselines silently so the user only sees the welcome notification.
		if (storedStable == null && storedPrerelease == null && !legacyMigrated && legacyTag == null) {
			seedReleaseBaselines(prefs, latestStable, latestPrerelease);
			return;
		}

		// One-time migration from the legacy single-key preference.
		if (!legacyMigrated && legacyTag != null) {
			seedReleaseBaselines(prefs, latestStable, latestPrerelease);

			if (latestOverall.name != null && !latestOverall.name.isEmpty()
					&& !legacyTag.equals(latestOverall.name)) {
				if (latestOverall.prerelease) {
					if (!ignorePrereleases) {
						enqueuePrereleaseNotification(latestOverall);
					}
				} else {
					enqueueStableReleaseNotification(latestOverall);
				}
			}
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
