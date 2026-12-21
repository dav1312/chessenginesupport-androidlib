package com.kalab.chess.stockfishengine;

import org.stockfishchess.engine.R;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Set;
import java.util.TreeSet;

class DevModeTools {

	private static final int COLOR_BG = 0xFF1B1B1F;
	private static final int COLOR_CARD = 0xFF242429;
	private static final int COLOR_INPUT_BG = 0xFF1B1B1F;
	private static final int COLOR_INPUT_BORDER = 0xFF495057;
	private static final int COLOR_GREEN = 0xFF43AD6A;
	private static final int COLOR_PURPLE_TEXT = 0xFFB39DDB;
	private static final int COLOR_TEXT_PRIMARY = 0xFFFFFFFF;
	private static final int COLOR_TEXT_SECONDARY = 0xFFCCCCCC;
	private static final int COLOR_TEXT_MUTED = 0xFF999999;

	private Dialog devDialog;

	// Retain entered values across dialog open/close within the same Activity session.
	private String welcomeTitle = "Stockfish installed!";
	private String welcomeMessage = "Download a compatible app to use it.";
	private String welcomePrimaryLabel = "Got it";

	private String stableName = "Stockfish 19.1";
	private String stableMessage = "";
	private String stableUrl = "https://github.com/official-stockfish/Stockfish/releases/latest";
	private String stableBody = "Test stable release notes triggered from Dev Mode.";
	private boolean stablePreviewCard = false;

	private String preName = "Stockfish dev-20261220-abcdef12";
	private String preMessage = "";
	private String preUrl = "https://github.com/official-stockfish/Stockfish/releases";
	private String preBody = "Test pre-release notes triggered from Dev Mode.";
	private boolean prePreviewCard = false;

	private String blogTitle = "Stockfish 19 Released";
	private String blogMessage = "";
	private String blogDescription = "A new version of Stockfish is now available with improved evaluation and speed.";
	private String blogLink = "/blog/2026/stockfish-19/";
	private boolean blogPreviewCard = false;

	void attach(final MainActivity activity) {
		LinearLayout mainContainer = activity.findViewById(R.id.mainContentContainer);
		if (mainContainer == null) {
			return;
		}

		View divider = new View(activity);
		LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				activity.dpToPx(1));
		dividerParams.setMargins(0, 0, 0, activity.dpToPx(16));
		divider.setLayoutParams(dividerParams);
		divider.setBackgroundColor(0xFF33333A);
		mainContainer.addView(divider);

