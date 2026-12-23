/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.kalab.chess.enginesupport;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ChessEngineResolver {

	private static final String ENGINE_PROVIDER_MARKER = "intent.chess.provider.ENGINE";
	/** marker used to mark engines which need license checking */
	private static final String ENGINE_PROVIDER_LICENSE_MARKER = "intent.chess.provider.ACTIVATION";
	private static final String TAG = ChessEngineResolver.class.getSimpleName();
	private Context context;
	private String target;
	/** map of package -> activity for license checks */
	private Map<String, String> licenseCheckActivities = new HashMap<>();

	public ChessEngineResolver(Context context) {
		super();
		this.context = context;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			this.target = Build.SUPPORTED_ABIS[0];
		} else {
			this.target = Build.CPU_ABI;
		}
		sanitizeArmV6Target();
	}

	private void sanitizeArmV6Target() {
		if (this.target.startsWith("armeabi-v6")) {
			this.target = "armeabi";
		}
	}

	/**
	 * Return the list of all engines provided for the current target system
	 *
	 * @return List<ChessEngine> of engines provided
	 */
	public List<ChessEngine> resolveEngines() {
		resolveLicenseCheckActivitiesPerPackage();
		List<ChessEngine> result = new ArrayList<>();
		final Intent engineProviderIntent = new Intent(ENGINE_PROVIDER_MARKER);
		List<ResolveInfo> engineProviderList = context.getPackageManager()
				.queryIntentActivities(engineProviderIntent,
						PackageManager.GET_META_DATA);
		for (ResolveInfo resolveInfo : engineProviderList) {
			String packageName = resolveInfo.activityInfo.packageName;
			result = resolveEnginesForPackage(result, resolveInfo, packageName);
		}
		return result;
	}

	/**
	 * Resolve all the license check activities and put them into a map for
	 * later retrieval.
	 */
	private void resolveLicenseCheckActivitiesPerPackage() {
		final Intent engineLicenseIntent = new Intent(
				ENGINE_PROVIDER_LICENSE_MARKER);
		List<ResolveInfo> engineLicenseProviderList = context
				.getPackageManager().queryIntentActivities(engineLicenseIntent,
						PackageManager.GET_META_DATA);
		for (ResolveInfo resolveInfo : engineLicenseProviderList) {
			String packageName = resolveInfo.activityInfo.packageName;
			if (packageName != null) {
				ActivityInfo activityInfo = resolveInfo.activityInfo;
				licenseCheckActivities.put(packageName, activityInfo.name);
			}
		}
	}

	private List<ChessEngine> resolveEnginesForPackage(
			List<ChessEngine> result, ResolveInfo resolveInfo,
			String packageName) {
		if (packageName != null) {
			Log.d(TAG, "found engine provider, packageName=" + packageName);
			Bundle bundle = resolveInfo.activityInfo.metaData;
			if (bundle != null) {
				String authority = bundle
						.getString("chess.provider.engine.authority");
				Log.d(TAG, "authority=" + authority);
				if (authority != null) {
					try {
						Resources resources = context
								.getPackageManager()
								.getResourcesForApplication(
										resolveInfo.activityInfo.applicationInfo);
						int resId = resources.getIdentifier("enginelist",
								"xml", packageName);
						if (resId == 0) {
							Log.w(TAG, "Missing xml/enginelist resource in " + packageName);
							return result;
						}
						XmlResourceParser parser = resources.getXml(resId);
						try {
							parseEngineListXml(parser, authority, result,
									packageName);
						} finally {
							parser.close();
						}
					} catch (NameNotFoundException | Resources.NotFoundException e) {
						Log.e(TAG, "Failed to load enginelist XML for " + packageName, e);
					}
				}
			}
		}
		return result;
	}

	private void parseEngineListXml(XmlResourceParser parser, String authority,
									List<ChessEngine> result, String packageName) {
		try {
			int eventType = parser.getEventType();
			while (eventType != XmlResourceParser.END_DOCUMENT) {
				if (eventType == XmlResourceParser.START_TAG) {
					addEngine(result, parser, authority, packageName);
				}
				eventType = parser.next();
			}
		} catch (XmlPullParserException | IOException e) {
			Log.e(TAG, "Failed to parse enginelist XML for " + packageName, e);
		}
	}

	private void addEngine(List<ChessEngine> result, XmlResourceParser parser,
						   String authority, String packageName) {
		if (!"engine".equalsIgnoreCase(parser.getName())) {
			return;
		}
		String fileName = parser.getAttributeValue(null, "filename");
		String targetSpecification = parser.getAttributeValue(null, "target");
		if (fileName == null || fileName.isEmpty()
				|| targetSpecification == null || targetSpecification.isEmpty()) {
			Log.w(TAG, "Skipping engine entry with missing filename or target in " + packageName);
			return;
		}
		if (fileName.indexOf('/') >= 0 || fileName.indexOf('\0') >= 0
				|| ".".equals(fileName) || "..".equals(fileName)) {
			Log.w(TAG, "Skipping engine entry with invalid filename in " + packageName);
			return;
		}
		String title = parser.getAttributeValue(null, "name");
		String[] targets = targetSpecification.split("\\|");
		for (String cpuTarget : targets) {
			if (target.equals(cpuTarget)) {
				int versionCode = 0;
				try {
					versionCode = context.getPackageManager()
							.getPackageInfo(packageName, 0).versionCode;
				} catch (NameNotFoundException e) {
					Log.e(TAG, "Failed to read package info for " + packageName, e);
				}
				try {
					ApplicationInfo app = context.getPackageManager().getApplicationInfo(packageName, 0);
					if (app.nativeLibraryDir == null || app.nativeLibraryDir.isEmpty()) {
						Log.w(TAG, "Missing nativeLibraryDir for " + packageName);
						return;
					}
					File libDir = new File(app.nativeLibraryDir).getCanonicalFile();
					File libFile = new File(libDir, fileName).getCanonicalFile();
					if (!libDir.equals(libFile.getParentFile())) {
						Log.w(TAG, "Skipping engine entry escaping nativeLibraryDir in " + packageName);
						return;
					}
					String enginePath = libFile.getPath();
					result.add(new ChessEngine(title, fileName, enginePath, authority,
							packageName, versionCode, licenseCheckActivities
							.get(packageName)));
				} catch (NameNotFoundException e) {
					Log.e(TAG, "Failed to read application info for " + packageName, e);
				} catch (IOException e) {
					Log.e(TAG, "Failed to resolve engine path for " + packageName, e);
					return;
				}
			}
		}
	}

	/**
	 * Check the license of an engine.
	 *
	 * @param caller
	 *            the activity which makes the license check
	 * @param requestCode
	 *            if >= 0, this code will be returned in onActivityResult() when the license check exits
	 * @param fileName
	 *            the file name of the engine
	 * @param packageName
	 *            the package name of the engine
	 * @return true if a license check is performed, false if there is no need for a license check.
	 *            If a license check is performed the caller must check the result in onActivityResult()
	 */
	public boolean checkLicense(Activity caller, int requestCode,
								String fileName, String packageName) {
		Log.d(TAG, "checking license for engine " + fileName + ", "
				+ packageName);
		for (ChessEngine engine : resolveEngines()) {
			if (engine.getPackageName().equals(packageName)
					&& engine.getFileName().equals(fileName)) {
				return engine.checkLicense(caller, requestCode);
			}
		}
		return false;
	}

	/**
	 * Don't use this in production - this method is only for testing. Set the
	 * cpu target.
	 *
	 * @param target
	 *            the cpu target to set
	 */
	public void setTarget(String target) {
		this.target = target;
		sanitizeArmV6Target();
	}
}