		Button btnDevMode = createButton(activity, "Dev Mode (Debug Build)", R.drawable.button_purple);
		LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		btnParams.setMargins(0, 0, 0, activity.dpToPx(8));
		btnDevMode.setLayoutParams(btnParams);
		btnDevMode.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				showDevDialog(activity);
			}
		});
		mainContainer.addView(btnDevMode);
	}

	void detach() {
		if (devDialog != null) {
			devDialog.setOnDismissListener(null);
			if (devDialog.isShowing()) {
				devDialog.dismiss();
			}
			devDialog = null;
		}
	}

	private void dismissDialog() {
		if (devDialog != null && devDialog.isShowing()) {
			devDialog.dismiss();
		}
	}

	private void showDevDialog(final MainActivity activity) {
		if (activity.isFinishing() || activity.isDestroyed()) {
			return;
		}
		detach();

		final Dialog dialog = new Dialog(activity);
		dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
		dialog.setCancelable(true);
		dialog.setCanceledOnTouchOutside(true);

		ScrollView scrollView = new ScrollView(activity);
		GradientDrawable rootBg = new GradientDrawable();
		rootBg.setShape(GradientDrawable.RECTANGLE);
		rootBg.setColor(COLOR_BG);
		rootBg.setCornerRadius(activity.dpToPx(16));
		rootBg.setStroke(activity.dpToPx(2), 0xFF7E57C2);
		scrollView.setBackground(rootBg);

		LinearLayout root = new LinearLayout(activity);
		root.setOrientation(LinearLayout.VERTICAL);
		int pad = activity.dpToPx(16);
		root.setPadding(pad, pad, pad, pad);
		scrollView.addView(root);

		// Header
		TextView header = new TextView(activity);
		header.setText("Developer Mode");
		header.setTextColor(COLOR_PURPLE_TEXT);
		header.setTextSize(20);
		header.setTypeface(null, Typeface.BOLD);
		header.setGravity(Gravity.CENTER);
		root.addView(header);

		TextView subheader = new TextView(activity);
		subheader.setText("Trigger notifications, preview cards, and manage saved state.");
		subheader.setTextColor(COLOR_TEXT_MUTED);
		subheader.setTextSize(12);
		subheader.setGravity(Gravity.CENTER);
		LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		subParams.setMargins(0, activity.dpToPx(4), 0, activity.dpToPx(12));
		subheader.setLayoutParams(subParams);
		root.addView(subheader);

		// Section: Saved State
		LinearLayout prefsCard = createCard(activity);
		prefsCard.addView(createSectionTitle(activity, "Saved State (SharedPreferences)", COLOR_TEXT_PRIMARY));
		final TextView txtPrefsState = new TextView(activity);
		txtPrefsState.setTextColor(COLOR_TEXT_SECONDARY);
		txtPrefsState.setTextSize(12);
		txtPrefsState.setTypeface(Typeface.MONOSPACE);
		prefsCard.addView(txtPrefsState);
		updatePrefsSummary(activity, txtPrefsState);

		Button btnResetAll = createButton(activity, "Reset All Prefs", R.drawable.button_secondary);
		addWithTopMargin(activity, prefsCard, btnResetAll, 10);
		btnResetAll.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
						.edit()
						.clear()
						.apply();
				updatePrefsSummary(activity, txtPrefsState);
				toast(activity, "Cleared all saved preferences.");
			}
		});

		Button btnClearIgnorePre = createButton(activity, "Clear \"Ignore Pre-releases\"", R.drawable.button_secondary);
		addWithTopMargin(activity, prefsCard, btnClearIgnorePre, 8);
		btnClearIgnorePre.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
						.edit()
						.remove(MainActivity.KEY_IGNORE_PRERELEASES)
						.apply();
				updatePrefsSummary(activity, txtPrefsState);
				toast(activity, "Cleared ignore_prereleases.");
			}
		});

		Button btnSimulateLegacy = createButton(activity, "Simulate Legacy Upgrade", R.drawable.button_secondary);
		addWithTopMargin(activity, prefsCard, btnSimulateLegacy, 8);
		btnSimulateLegacy.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				SharedPreferences prefs = activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
				prefs.edit()
						.clear()
						.putString(MainActivity.KEY_LEGACY_LAST_RELEASE, "Stockfish 17")
						.putBoolean(MainActivity.KEY_LEGACY_MIGRATED, false)
						.putBoolean(MainActivity.KEY_WELCOME_SHOWN, false)
						.apply();
				updatePrefsSummary(activity, txtPrefsState);
				toast(activity, "Set legacy tag to Stockfish 17. Refresh releases or restart app.");
			}
		});
		addCard(activity, root, prefsCard);

		// Section: Welcome Notification
		LinearLayout welcomeCard = createCard(activity);
		welcomeCard.addView(createSectionTitle(activity, "Welcome Notification", COLOR_GREEN));
		final EditText inputWelcomeTitle = addLabeledInput(activity, welcomeCard, "Title", welcomeTitle, "Stockfish installed!", false, false);
		final EditText inputWelcomeMsg = addLabeledInput(activity, welcomeCard, "Message", welcomeMessage, "Download a compatible app to use it.", true, false);
		final EditText inputWelcomeBtn = addLabeledInput(activity, welcomeCard, "Primary Button Label", welcomePrimaryLabel, "Got it", false, false);

		Button btnTriggerWelcome = createButton(activity, "Trigger Welcome", R.drawable.button_primary);
		addWithTopMargin(activity, welcomeCard, btnTriggerWelcome, 10);
		btnTriggerWelcome.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						null, null, null, null, null,
						null, null, null, null, null,
						null, null, null, null, null);
				dismissDialog();
				enqueueCustomWelcome(activity);
			}
		});

		Button btnRunRealWelcome = createButton(activity, "Run maybeShowWelcomeNotification()", R.drawable.button_secondary);
		addWithTopMargin(activity, welcomeCard, btnRunRealWelcome, 8);
		btnRunRealWelcome.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				dismissDialog();
				activity.maybeShowWelcomeNotification();
			}
		});
		addCard(activity, root, welcomeCard);

		// Section: Stable Release Notification
		LinearLayout stableCard = createCard(activity);
		stableCard.addView(createSectionTitle(activity, "New Stable Release", COLOR_GREEN));
		final EditText inputStableName = addLabeledInput(activity, stableCard, "Release Name", stableName, "Stockfish 19.1", false, false);
		final EditText inputStableMsg = addLabeledInput(activity, stableCard, "Custom Message (optional)", stableMessage, "Blank = \"New version available: <name>\"", true, false);
		final EditText inputStableUrl = addLabeledInput(activity, stableCard, "Link URL", stableUrl, "https://github.com/...", false, true);
		final EditText inputStableBody = addLabeledInput(activity, stableCard, "Card Body (for preview)", stableBody, "Release notes...", true, false);
		final CheckBox chkStablePreview = createCheckBox(activity, "Also preview card in Releases section", stablePreviewCard);
		addWithTopMargin(activity, stableCard, chkStablePreview, 8);

		Button btnTriggerStable = createButton(activity, "Trigger Stable Release", R.drawable.button_primary);
		addWithTopMargin(activity, stableCard, btnTriggerStable, 10);
		btnTriggerStable.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						inputStableName, inputStableMsg, inputStableUrl, inputStableBody, chkStablePreview,
						null, null, null, null, null,
						null, null, null, null, null);
				dismissDialog();
				enqueueCustomRelease(activity, false);
			}
		});
		addCard(activity, root, stableCard);

		// Section: Pre-release Notification
		LinearLayout preCard = createCard(activity);
		preCard.addView(createSectionTitle(activity, "New Pre-release", COLOR_PURPLE_TEXT));
		final EditText inputPreName = addLabeledInput(activity, preCard, "Pre-release Name", preName, "Stockfish dev-...", false, false);
		final EditText inputPreMsg = addLabeledInput(activity, preCard, "Custom Message (optional)", preMessage, "Blank = \"A new Stockfish pre-release is available: <name>\"", true, false);
		final EditText inputPreUrl = addLabeledInput(activity, preCard, "Link URL", preUrl, "https://github.com/...", false, true);
		final EditText inputPreBody = addLabeledInput(activity, preCard, "Card Body (for preview)", preBody, "Pre-release notes...", true, false);
		final CheckBox chkPrePreview = createCheckBox(activity, "Also preview card in Releases section", prePreviewCard);
		addWithTopMargin(activity, preCard, chkPrePreview, 8);

		Button btnTriggerPre = createButton(activity, "Trigger Pre-release", R.drawable.button_purple);
		addWithTopMargin(activity, preCard, btnTriggerPre, 10);
		btnTriggerPre.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						inputStableName, inputStableMsg, inputStableUrl, inputStableBody, chkStablePreview,
						inputPreName, inputPreMsg, inputPreUrl, inputPreBody, chkPrePreview,
						null, null, null, null, null);
				dismissDialog();
				enqueueCustomRelease(activity, true);
			}
		});
		addCard(activity, root, preCard);

		// Section: Blog Post Notification
		LinearLayout blogCard = createCard(activity);
		blogCard.addView(createSectionTitle(activity, "New Blog Post", COLOR_GREEN));
		final EditText inputBlogTitle = addLabeledInput(activity, blogCard, "Post Title", blogTitle, "Stockfish 19 Released", false, false);
		final EditText inputBlogMsg = addLabeledInput(activity, blogCard, "Custom Message (optional)", blogMessage, "Blank = uses Post Title", true, false);
		final EditText inputBlogDesc = addLabeledInput(activity, blogCard, "Description Snippet (for preview)", blogDescription, "Summary...", true, false);
		final EditText inputBlogLink = addLabeledInput(activity, blogCard, "Link (URL or /blog/...)", blogLink, "/blog/2026/stockfish-19/", false, true);
		final CheckBox chkBlogPreview = createCheckBox(activity, "Also preview card in Blog section", blogPreviewCard);
		addWithTopMargin(activity, blogCard, chkBlogPreview, 8);

		Button btnTriggerBlog = createButton(activity, "Trigger Blog Post", R.drawable.button_primary);
		addWithTopMargin(activity, blogCard, btnTriggerBlog, 10);
		btnTriggerBlog.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						inputStableName, inputStableMsg, inputStableUrl, inputStableBody, chkStablePreview,
						inputPreName, inputPreMsg, inputPreUrl, inputPreBody, chkPrePreview,
						inputBlogTitle, inputBlogMsg, inputBlogDesc, inputBlogLink, chkBlogPreview);
				dismissDialog();
				enqueueCustomBlog(activity);
			}
		});
		addCard(activity, root, blogCard);

		// Section: Queue Test + Allowed Hosts Info
		LinearLayout queueCard = createCard(activity);
		queueCard.addView(createSectionTitle(activity, "Queue Test & Link Notes", COLOR_TEXT_PRIMARY));

		Button btnQueueAll = createButton(activity, "Enqueue All 4 (Test Queue)", R.drawable.button_purple);
		addWithTopMargin(activity, queueCard, btnQueueAll, 4);
		btnQueueAll.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						inputStableName, inputStableMsg, inputStableUrl, inputStableBody, chkStablePreview,
						inputPreName, inputPreMsg, inputPreUrl, inputPreBody, chkPrePreview,
						inputBlogTitle, inputBlogMsg, inputBlogDesc, inputBlogLink, chkBlogPreview);
				dismissDialog();
				enqueueCustomWelcome(activity);
				enqueueCustomRelease(activity, false);
				enqueueCustomRelease(activity, true);
				enqueueCustomBlog(activity);
			}
		});

		Set<String> sortedHosts = new TreeSet<>(MainActivity.ALLOWED_EXTERNAL_HOSTS);
		TextView txtHosts = new TextView(activity);
		txtHosts.setText("Allowed HTTPS hosts for openUrl(): " + TextUtils.join(", ", sortedHosts));
		txtHosts.setTextColor(COLOR_TEXT_MUTED);
		txtHosts.setTextSize(11);
		addWithTopMargin(activity, queueCard, txtHosts, 10);
		addCard(activity, root, queueCard);

		// Close button
		Button btnClose = createButton(activity, "Close", R.drawable.button_secondary);
		btnClose.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				saveFormFields(inputWelcomeTitle, inputWelcomeMsg, inputWelcomeBtn,
						inputStableName, inputStableMsg, inputStableUrl, inputStableBody, chkStablePreview,
						inputPreName, inputPreMsg, inputPreUrl, inputPreBody, chkPrePreview,
						inputBlogTitle, inputBlogMsg, inputBlogDesc, inputBlogLink, chkBlogPreview);
				dismissDialog();
			}
		});
		root.addView(btnClose);

		dialog.setContentView(scrollView);
		Window window = dialog.getWindow();
		if (window != null) {
			window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
			window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			WindowManager.LayoutParams params = window.getAttributes();
			params.dimAmount = 0.7f;
			params.gravity = Gravity.CENTER;
			int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
			int screenHeight = activity.getResources().getDisplayMetrics().heightPixels;
			params.width = Math.min(Math.round(screenWidth * 0.94f), activity.dpToPx(440));
			params.height = Math.round(screenHeight * 0.85f);
			window.setAttributes(params);
		}

		dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
			@Override
			public void onDismiss(DialogInterface d) {
				devDialog = null;
			}
		});

		devDialog = dialog;
		dialog.show();
	}

	private void saveFormFields(
			EditText wTitle, EditText wMsg, EditText wBtn,
			EditText sName, EditText sMsg, EditText sUrl, EditText sBody, CheckBox sPreview,
			EditText pName, EditText pMsg, EditText pUrl, EditText pBody, CheckBox pPreview,
			EditText bTitle, EditText bMsg, EditText bDesc, EditText bLink, CheckBox bPreview) {
		if (wTitle != null) welcomeTitle = textOf(wTitle);
		if (wMsg != null) welcomeMessage = textOf(wMsg);
		if (wBtn != null) welcomePrimaryLabel = textOf(wBtn);

		if (sName != null) stableName = textOf(sName);
		if (sMsg != null) stableMessage = textOf(sMsg);
		if (sUrl != null) stableUrl = textOf(sUrl);
		if (sBody != null) stableBody = textOf(sBody);
		if (sPreview != null) stablePreviewCard = sPreview.isChecked();

		if (pName != null) preName = textOf(pName);
		if (pMsg != null) preMessage = textOf(pMsg);
		if (pUrl != null) preUrl = textOf(pUrl);
		if (pBody != null) preBody = textOf(pBody);
		if (pPreview != null) prePreviewCard = pPreview.isChecked();

		if (bTitle != null) blogTitle = textOf(bTitle);
		if (bMsg != null) blogMessage = textOf(bMsg);
		if (bDesc != null) blogDescription = textOf(bDesc);
		if (bLink != null) blogLink = textOf(bLink);
		if (bPreview != null) blogPreviewCard = bPreview.isChecked();
	}

	private void enqueueCustomWelcome(MainActivity activity) {
		String title = nonEmptyOr(welcomeTitle, "Stockfish installed!");
		String message = nonEmptyOr(welcomeMessage, "Download a compatible app to use it.");
		String primaryLabel = nonEmptyOr(welcomePrimaryLabel, "Got it");
		activity.enqueueNotification(new MainActivity.InAppNotification(
				MainActivity.NotificationType.GREEN,
				title,
				message,
				primaryLabel,
				null,
				null,
				null,
				null
		));
	}

	private void enqueueCustomRelease(final MainActivity activity, boolean isPrerelease) {
		final ReleaseItem release = new ReleaseItem();
		release.name = isPrerelease
				? nonEmptyOr(preName, "Stockfish dev")
				: nonEmptyOr(stableName, "Stockfish Release");
		release.prerelease = isPrerelease;
		release.publishedAt = "2026-12-20T12:00:00Z";
		release.htmlUrl = isPrerelease ? preUrl.trim() : stableUrl.trim();
		release.body = isPrerelease ? preBody : stableBody;

		warnIfBlockedUrl(activity, release.htmlUrl);

		boolean shouldPreview = isPrerelease ? prePreviewCard : stablePreviewCard;
		if (shouldPreview) {
			activity.previewReleaseCard(release);
		}

		String customMessage = (isPrerelease ? preMessage : stableMessage).trim();
		if (customMessage.isEmpty()) {
			if (isPrerelease) {
				activity.enqueuePrereleaseNotification(release);
			} else {
				activity.enqueueStableReleaseNotification(release);
			}
		} else {
			activity.enqueueNotification(new MainActivity.InAppNotification(
					isPrerelease ? MainActivity.NotificationType.PURPLE : MainActivity.NotificationType.GREEN,
					isPrerelease ? "New Pre-release" : "New Stockfish Release",
					customMessage,
					"Download",
					new Runnable() {
						@Override
						public void run() {
							activity.openUrl(release.htmlUrl);
						}
					},
					isPrerelease ? "Ignore" : "Dismiss",
					isPrerelease ? new Runnable() {
						@Override
						public void run() {
							activity.enqueueIgnorePrereleasesPrompt();
						}
					} : null,
					null
			));
		}
	}

	private void enqueueCustomBlog(final MainActivity activity) {
		final BlogItem post = new BlogItem();
		post.title = nonEmptyOr(blogTitle, "Stockfish Blog Post");
		post.link = blogLink.trim();
		post.description = blogDescription;
		post.pubDate = "Dec 20, 2026";

		final String resolvedUrl = activity.resolveBlogLink(post.link);
		warnIfBlockedUrl(activity, resolvedUrl);

		if (blogPreviewCard) {
			activity.previewBlogCard(post);
		}

		String customMessage = blogMessage.trim();
		if (customMessage.isEmpty()) {
			activity.enqueueBlogNotification(post);
		} else {
			activity.enqueueNotification(new MainActivity.InAppNotification(
					MainActivity.NotificationType.GREEN,
					"New Blog Post",
					customMessage,
					"Read",
					new Runnable() {
						@Override
						public void run() {
							activity.openUrl(resolvedUrl);
						}
					},
					"Dismiss",
					null,
					null
			));
		}
	}

	private void warnIfBlockedUrl(MainActivity activity, String url) {
		if (!activity.isAllowedExternalUrl(url)) {
			toast(activity, "Warning: URL host/scheme is not in ALLOWED_EXTERNAL_HOSTS; tapping the action button will be blocked by openUrl().");
		}
	}

	private void updatePrefsSummary(MainActivity activity, TextView view) {
		SharedPreferences prefs = activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
		String summary = MainActivity.KEY_WELCOME_SHOWN + ": " + prefs.getBoolean(MainActivity.KEY_WELCOME_SHOWN, false)
				+ "\n" + MainActivity.KEY_LEGACY_MIGRATED + ": " + prefs.getBoolean(MainActivity.KEY_LEGACY_MIGRATED, false)
				+ "\n" + MainActivity.KEY_LEGACY_LAST_RELEASE + ": " + formatStringPref(prefs, MainActivity.KEY_LEGACY_LAST_RELEASE)
				+ "\n" + MainActivity.KEY_LAST_STABLE_RELEASE + ": " + formatStringPref(prefs, MainActivity.KEY_LAST_STABLE_RELEASE)
				+ "\n" + MainActivity.KEY_LAST_PRERELEASE + ": " + formatStringPref(prefs, MainActivity.KEY_LAST_PRERELEASE)
				+ "\n" + MainActivity.KEY_IGNORE_PRERELEASES + ": " + prefs.getBoolean(MainActivity.KEY_IGNORE_PRERELEASES, false)
				+ "\n" + MainActivity.KEY_LAST_BLOG_ID + ": " + formatStringPref(prefs, MainActivity.KEY_LAST_BLOG_ID);
		view.setText(summary);
	}

	private String formatStringPref(SharedPreferences prefs, String key) {
		return prefs.contains(key) ? prefs.getString(key, "") : "<unset>";
	}

	private LinearLayout createCard(MainActivity activity) {
		LinearLayout card = new LinearLayout(activity);
		card.setOrientation(LinearLayout.VERTICAL);
		int pad = activity.dpToPx(12);
		card.setPadding(pad, pad, pad, pad);
		card.setBackgroundResource(R.drawable.card_bg);
		return card;
	}

	private void addCard(MainActivity activity, LinearLayout parent, LinearLayout card) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		params.setMargins(0, 0, 0, activity.dpToPx(12));
		card.setLayoutParams(params);
		parent.addView(card);
	}

	private TextView createSectionTitle(MainActivity activity, String text, int color) {
		TextView tv = new TextView(activity);
		tv.setText(text);
		tv.setTextColor(color);
		tv.setTextSize(15);
		tv.setTypeface(null, Typeface.BOLD);
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		params.setMargins(0, 0, 0, activity.dpToPx(8));
		tv.setLayoutParams(params);
		return tv;
	}

	private EditText addLabeledInput(MainActivity activity, LinearLayout parent,
									 String label, String initialValue, String hint,
									 boolean multiline, boolean isUrl) {
		TextView tvLabel = new TextView(activity);
		tvLabel.setText(label);
		tvLabel.setTextColor(COLOR_TEXT_SECONDARY);
		tvLabel.setTextSize(12);
		addWithTopMargin(activity, parent, tvLabel, 6);

		EditText input = new EditText(activity);
		input.setText(initialValue);
		input.setHint(hint);
		input.setHintTextColor(0xFF777777);
		input.setTextColor(COLOR_TEXT_PRIMARY);
		input.setTextSize(13);
		int hPad = activity.dpToPx(10);
		int vPad = activity.dpToPx(8);
		input.setPadding(hPad, vPad, hPad, vPad);

		if (isUrl) {
			input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
			input.setSingleLine(true);
		} else if (multiline) {
			input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
			input.setMinLines(2);
			input.setMaxLines(4);
			input.setGravity(Gravity.TOP | Gravity.START);
		} else {
			input.setInputType(InputType.TYPE_CLASS_TEXT);
			input.setSingleLine(true);
		}

		GradientDrawable bg = new GradientDrawable();
		bg.setShape(GradientDrawable.RECTANGLE);
		bg.setColor(COLOR_INPUT_BG);
		bg.setCornerRadius(activity.dpToPx(6));
		bg.setStroke(activity.dpToPx(1), COLOR_INPUT_BORDER);
		input.setBackground(bg);

		addWithTopMargin(activity, parent, input, 3);
		return input;
	}

	private CheckBox createCheckBox(MainActivity activity, String text, boolean checked) {
		CheckBox cb = new CheckBox(activity);
		cb.setText(text);
		cb.setTextColor(COLOR_TEXT_SECONDARY);
		cb.setTextSize(12);
		cb.setChecked(checked);
		return cb;
	}

	private Button createButton(MainActivity activity, String text, int backgroundRes) {
		Button button = new Button(activity);
		button.setText(text);
		button.setAllCaps(false);
		button.setTextColor(COLOR_TEXT_PRIMARY);
		button.setTextSize(13);
		button.setTypeface(null, Typeface.BOLD);
		int pad = activity.dpToPx(10);
		button.setPadding(pad, pad, pad, pad);
		button.setBackgroundResource(backgroundRes);
		button.setStateListAnimator(null);
		return button;
	}

	private void addWithTopMargin(MainActivity activity, LinearLayout parent, View view, int marginTopDp) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		params.setMargins(0, activity.dpToPx(marginTopDp), 0, 0);
		view.setLayoutParams(params);
		parent.addView(view);
	}

	private String textOf(EditText input) {
		return input.getText() != null ? input.getText().toString() : "";
	}

	private String nonEmptyOr(String value, String fallback) {
		String trimmed = value != null ? value.trim() : "";
		return trimmed.isEmpty() ? fallback : trimmed;
	}

	private void toast(MainActivity activity, String message) {
		Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
	}
}